// 실제 API 검사가 아니다. 저장 요청 계약·재조회·과거 진단 판정의 개발용 mock 회귀 검사.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { cancelScaleChange, changeScaleUnit, createScaleDraft, deleteLegacyScale, editScale, replaceLegacyScale, scaleStorage } from '../src/lib/activityScale.ts';

let server;
let api;
let siteBody;
let diagnosisApi;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, siteBody, diagnosisApi } = await server.ssrLoadModule('/src/lib/api.ts'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const boundary = { type: 'Polygon', coordinates: [[[127.5, 34.94], [127.501, 34.94], [127.501, 34.941], [127.5, 34.94]]] };
const body = scaleText => ({ name: '100번 합성 검증', lat: 34.94, lng: 127.5, industryCode: '20111',
  areaHa: 12.34, boundary, energySource: null, activityNote: '기존 활동', processText: '기존 공정', scaleText, materialText: '기존 원료' });

test('규모만 변경해 PUT/GET: 문자열 계약·도형·ha·업종·공정·원료 보존', async () => {
  const site = await api.post('/sites', body(null));
  const draft = editScale(changeScaleUnit(createScaleDraft(null), 'pyeong'), '10');
  const request = siteBody(site, { scaleText: scaleStorage(draft) });
  assert.equal(typeof request.scaleText, 'string');
  assert.deepEqual(request, { ...body(null), scaleText: '33.058 ㎡' });
  await api.put(`/sites/${site.id}`, request);
  const reloaded = await api.get(`/sites/${site.id}`);
  assert.equal(reloaded.scaleText, '33.058 ㎡');
  assert.equal(reloaded.areaHa, 12.34);
  assert.deepEqual(reloaded.boundary, boundary);
  for (const key of ['industryCode', 'energySource', 'processText', 'materialText', 'activityNote']) assert.equal(reloaded[key], site[key]);
  assert.equal(createScaleDraft(reloaded.scaleText).text, '33.058');
});

test('동일 값 저장은 mock 진단 유지, 규모 변경은 과거 진단, 새 진단 후 최신', async () => {
  const site = await api.post('/sites', body('00100.00 ㎡'));
  await diagnosisApi.run(site.id);
  const same = editScale(createScaleDraft(site.scaleText), '100.00000');
  await api.put(`/sites/${site.id}`, siteBody(site, { scaleText: scaleStorage(same) }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  const changed = editScale(same, '101');
  await api.put(`/sites/${site.id}`, siteBody(site, { scaleText: scaleStorage(changed) }));
  const old = await diagnosisApi.latest(site.id);
  assert.equal(old.stale, true);
  assert.equal(old.input.scaleText, '00100.00 ㎡');
  await api.put(`/sites/${site.id}`, siteBody(site));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true, '규모를 되돌려도 입력 버전이 돌아간 것으로 보지 않는다');
  await api.put(`/sites/${site.id}`, siteBody(site, { scaleText: scaleStorage(changed) }));
  const latest = await diagnosisApi.run(site.id);
  assert.equal(latest.stale, false);
  assert.equal(latest.input.scaleText, '101 ㎡');
  assert.deepEqual(latest.pressures, old.pressures, '규모를 점수 보정식에 추가하지 않는다');
});

test('이름만 수정하면 진단은 최신, 공정·원료·발전원 변경은 과거 진단(mock)', async () => {
  const site = await api.post('/sites', body('10 ㎡'));
  await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { name: '이름만 변경' }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  for (const patch of [{ processText: '다른 공정' }, { materialText: '다른 원료' }, { industryCode: '35119', energySource: 'E01' }]) {
    await api.put(`/sites/${site.id}`, siteBody(site));
    await diagnosisApi.run(site.id);
    await api.put(`/sites/${site.id}`, siteBody(site, patch));
    assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  }
});

test('0과 null을 구별하고 기존 자유 입력은 다른 필드를 저장해도 유지', async () => {
  for (const original of ['0 ㎡', null, '연산 120만 톤', '100']) {
    const site = await api.post('/sites', body(original));
    await api.put(`/sites/${site.id}`, siteBody(site, { processText: '공정 변경', scaleText: scaleStorage(createScaleDraft(original)) }));
    assert.equal((await api.get(`/sites/${site.id}`)).scaleText, original);
  }
});

test('사업장 저장 성공 후 진단 실패해도 입력은 남는다(mock)', async () => {
  const site = await api.post('/sites', body('1 ㎡'));
  // mock에 있는 실제 실패 경로: 발전원 선택 업종인데 발전원이 없으면 진단 실패.
  // UI는 이 입력을 먼저 막는다. 여기서는 저장과 진단이 별도 요청임을 확인한다.
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: '35119', energySource: null, scaleText: '2 ㎡' }));
  await assert.rejects(() => diagnosisApi.run(site.id), /발전원을/);
  assert.equal((await api.get(`/sites/${site.id}`)).scaleText, '2 ㎡');
});

test('기존 기록 유지·삭제 취소·숫자 교체·명시 삭제 후 재조회와 다른 입력 보존', async () => {
  const original = '  연산 120만 톤  ';
  const site = await api.post('/sites', body(original));
  const draft = createScaleDraft(original);
  await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { scaleText: scaleStorage(draft) }));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  const pending = deleteLegacyScale(draft);
  assert.equal((await api.get(`/sites/${site.id}`)).scaleText, original, '삭제 예약은 아직 저장하지 않는다');
  const inputs = { processText: '작성 중인 공정', materialText: '작성 중인 원료' };
  const cancelled = cancelScaleChange(pending);
  await api.put(`/sites/${site.id}`, siteBody(site, { ...inputs, scaleText: scaleStorage(cancelled) }));
  let reloaded = await api.get(`/sites/${site.id}`);
  assert.equal(reloaded.scaleText, original);
  assert.equal(reloaded.processText, inputs.processText);
  assert.equal(reloaded.materialText, inputs.materialText);

  const replacing = editScale(changeScaleUnit(replaceLegacyScale(cancelled), 'pyeong'), '10');
  await api.put(`/sites/${site.id}`, siteBody(reloaded, { scaleText: scaleStorage(replacing) }));
  assert.equal((await api.get(`/sites/${site.id}`)).scaleText, '33.058 ㎡');
  // 기존 원문으로 되돌려도 이미 지난 진단은 최신이 되지 않는다.
  await api.put(`/sites/${site.id}`, siteBody(reloaded));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(reloaded, { scaleText: scaleStorage(pending) }));
  reloaded = await api.get(`/sites/${site.id}`);
  assert.equal(reloaded.scaleText, null);
  assert.equal(createScaleDraft(reloaded.scaleText).text, '');
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  for (const [key, expected] of Object.entries(inputs)) assert.equal(reloaded[key], expected);
  assert.equal(reloaded.areaHa, 12.34);
  assert.deepEqual(reloaded.boundary, boundary);
  assert.equal(reloaded.industryCode, site.industryCode);
  assert.equal(reloaded.energySource, site.energySource);
  await diagnosisApi.run(site.id);
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
});

test('사업장 저장 실패는 기존 원문과 진단을 변경하지 않는다(mock)', async () => {
  const site = await api.post('/sites', body('  연산 120만 톤  '));
  await diagnosisApi.run(site.id);
  const deleting = deleteLegacyScale(createScaleDraft(site.scaleText));
  await assert.rejects(() => api.put(`/sites/${site.id}`, siteBody(site, { name: '', scaleText: scaleStorage(deleting) })));
  assert.equal((await api.get(`/sites/${site.id}`)).scaleText, site.scaleText);
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
});
