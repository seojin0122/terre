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
const render = issues => renderToStaticMarkup(createElement(DiagnosisIssues, { issues }));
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
  assert.equal(lockCards(render(a.issues)), 0);
});

test('제한 켜고 0건: 이슈가 모두 잠기고 순위 · 그룹만 온다(이름 · 근거 없음). 화면은 잠금 카드 4개(해당 없음 제외)', async () => {
  await policy(true, ['ALL'], 0);
  const a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [true, true, true, true, true]);
  assert.deepEqual(a.issues[0], { rank: 1, locked: true, group: 'FIRST' });
  assert.ok(a.issues.every(i => !('name' in i) && !('evidence' in i)));
  const html = render(a.issues);
  assert.equal(lockCards(html), 4);
  assert.ok(html.includes('세부 내용 잠김'));
  assert.ok(!html.includes('합성 예시'), '잠긴 이슈 이름이 화면에 없다');
});

test('그룹 · 건수를 바꾸면 다음 조회부터 바뀐다: FIRST 1건 → CHECK·REFERENCE 1건 → ALL 2건 → 전체 무료 복구', async () => {
  await policy(true, ['FIRST'], 1);
  let a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 물 이용']);
  assert.ok(a.issues[0].evidence.length > 0, '연 이슈의 근거는 그대로 온다');

  await policy(true, ['CHECK', 'REFERENCE'], 1);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 토지 이용'], '고른 그룹 안에서 순위 순');

  await policy(true, ['ALL'], 2);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(openNames(a), ['합성 예시 · 물 이용', '합성 예시 · 토지 이용']);
  const html = render(a.issues);
  assert.equal(lockCards(html), 2);
  assert.ok(html.includes('합성 예시 · 물 이용'));

  await policy(false, ['ALL'], 0);
  a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [false, false, false, false, false], '제한을 끄면 그룹 · 건수와 상관없이 전체 무료');
});

test('해당 없음은 ALL 이어도 무료로 열리지 않는다', async () => {
  await policy(true, ['ALL'], 1000);
  const a = await latestAs('corp@terre.dev');
  assert.deepEqual(lockedOf(a), [false, false, false, false, true]);
});

test('PRO 기업 담당자 · 컨설턴트 · 관리자는 제한과 상관없이 전부 연다', async () => {
  await policy(true, ['ALL'], 0);
  storage.set('terre.mock.orgPlans', JSON.stringify({ [site.orgId]: 'PRO' }));
  assert.deepEqual(lockedOf(await latestAs('corp@terre.dev')), [false, false, false, false, false], 'PRO');
  storage.delete('terre.mock.orgPlans');
  assert.deepEqual(lockedOf(await latestAs('consultant@terre.dev')), [false, false, false, false, false], '컨설턴트');
  assert.deepEqual(lockedOf(await latestAs('admin@terre.dev')), [false, false, false, false, false], '관리자');
  assert.ok(lockedOf(await latestAs('corp@terre.dev')).every(Boolean), '같은 진단도 FREE 기업 담당자에게는 잠긴다');
});

test('정책이 손상되면 FREE 기업 담당자에게 아무것도 열지 않는다(닫힘)', async () => {
  storage.set('terre.mock.serviceSettings', '{손상');
  assert.ok(lockedOf(await latestAs('corp@terre.dev')).every(Boolean));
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
  await policy(false);
  assert.deepEqual(openNames(await latestAs('corp@terre.dev')), before.map(i => i.name));
});
