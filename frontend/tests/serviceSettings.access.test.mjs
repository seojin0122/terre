// 관리자 무료 열람 범위(#98) → 개발용 mock 의 진단 결과 · 활동 추천 응답 → 실제 진단 이슈 컴포넌트(DiagnosisIssues)의 서버 렌더 결과를 검사한다.
// 실제 API · 브라우저 검사는 아니다. mock 은 팀 97 IssueAccessService 규칙(제한을 켠 FREE 기업 담당자만 그룹 · 순위 · 건수로 공개)을 흉내 낸다.
// 합성 진단 이슈 순서: FIRST · CHECK · REFERENCE · INCALCULABLE · NOT_RELEVANT. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server, api, adminServiceSettingsApi, DiagnosisIssues;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, adminServiceSettingsApi } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ DiagnosisIssues } = await server.ssrLoadModule('/src/pages/DiagnosisIssues.tsx'));
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const login = email => api.post('/auth/login', { email, password: 'synthetic-test' });
const BASE = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];
const policy = async (paywallEnabled, freeIssueGroups = ['FIRST'], freeIssueLimit = 3) => {
  await login('admin@terre.dev');
  await adminServiceSettingsApi.update({ paywallEnabled, freeIssueGroups, freeIssueLimit,
    speciesFieldsByRole: { CORP: BASE, CONSULTANT: BASE, ADMIN: BASE } });
};
let site;
const latestAs = async email => { await login(email); return api.get(`/sites/${site.id}/assessments/latest`); };
const lockedOf = a => a.issues.map(i => i.locked === true);
const openNames = a => a.issues.filter(i => !i.locked).map(i => i.name);
// 실제 Diagnosis.tsx 와 같은 연결: detailLocked={a.issueLimit != null}
const render = a => renderToStaticMarkup(createElement(DiagnosisIssues, { issues: a.issues, detailLocked: a.issueLimit != null }));
const RESTRICTED = '이슈의 근거와 신뢰도 세부는 무료 열람 범위에 포함되지 않습니다.';
const PAID = ['product', 'locationNote', 'evidence'];
/** 제한 없는 응답: 상세가 저장된 그대로 오고 issueLimit 이 없다 */
const assertFullDetail = (a, label) => {
  assert.equal(a.issueLimit ?? null, null, `${label}: issueLimit 없음`);
  assert.ok(a.issues[0].evidence.length > 0 && a.issues[0].locationNote, `${label}: 상세 유지`);
  assert.ok(!render(a).includes(RESTRICTED), `${label}: 제한 안내 없음`);
};
const lockCards = html => html.split('dg-issue-locked').length - 1;
const storedIssues = () => JSON.parse(storage.get('terre.mock.assessments'))[0].issues;

beforeEach(async () => {
  storage.clear();
  await login('corp@terre.dev');
  site = await api.post('/sites', { name: '98번 합성 사업장', lat: 34.94, lng: 127.5, industryCode: '20111', areaHa: 1,
    boundary: null, energySource: null, activityNote: null, processText: null, scaleText: null, materialText: null });
  await api.post(`/sites/${site.id}/assessments`);
});

test('기본(전체 무료): 무료 기업 담당자에게도 모든 이슈가 열리고 잠금 카드가 없다', async () => {
  const a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [false, false, false, false, false]);
  assert.equal(lockCards(render(a)), 0);
  assertFullDetail(a, '전체 무료');
});

test('제한 켜고 0건: 이슈가 모두 잠기고 순위 · 그룹만 온다(이름 · 근거 없음). 화면은 잠금 카드 4개(해당 없음 제외)', async () => {
  await policy(true, ['ALL'], 0);
  const a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [true, true, true, true, true]);
  assert.deepEqual(a.issues[0], { rank: 1, locked: true, group: 'FIRST' });
  assert.ok(a.issues.every(i => !('name' in i) && !('evidence' in i)));
  assert.equal(a.issueLimit, 0, '0건도 제한 상태라 issueLimit 은 null 이 아닌 0');
  const html = render(a);
  assert.equal(lockCards(html), 4);
  assert.ok(html.includes('세부 내용 잠김'));
  assert.ok(!html.includes('합성 예시'), '잠긴 이슈 이름이 화면에 없다');
});

test('그룹 · 건수를 바꾸면 다음 조회부터 바뀐다: FIRST 1건 → CHECK·REFERENCE 1건 → ALL 2건 → 전체 무료 복구', async () => {
  await policy(true, ['FIRST'], 1);
  let a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 물 이용']);
  assert.equal(a.issueLimit, 1);
  for (const key of PAID) assert.ok(!(key in a.issues[0]), `무료로 연 이슈도 유료 상세 ${key} 는 응답에 없다`);
  assert.equal(a.issues[0].group, 'FIRST', '미리보기(이름 · 그룹 · 압력 수준)는 남는다');
  assert.equal(a.issues[0].pressureLevel, 'H');
  let html = render(a);
  assert.ok(html.includes('합성 예시 · 물 이용'));
  assert.ok(!html.includes('물 이용 압력: 높음(합성 자료).'), '근거 문장이 화면에 없다');
  assert.ok(!html.includes('합성 위치 판정 자료입니다.'), '위치 설명이 화면에 없다');
  assert.ok(html.includes(RESTRICTED), '실제 컴포넌트가 상세 제한을 안내한다');

  await policy(true, ['CHECK', 'REFERENCE'], 1);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 토지 이용'], '고른 그룹 안에서 순위 순');

  await policy(true, ['ALL'], 2);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 물 이용', '합성 예시 · 토지 이용']);
  assert.equal(a.issueLimit, 2);
  html = render(a);
  assert.equal(lockCards(html), 2);
  assert.ok(html.includes('합성 예시 · 물 이용'));

  await policy(false, ['ALL'], 0);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [false, false, false, false, false], '제한을 끄면 그룹 · 건수와 상관없이 전체 무료');
  assertFullDetail(a, '제한 꺼짐');
});

test('해당 없음은 ALL 이어도 무료로 열리지 않는다', async () => {
  await policy(true, ['ALL'], 1000);
  const a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [false, false, false, false, true]);
});

test('PRO 기업 담당자 · 컨설턴트 · 관리자는 제한과 상관없이 전부 연다', async () => {
  await policy(true, ['ALL'], 0);
  storage.set('terre.mock.orgPlans', JSON.stringify({ [site.orgId]: 'PRO' }));
  for (const [email, label] of [['corp@terre.dev', 'PRO'], ['consultant@terre.dev', '컨설턴트'], ['admin@terre.dev', '관리자']]) {
    if (label === '컨설턴트') storage.delete('terre.mock.orgPlans');
    const a = await latestAs(email);
    assert.deepEqual(lockedOf(a), [false, false, false, false, false], label);
    assertFullDetail(a, label);
  }
  assert.ok(lockedOf(await latestAs('corp@terre.dev')).every(Boolean), '같은 진단도 FREE 기업 담당자에게는 잠긴다');
});

test('정책이 손상되면 FREE 기업 담당자에게 아무것도 열지 않는다(닫힘)', async () => {
  storage.set('terre.mock.serviceSettings', '{손상');
  const a = await latestAs('corp@terre.dev');
  assert.ok(lockedOf(a).every(Boolean));
  assert.equal(a.issueLimit, 0);
  assert.deepEqual(lockedOf(await latestAs('consultant@terre.dev')), [false, false, false, false, false]);
});

test('활동 추천도 같은 공개 이슈만 보내고 가린 그룹 · 이슈 수를 알린다', async () => {
  await login('corp@terre.dev');
  const assessment = await api.get(`/sites/${site.id}/assessments/latest`);
  const all = await api.get(`/assessments/${assessment.id}/actions`);
  assert.equal(all.lockedGroups, null);
  await policy(true, ['FIRST'], 1);
  await login('corp@terre.dev');
  const limited = await api.get(`/assessments/${assessment.id}/actions`);
  assert.deepEqual(limited.groups.map(g => g.issueCode), ['SYNTH_WATER']);
  assert.equal(limited.lockedGroups, all.groups.length - 1);
  assert.equal(limited.lockedIssues, all.groups.length - 1);
});

test('조회할 때만 투영한다: 제한을 바꿔 다시 받아도 저장된 진단 스냅샷은 그대로다', async () => {
  const before = structuredClone(storedIssues());
  await policy(true, ['ALL'], 0);
  await latestAs('corp@terre.dev');
  assert.deepEqual(storedIssues(), before);
  assert.ok(storedIssues().every(i => i.locked === false && typeof i.name === 'string'));
  await policy(true, ['FIRST'], 1);
  await latestAs('corp@terre.dev');
  assert.deepEqual(storedIssues(), before, '상세를 뺀 응답을 만들어도 저장된 근거는 그대로다');
  await policy(false);
  assert.deepEqual(openNames(await latestAs('corp@terre.dev')), before.map(i => i.name));
});
