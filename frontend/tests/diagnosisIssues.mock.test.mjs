// 실제 HTTP API 검사가 아니다. 합성 mock 진단의 이슈 저장·재조회·스냅샷 분리 회귀 검사.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { readDiagnosisIssues } from '../src/lib/diagnosisIssues.ts';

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
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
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

const body = name => ({ name, lat: 34.94, lng: 127.5, industryCode: '20111', areaHa: 12.34,
  boundary: { type: 'Polygon', coordinates: [[[127.5, 34.94], [127.501, 34.94], [127.501, 34.941], [127.5, 34.94]]] },
  energySource: null, activityNote: '합성 활동', processText: '합성 공정', scaleText: '100 ㎡', materialText: '합성 원료' });
const createSite = name => api.post('/sites', body(name));
const ASSESS_KEY = 'terre.mock.assessments';

test('새 진단의 고정 합성 이슈가 재조회에서도 그대로 보존된다', async () => {
  const site = await createSite('83 이슈 재조회');
  const initial = await diagnosisApi.run(site.id);
  assert.ok(initial.issues.length >= 4);
  assert.deepEqual(readDiagnosisIssues(initial.issues).groups.map(group => group.code), ['FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE']);
  assert.deepEqual(await diagnosisApi.latest(site.id), initial);
});

test('호출자가 응답 이슈를 수정해도 저장된 진단 스냅샷은 변하지 않는다', async () => {
  const site = await createSite('83 응답 복사');
  const initial = await diagnosisApi.run(site.id);
  const expected = structuredClone(initial.issues);
  initial.issues[0].name = '클라이언트에서 바꾼 이름';
  initial.issues[0].evidence.push('클라이언트가 추가한 근거');
  const reloaded = await diagnosisApi.latest(site.id);
  assert.deepEqual(reloaded.issues, expected);
  reloaded.issues.pop();
  assert.deepEqual((await diagnosisApi.latest(site.id)).issues, expected);
});

test('동일 입력은 최신, 변경·원래 값 복원은 과거 결과, 새 진단은 새 스냅샷', async () => {
  const site = await createSite('83 입력과 스냅샷');
  const initial = await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site));
  assert.equal((await diagnosisApi.latest(site.id)).stale, false);
  await api.put(`/sites/${site.id}`, siteBody(site, { scaleText: '200 ㎡', processText: '변경 공정' }));
  const changed = await diagnosisApi.latest(site.id);
  assert.equal(changed.stale, true);
  assert.equal(changed.input.scaleText, '100 ㎡');
  assert.deepEqual(changed.issues, initial.issues, '현재 입력으로 지난 진단의 이슈를 재계산하지 않는다');
  await api.put(`/sites/${site.id}`, siteBody(site));
  assert.equal((await diagnosisApi.latest(site.id)).stale, true);
  const next = await diagnosisApi.run(site.id);
  assert.notEqual(next.id, initial.id);
  assert.equal(next.stale, false);
  assert.deepEqual(next.issues, initial.issues, '이 fixture는 회사 계산식이 아닌 고정 합성 값이다');
  assert.deepEqual(await diagnosisApi.latest(site.id), next);
});

test('사업장별 최근 진단을 분리하고 미진단 사업장에 다른 결과가 붙지 않는다', async () => {
  const first = await createSite('83 사업장 A');
  const second = await createSite('83 사업장 B');
  const assessmentA = await diagnosisApi.run(first.id);
  assert.equal(await diagnosisApi.latest(second.id), undefined);
  await api.put(`/sites/${second.id}`, siteBody(second, { materialText: 'B 원료' }));
  const assessmentB = await diagnosisApi.run(second.id);
  assert.notEqual(assessmentA.id, assessmentB.id);
  assert.equal((await diagnosisApi.latest(first.id)).id, assessmentA.id);
  assert.equal((await diagnosisApi.latest(first.id)).input.materialText, '합성 원료');
  assert.equal((await diagnosisApi.latest(second.id)).input.materialText, 'B 원료');
  await api.put(`/sites/${first.id}`, siteBody(first, { scaleText: null }));
  assert.equal((await diagnosisApi.latest(first.id)).stale, true);
  assert.equal((await diagnosisApi.latest(second.id)).stale, false);
});

test('과거 issues 누락 기록을 0건이나 새 합성 이슈로 보충하지 않는다', async () => {
  const site = await createSite('83 과거 기록');
  const initial = await diagnosisApi.run(site.id);
  const records = JSON.parse(storage.get(ASSESS_KEY));
  delete records.find(record => record.id === initial.id).issues;
  storage.set(ASSESS_KEY, JSON.stringify(records));
  const legacy = await diagnosisApi.latest(site.id);
  assert.equal(legacy.issues, undefined);
  assert.equal(readDiagnosisIssues(legacy.issues).state, 'unavailable');
  assert.equal(legacy.id, initial.id);
  assert.deepEqual(legacy.pressures, initial.pressures);
});

test('저장 실패는 이전 이슈와 최신 상태를 그대로 유지한다', async () => {
  const site = await createSite('83 저장 실패');
  const initial = await diagnosisApi.run(site.id);
  await assert.rejects(() => api.put(`/sites/${site.id}`, siteBody(site, { name: '' })));
  assert.deepEqual(await diagnosisApi.latest(site.id), initial);
});

test('저장 성공·진단 실패 시 저장값과 이전 이슈를 유지하고 과거 결과로 남긴다', async () => {
  const site = await createSite('83 진단 실패');
  const initial = await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { industryCode: '35119', energySource: null, scaleText: '200 ㎡' }));
  await assert.rejects(() => diagnosisApi.run(site.id), /발전원을/);
  const latest = await diagnosisApi.latest(site.id);
  assert.equal(latest.id, initial.id);
  assert.equal(latest.stale, true);
  assert.deepEqual(latest.issues, initial.issues);
  assert.equal((await api.get(`/sites/${site.id}`)).scaleText, '200 ㎡');
});
