// 합성 저장소·API 계약 회귀이며 실제 배포 API 성공을 주장하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
let server, api, actionApi, ApiError;
const storage = new Map();
const original = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null, setItem: (key, value) => storage.set(key, String(value)), removeItem: key => storage.delete(key),
  } });
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' } });
  ({ api, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ actionApi } = await server.ssrLoadModule('/src/lib/actionApi.ts'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});
after(async () => { await server?.close(); if (original) Object.defineProperty(globalThis, 'sessionStorage', original); else delete globalThis.sessionStorage; });
const reject = async (promise, status) => {
  const e = await promise.then(() => assert.fail('거절되어야 합니다.'), e => e);
  assert.ok(e instanceof ApiError); assert.equal(e.status, status);
};
const bodyOf = s => ({ name: s.name, regionCode: s.regionCode, lat: s.lat, lng: s.lng, areaHa: s.areaHa,
  boundary: s.boundary, activityNote: s.activityNote, industryCode: s.industryCode, energySource: s.energySource,
  processText: s.processText, scaleText: s.scaleText, materialText: s.materialText });
let site, assessment;

test('진단 전·진단 생성·최근 조회는 사업장·활동 스냅샷을 일관되게 전달한다', async () => {
  site = await api.post('/sites', { name: '69번 합성 사업장', lat: 34.94, lng: 127.5, industryCode: '20111',
    areaHa: 12.34, boundary: null, energySource: null, activityNote: '합성 활동', processText: '합성 공정', scaleText: null, materialText: '합성 원료' });
  assert.equal(await actionApi.latest(site.id), undefined);
  assessment = await api.post(`/sites/${site.id}/assessments`);
  assert.equal(assessment.stale, false);
  assert.equal(assessment.actionSnapshotAvailable, true);
  assert.equal(assessment.site.id, site.id);
  assert.deepEqual(await actionApi.latest(site.id), assessment);
});

test('추천·효과·난이도 정렬과 반복 조회는 진단 당시 활동을 보존한다', async () => {
  const priority = await actionApi.plan(assessment.id, 'priority');
  assert.equal(priority.groups.length, 4);
  assert.equal(priority.groups[0].issueGroup, 'FIRST');
  const effect = await actionApi.plan(assessment.id, 'effect');
  const difficulty = await actionApi.plan(assessment.id, 'difficulty');
  assert.equal(effect.groups[0].effect, '높음');
  assert.equal(difficulty.groups[0].difficulty, '낮음');
  assert.deepEqual(await actionApi.plan(assessment.id, 'priority'), priority);
});

test('입력 변경·원래 값 복원 후에도 과거 상태를 유지하고 새 진단만 현재가 된다', async () => {
  const body = bodyOf(site);
  await api.put(`/sites/${site.id}`, { ...body, scaleText: '923.4' });
  assert.equal((await actionApi.latest(site.id)).stale, true);
  await api.put(`/sites/${site.id}`, body);
  assert.equal((await actionApi.latest(site.id)).stale, true);
  const rerun = await api.post(`/sites/${site.id}/assessments`);
  assert.notEqual(rerun.id, assessment.id);
  assert.equal(rerun.stale, false);
  assert.equal(rerun.actionSnapshotAvailable, true);
});

test('활동 스냅샷이 없는 과거 기록을 현재 활동으로 대체하지 않는다', async () => {
  const saved = JSON.parse(storage.get('terre.mock.assessments'));
  delete saved.at(-1).actionPlan;
  storage.set('terre.mock.assessments', JSON.stringify(saved));
  const legacy = await actionApi.latest(site.id);
  assert.equal(legacy.actionSnapshotAvailable, false);
  assert.deepEqual((await actionApi.plan(legacy.id, 'priority')).groups, []);
});

test('공시 준비는 기준·기업 범위를 사용하며 활동 선택으로 근거 상태를 바꾸지 않는다', async () => {
  const before = await actionApi.preparation('TNFD');
  const items = await api.get('/report/items?framework=TNFD');
  assert.deepEqual(before.indicators.map(i => i.indicatorId), items.map(i => i.id));
  assert.ok(before.indicators.every(i => ['FULFILLED', 'EXPLAINED', 'OPEN'].includes(i.status)));
  assert.equal(before.indicators[0].sites.length, 0, '합성 API에 없는 사업장 상태를 기업 전체 상태로 만들지 않는다');
  await actionApi.plan(assessment.id, 'priority');
  assert.deepEqual(await actionApi.preparation('TNFD'), before);
  assert.equal((await actionApi.preparation('CDSB')).framework, 'CDSB');
  await reject(actionApi.preparation('BAD'), 404);
  await reject(actionApi.preparation('TNFD', 9999), 403);
});

test('문의 명시 동의·필수 값·기업 권한을 검사하고 동의 후 접수번호를 반환한다', async () => {
  const input = { type: 'PROJECT', activityGroup: null, siteId: site.id, contactName: '합성 담당자', email: 'qa@example.invalid', wishPeriod: '미정', message: '일반 프로젝트 상담', agree: false };
  await reject(actionApi.inquire(input), 400);
  await reject(actionApi.inquire({ ...input, agree: true, email: '' }), 400);
  const receipt = await actionApi.inquire({ ...input, agree: true });
  assert.equal(receipt.status, 'NEW'); assert.ok(receipt.ticketNo);
  assert.ok(![...storage.values()].some(value => value.includes(input.email)));
  await api.post('/auth/login', { email: 'consultant@terre.dev', password: 'synthetic-test' });
  await reject(actionApi.inquire({ ...input, agree: true }), 403);
  const org = await actionApi.preparation('TNFD', 10);
  assert.equal(org.framework, 'TNFD');
});

test('다른 기업의 진단은 활동 후보를 노출하지 않는다', async () => {
  await api.post('/auth/signup', { email: 'action69-other@example.invalid', password: 'Synthetic123!', name: '합성 담당자', orgName: '합성 별도 기업', agreedTerms: true });
  await reject(actionApi.plan(assessment.id, 'priority'), 404);
});
