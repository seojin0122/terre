// 실제 API 검사가 아니다. ISIC5 연계 관리(#128)의 미리보기 · 적용 · 같은 파일 재적용 · 활성화 흐름과
// 판단 규칙(applyOutcome)을 #107 계약 모양의 개발용 mock 으로 검사한다. 파일은 모두 합성 바이트다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server;
let api;
let isic5MappingApi;
let ApiError;
let applyOutcome;
let fileProblem;
let failureIsKnown;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
const VERSIONS_KEY = 'terre.mock.isic5Versions';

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
  ({ api, isic5MappingApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ applyOutcome, fileProblem, failureIsKnown } = await server.ssrLoadModule('/src/lib/isic5Mapping.ts'));
});

beforeEach(async () => {
  storage.clear();
  await api.post('/auth/login', { email: 'admin@terre.dev', password: 'synthetic-test' });
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const xlsx = (text, name = 'synthetic-mapping.xlsx') => new File([text], name);
const rejected = async (promise, status) => {
  const e = await promise.then(() => assert.fail('거절되어야 합니다'), x => x);
  assert.ok(e instanceof ApiError);
  assert.equal(e.status, status);
  return e;
};

test('미리보기(apply=false)는 수 · 지문 · 전체 후보를 주고 버전을 만들지 않는다', async () => {
  const res = await isic5MappingApi.upload(xlsx('synthetic-a'), { apply: false });
  assert.equal(res.valid, true);
  assert.equal(res.applied, false);
  assert.equal(res.versionId, null);
  assert.match(res.fileSha256, /^[a-f0-9]{64}$/);
  assert.equal(res.industryCount, res.mappings.length);
  assert.equal(res.autoMappedCount, res.mappings.filter(m => m.status === 'AUTO_MAPPED').length);
  assert.equal(res.requiresActivityDetailCount, res.mappings.filter(m => m.status === 'REQUIRES_ACTIVITY_DETAIL').length);
  assert.equal(res.candidateCount, res.mappings.reduce((n, m) => n + m.candidates.length, 0));
  for (const m of res.mappings) {
    if (m.candidates.length === 1) assert.equal(m.mappedCode, m.candidates[0].code);
    else assert.equal(m.mappedCode, null);
    assert.equal(m.requiresActivityDetail, m.candidates.length > 1);
  }
  assert.ok(res.mappings.some(m => m.candidates.length > 1), '복수 후보가 하나 이상 있어야 검사가 된다');
  assert.deepEqual(await isic5MappingApi.versions(), []);
});

test('검증 실패는 200 valid=false 와 오류 목록이고, 적용을 요청해도 적용되지 않는다', async () => {
  const res = await isic5MappingApi.upload(xlsx('synthetic-bad', 'invalid.xlsx'), { apply: true });
  assert.equal(res.valid, false);
  assert.equal(res.applied, false);
  assert.ok(res.errors.length > 0);
  assert.deepEqual(applyOutcome(res, []), { kind: 'rejected' });
  assert.deepEqual(await isic5MappingApi.versions(), []);
});

test('엑셀이 아니면 400 INDUSTRY_MAPPING_INVALID', async () => {
  const e = await rejected(isic5MappingApi.upload(new File(['x'], 'mapping.csv'), { apply: false }), 400);
  assert.equal(e.code, 'INDUSTRY_MAPPING_INVALID');
});

test('적용하면 새 버전이 활성화되고, 같은 파일을 다시 적용하면 기존 버전을 다시 쓴다', async () => {
  const fileA = xlsx('synthetic-a');
  const before0 = await isic5MappingApi.versions();
  const first = await isic5MappingApi.upload(fileA, { label: '합성 버전 A', apply: true });
  assert.deepEqual(applyOutcome(first, before0), { kind: 'new', versionId: first.versionId });
  let list = await isic5MappingApi.versions();
  assert.equal(list.length, 1);
  assert.equal(list[0].active, true);
  assert.equal(list[0].label, '합성 버전 A');
  assert.equal(list[0].fileSha256, first.fileSha256);

  // 활성인 같은 파일: 새 버전 없음
  const again = await isic5MappingApi.upload(fileA, { label: '다른 이름', apply: true });
  assert.equal(again.versionId, first.versionId);
  assert.equal(again.label, '합성 버전 A');
  assert.deepEqual(applyOutcome(again, list), { kind: 'sameActive', versionId: first.versionId });
  assert.equal((await isic5MappingApi.versions()).length, 1);

  // 다른 파일 B 를 적용한 뒤 A 를 다시 적용: 기존 A 버전을 되살린다
  const b = await isic5MappingApi.upload(xlsx('synthetic-b'), { apply: true });
  assert.notEqual(b.versionId, first.versionId);
  list = await isic5MappingApi.versions();
  assert.deepEqual(list.map(v => [v.id, v.active]), [[b.versionId, true], [first.versionId, false]]);
  const restored = await isic5MappingApi.upload(fileA, { apply: true });
  assert.deepEqual(applyOutcome(restored, list), { kind: 'sameRestored', versionId: first.versionId });
  assert.equal((await isic5MappingApi.versions()).find(v => v.active).id, first.versionId);
});

test('이전 버전 활성화와 복원 불가 · 없는 버전', async () => {
  const a = await isic5MappingApi.upload(xlsx('synthetic-a'), { apply: true });
  await isic5MappingApi.upload(xlsx('synthetic-b'), { apply: true });
  const activated = await isic5MappingApi.activate(a.versionId);
  assert.equal(activated.id, a.versionId);
  assert.equal(activated.active, true);
  assert.equal((await isic5MappingApi.versions()).filter(v => v.active).length, 1);

  const list = JSON.parse(storage.get(VERSIONS_KEY));
  storage.set(VERSIONS_KEY, JSON.stringify([...list, { ...list[0], id: 99, active: false, canActivate: false, fileSha256: 'f'.repeat(64) }]));
  assert.equal((await rejected(isic5MappingApi.activate(99), 409)).code, 'INDUSTRY_MAPPING_CONFLICT');
  assert.equal((await rejected(isic5MappingApi.activate(404), 404)).code, 'INDUSTRY_MAPPING_NOT_FOUND');
  assert.equal((await isic5MappingApi.versions()).find(v => v.active).id, a.versionId);
});

test('적용 요청이 실패하면 이전 활성 버전이 그대로다', async () => {
  const a = await isic5MappingApi.upload(xlsx('synthetic-a'), { apply: true });
  storage.set('terre.mock.failOnce', 'POST /admin/isic5-mappings');
  await rejected(isic5MappingApi.upload(xlsx('synthetic-b'), { apply: true }), 503);
  const list = await isic5MappingApi.versions();
  assert.deepEqual(list.map(v => [v.id, v.active]), [[a.versionId, true]]);
});

test('적용이 서버에 반영된 뒤 응답을 잃으면 결과 미확인이고, 다시 받은 이력에 새 활성 버전이 보인다', async () => {
  const a = await isic5MappingApi.upload(xlsx('synthetic-a'), { apply: true });
  storage.set('terre.mock.loseResponse', 'POST /admin/isic5-mappings');
  const e = await rejected(isic5MappingApi.upload(xlsx('synthetic-b'), { apply: true }), 0);
  assert.equal(failureIsKnown(e), false);
  const list = await isic5MappingApi.versions();
  assert.equal(list.length, 2);
  assert.notEqual(list.find(v => v.active).id, a.versionId);
});

test('활성화가 서버에 반영된 뒤 응답을 잃으면 결과 미확인이고, 다시 받은 이력에 바뀐 활성 버전이 보인다', async () => {
  const a = await isic5MappingApi.upload(xlsx('synthetic-a'), { apply: true });
  await isic5MappingApi.upload(xlsx('synthetic-b'), { apply: true });
  storage.set('terre.mock.loseResponse', 'POST /admin/isic5-mappings');
  const e = await rejected(isic5MappingApi.activate(a.versionId), 0);
  assert.equal(failureIsKnown(e), false);
  assert.equal((await isic5MappingApi.versions()).find(v => v.active).id, a.versionId);
});

test('failureIsKnown: 4xx 거절만 미반영으로 보고, 연결 끊김 · 5xx · 응답 모양 오류는 결과를 모른다', () => {
  assert.equal(failureIsKnown(new ApiError(400, 'x', 'INDUSTRY_MAPPING_INVALID')), true);
  assert.equal(failureIsKnown(new ApiError(409, 'x', 'INDUSTRY_MAPPING_CONFLICT')), true);
  assert.equal(failureIsKnown(new ApiError(0, 'x')), false);
  assert.equal(failureIsKnown(new ApiError(503, 'x')), false);
  assert.equal(failureIsKnown(new TypeError('응답 모양이 틀림')), false);
});

test('관리자가 아니면 세 주소 모두 403', async () => {
  for (const email of ['corp@terre.dev', 'consultant@terre.dev']) {
    await api.post('/auth/login', { email, password: 'synthetic-test' });
    await rejected(isic5MappingApi.versions(), 403);
    await rejected(isic5MappingApi.upload(xlsx('synthetic-a'), { apply: false }), 403);
    await rejected(isic5MappingApi.activate(1), 403);
  }
});

test('applyOutcome: 이력을 못 받았으면 새 버전인지 단정하지 않는다 · fileProblem', () => {
  const res = { valid: true, applied: true, versionId: 7 };
  assert.deepEqual(applyOutcome(res, undefined), { kind: 'applied', versionId: 7 });
  assert.deepEqual(applyOutcome({ valid: true, applied: false, versionId: null }, []), { kind: 'notApplied' });
  assert.equal(fileProblem(null), 'required');
  assert.equal(fileProblem({ name: 'a.XLSX', size: 1 }), null);
  assert.equal(fileProblem({ name: 'a.xls', size: 1 }), 'notXlsx');
  assert.equal(fileProblem({ name: 'a.xlsx', size: 10 * 1024 * 1024 + 1 }), 'tooBig');
});
