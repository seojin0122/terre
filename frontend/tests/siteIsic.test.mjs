// FE 응답 변환·실제 컴포넌트의 초기 렌더·개발용 mock 회귀 검사.
// 서버 렌더와 mock 성공은 실제 HTTP/DB 또는 브라우저 상호작용 검증이 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let api;
let industryOf;
let siteBody;
let diagnosisApi;
let IndustryPicker;
let DiagnosisActivity;
let SiteModal;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
const previousLocation = Object.getOwnPropertyDescriptor(globalThis, 'location');
const SITES_KEY = 'terre.mock.sites';
const multi = { industryCode: '01110', industryName: '복수 연결 업종', energyMode: null,
  isicCodes: '0111, 0112, 0113', isicNames: '곡물, 쌀, 채소', multiIsic: true };
const emptyIsic = { isicCodes: null, isicNames: null, multiIsic: false };
const isic = value => ({ isicCodes: value.isicCodes, isicNames: value.isicNames, multiIsic: value.multiIsic });
const boundary = { type: 'Polygon', coordinates: [[[127.5, 34.94], [127.501, 34.94], [127.501, 34.941], [127.5, 34.94]]] };
const body = (industryCode = '01110', patch = {}) => ({ name: '123 합성 사업장', lat: 34.94, lng: 127.5,
  industryCode, energySource: null, areaHa: 12.34, boundary, activityNote: '기존 활동',
  processText: '기존 공정', scaleText: '  연산 120만 톤  ', materialText: '기존 원료', ...patch });
const create = (industryCode = '01110', patch = {}) => api.post('/sites', body(industryCode, patch));
const reload = id => api.get(`/sites/${id}`);
const search = async code => (await api.get(`/reference/industries?q=${code}`)).find(hit => hit.code === code);
const stored = () => JSON.parse(storage.get(SITES_KEY));
const replaceStored = (id, change) => storage.set(SITES_KEY, JSON.stringify(stored().map(row => row.id === id ? change(row) : row)));
const escapeHtml = value => String(value).replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
const render = (component, props) => renderToStaticMarkup(createElement(component, props));
const assertSelectedIsic = (html, expected) => {
  assert.ok(html.includes(`국제 업종(ISIC) ${escapeHtml(expected.isicCodes)}`));
  assert.ok(html.includes(`title="${escapeHtml(expected.isicNames)}"`));
  assert.ok(!html.includes('placeholder="업종 이름이나 5자리 코드로 찾기'));
};

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  // SiteModal의 지도 모듈은 워커 URL만 초기화한다. 지도 효과는 서버 렌더에서 실행되지 않는다.
  Object.defineProperty(globalThis, 'location', { configurable: true, value: { href: 'http://synthetic.invalid/' } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, industryOf, siteBody, diagnosisApi } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ IndustryPicker } = await server.ssrLoadModule('/src/analysis/site/IndustryPicker.tsx'));
  ({ DiagnosisActivity } = await server.ssrLoadModule('/src/pages/DiagnosisActivity.tsx'));
  ({ SiteModal } = await server.ssrLoadModule('/src/analysis/site/SiteForm.tsx'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
  if (previousLocation) Object.defineProperty(globalThis, 'location', previousLocation);
  else delete globalThis.location;
});

test('복수 ISIC 코드·이름·복수 여부를 재검색 없이 전달하고 응답을 수정하지 않는다', () => {
  const original = structuredClone(multi);
  const converted = industryOf(multi);
  assert.deepEqual(isic(converted), isic(multi));
  assert.deepEqual(multi, original);
});

test('재진입 값은 ISIC4 압력 근거와 ISIC5 후보·출처를 함께 전달하고 저장 요청에서는 제외한다', async () => {
  const mapping = { edition: 'ISIC Rev.5', status: 'AUTO_MAPPED', mappedCode: '9001', requiresActivityDetail: false,
    candidates: [{ code: '9001', title: '합성 ISIC5 후보' }],
    provenance: { versionId: 4, label: '합성 연결 자료', fileSha256: 'a'.repeat(64), sources: { isic: 'ISIC Rev.5' } } };
  const site = { ...(await create()), ...multi, industryMapping: mapping };
  const converted = industryOf(site);
  assert.deepEqual(isic(converted), isic(multi));
  assert.deepEqual(converted.industryMapping, mapping);
  assert.ok(!Object.hasOwn(siteBody(site), 'industryMapping'));
});

test('단일 연결과 미연결은 서버가 준 값 그대로 구분한다', () => {
  const single = { ...multi, isicCodes: '2011', isicNames: '기초 화학물질 제조업', multiIsic: false };
  assert.deepEqual(isic(industryOf(single)), isic(single));
  assert.deepEqual(isic(industryOf({ ...multi, ...emptyIsic })), emptyIsic);
});

test('옛 응답에서 세 필드가 빠졌으면 null/null/false로 초기화한다', () => {
  assert.deepEqual(isic(industryOf({ industryCode: '20111', industryName: '기초 화학', energyMode: null })), emptyIsic);
});

test('사업장이나 업종이 없으면 남아 있는 ISIC를 이전 선택처럼 표시하지 않는다', () => {
  for (const value of [null, undefined, { ...multi, industryCode: null }, { ...multi, industryCode: '' }]) assert.equal(industryOf(value), null);
});

test('복수 여부·코드 이름을 프런트에서 재계산하거나 재정렬하지 않는다', () => {
  const response = { ...multi, isicCodes: 'B, A', isicNames: '두 번째, 첫 번째', multiIsic: false };
  assert.deepEqual(isic(industryOf(response)), isic(response));
});

test('저장 요청은 읽기용 ISIC와 입력 변경 번호를 포함하지 않는다', async () => {
  const site = { ...(await create()), ...multi, inputRevision: 123 };
  const request = siteBody(site, { processText: '수정 공정' });
  for (const key of ['isicCodes', 'isicNames', 'multiIsic', 'inputRevision']) assert.ok(!Object.hasOwn(request, key));
  assert.equal(request.scaleText, site.scaleText);
  assert.equal(request.areaHa, 12.34);
  assert.deepEqual(request.boundary, boundary);
  assert.equal(request.processText, '수정 공정');
});

test('업종 선택 부품은 초기 응답의 ISIC 코드와 이름 툴팁을 바로 표시한다', () => {
  const html = render(IndustryPicker, { id: 'isic-picker', value: industryOf(multi), energy: null,
    onChange: () => {}, onEnergy: () => {} });
  assertSelectedIsic(html, multi);
});

test('저장 후 재조회한 사업장으로 진단 화면을 다시 구성하면 ISIC가 표시된다', async () => {
  const site = await reload((await create()).id);
  const html = render(DiagnosisActivity, { site, hasResult: false, open: true, onStart: () => {}, onDone: () => {} });
  assertSelectedIsic(html, site);
});

test('사업장 수정 대화상자도 재조회 응답의 ISIC를 초기 표시한다', async () => {
  const site = await reload((await create()).id);
  const html = render(SiteModal, { site, onClose: () => {}, onSaved: () => {} });
  assertSelectedIsic(html, site);
});

test('미연결·옛 응답으로 진단을 다시 열면 이전 국제 업종 줄을 표시하지 않는다', async () => {
  const site = await create();
  for (const blank of [{ ...site, ...emptyIsic }, (({ isicCodes: _codes, isicNames: _names, multiIsic: _multi, ...old }) => old)(site)]) {
    const html = render(DiagnosisActivity, { site: blank, hasResult: false, open: true, onStart: () => {}, onDone: () => {} });
    assert.ok(!html.includes('국제 업종(ISIC)'));
  }
});

test('복수 업종 검색→등록→목록·상세 재조회는 같은 ISIC 세 값을 유지한다', async () => {
  const hit = await search('01110');
  assert.equal(hit.multiIsic, true);
  const created = await create(hit.code);
  const list = await api.get('/sites');
  const detail = await reload(created.id);
  for (const value of [created, list.find(row => row.id === created.id), detail]) assert.deepEqual(isic(value), isic(hit));
  assert.deepEqual(industryOf(detail), { ...hit, encoreRows: null, industryMapping: hit.industryMapping ?? null });
});

test('이름·공정만 수정해도 ISIC와 경계·ha·규모·원료는 유지된다', async () => {
  const site = await create();
  const changed = await api.put(`/sites/${site.id}`, siteBody(site, { name: '변경 이름', processText: '변경 공정' }));
  const detail = await reload(site.id);
  assert.deepEqual(isic(changed), isic(site));
  assert.deepEqual(isic(detail), isic(site));
  for (const key of ['industryCode', 'energySource', 'areaHa', 'boundary', 'scaleText', 'materialText', 'activityNote']) assert.deepEqual(detail[key], site[key]);
  assert.equal(detail.processText, '변경 공정');
});

test('복수 업종을 단일 업종으로 바꾸면 이전 코드·이름·복수 여부가 남지 않는다', async () => {
  const site = await create();
  const hit = await search('20111');
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: hit.code }));
  assert.deepEqual(isic(await reload(site.id)), isic(hit));
  assert.equal((await reload(site.id)).multiIsic, false);
});

test('업종을 해제하면 목록·상세의 국제 업종도 null/null/false가 된다', async () => {
  const site = await create();
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: null }));
  const detail = await reload(site.id);
  assert.equal(detail.industryCode, null);
  assert.equal(industryOf(detail), null);
  assert.deepEqual(isic(detail), emptyIsic);
  assert.deepEqual(isic((await api.get('/sites')).find(row => row.id === site.id)), emptyIsic);
});

test('합성 미연결 업종은 선택·저장해도 국제 업종을 생성하지 않는다', async () => {
  const hits = await api.get('/reference/industries?q=미연결');
  const hit = hits.find(row => row.isicCodes == null && row.isicNames == null && row.multiIsic === false);
  assert.ok(hit, 'DEV mock에 명시된 합성 미연결 업종 fixture가 필요하다');
  const site = await create(hit.code);
  assert.equal(site.industryCode, hit.code);
  assert.deepEqual(isic(await reload(site.id)), emptyIsic);
});

test('이전 세션의 ISIC 없는 사업장은 읽기에서 복원하고 원본 입력을 변경하지 않는다', async () => {
  const site = await create();
  replaceStored(site.id, row => {
    delete row.isicCodes; delete row.isicNames; delete row.multiIsic;
    return row;
  });
  const rawBefore = storage.get(SITES_KEY);
  const hit = await search(site.industryCode);
  assert.deepEqual(isic(await reload(site.id)), isic(hit));
  assert.deepEqual(isic((await api.get('/sites')).find(row => row.id === site.id)), isic(hit));
  assert.equal(storage.get(SITES_KEY), rawBefore, '조회 자체가 사용자 입력을 다시 저장하지 않는다');
});

test('오래되거나 잘못 저장된 참고값은 현재 mock 기준표로 교체된다', async () => {
  const site = await create('20111');
  replaceStored(site.id, row => ({ ...row, isicCodes: '이전 코드', isicNames: '이전 이름', multiIsic: true }));
  assert.deepEqual(isic(await reload(site.id)), isic(await search('20111')));
});

test('옛 mock의 알 수 없는 업종은 다른 업종의 ISIC를 물려받지 않는다', async () => {
  const site = await create();
  replaceStored(site.id, row => ({ ...row, industryCode: 'OLD_UNKNOWN', isicCodes: '이전 코드', isicNames: '이전 이름', multiIsic: true }));
  const detail = await reload(site.id);
  assert.equal(detail.industryCode, 'OLD_UNKNOWN');
  assert.deepEqual(isic(detail), emptyIsic);
});

test('읽기용 참고값을 보정해도 기존 진단의 입력·최신성을 변경하지 않는다(mock)', async () => {
  const site = await create();
  const initial = await diagnosisApi.run(site.id);
  replaceStored(site.id, row => ({ ...row, isicCodes: '낡은 참고값', multiIsic: false }));
  await reload(site.id);
  const latest = await diagnosisApi.latest(site.id);
  assert.equal(latest.stale, false);
  assert.equal(latest.id, initial.id);
  assert.deepEqual(latest.input, initial.input);
});

test('동일 입력과 이름만 저장은 최신, 업종 변경·복원은 과거, 새 진단은 최신(mock)', async () => {
  const site = await create();
  await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  await api.put(`/sites/${site.id}`, siteBody(site, { name: '이름만 변경' }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: '20111' }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  await api.put(`/sites/${site.id}`, siteBody(site));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  await diagnosisApi.run(site.id);
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
});

test('발전원 선택 업종은 발전원과 ISIC를 함께 보존한다', async () => {
  const site = await create('35119', { energySource: 'E01' });
  const hit = await search('35119');
  assert.deepEqual(isic(site), isic(hit));
  await api.put(`/sites/${site.id}`, siteBody(site, { name: '발전 사업장 수정' }));
  const detail = await reload(site.id);
  assert.equal(detail.energySource, 'E01');
  assert.equal(industryOf(detail).energyMode, 'select');
  assert.deepEqual(isic(detail), isic(hit));
});

test('요청에 섞인 읽기용 ISIC는 mock 저장 응답의 기준표 값을 덮어쓰지 못한다', async () => {
  const site = await create('20111', { isicCodes: '임의 값', isicNames: '임의 이름', multiIsic: true });
  assert.deepEqual(isic(site), isic(await search('20111')));
});

test('저장 실패는 기존 ISIC·다른 입력·진단을 변경하지 않는다(mock)', async () => {
  const site = await create();
  const assessment = await diagnosisApi.run(site.id);
  await assert.rejects(() => api.put(`/sites/${site.id}`, siteBody(site, { name: '', industryCode: '20111' })));
  assert.deepEqual(await reload(site.id), site);
  assert.deepEqual(await diagnosisApi.latest(site.id), assessment);
});

test('저장 성공 후 진단 실패해도 새 업종 ISIC와 저장한 입력은 남는다(mock)', async () => {
  const site = await create();
  const oldAssessment = await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: '35119', energySource: null, scaleText: '33.058 ㎡' }));
  await assert.rejects(() => diagnosisApi.run(site.id), /발전원을/);
  const detail = await reload(site.id);
  assert.deepEqual(isic(detail), isic(await search('35119')));
  assert.equal(detail.scaleText, '33.058 ㎡');
  assert.equal(detail.processText, site.processText);
  assert.equal(detail.materialText, site.materialText);
  assert.equal(detail.areaHa, site.areaHa);
  assert.deepEqual(detail.boundary, site.boundary);
  const latest = await diagnosisApi.latest(site.id);
  assert.equal(latest.id, oldAssessment.id);
  assert.equal(latest.stale, true);
});
