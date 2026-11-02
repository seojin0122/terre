// 실제 API 검사가 아니다. 관리자 공시 기준(#17)의 판단 규칙(frameworkAdmin.ts)과
// #16 계약 모양의 개발용 mock(등록 · 수정 · 목록)을 검사한다. 코드 · 이름은 모두 합성 값이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server;
let api;
let adminFrameworkApi;
let referenceApi;
let reportApi;
let ApiError;
let rules;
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
  ({ api, adminFrameworkApi, referenceApi, reportApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  rules = await server.ssrLoadModule('/src/lib/frameworkAdmin.ts');
});

const login = email => api.post('/auth/login', { email, password: 'synthetic-test' });

beforeEach(async () => {
  storage.clear();
  await login('admin@terre.dev');
});

after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const rejected = async (promise, status, code) => {
  const e = await promise.then(() => assert.fail('거절되어야 합니다'), x => x);
  assert.ok(e instanceof ApiError);
  assert.equal(e.status, status);
  if (code !== undefined) assert.equal(e.code, code);
  return e;
};
const form = extra => ({ code: 'SYN1', name: '합성 기준', version: '', sort: '9', ...extra });
const codes = list => list.map(f => f.code);

// ── 화면 규칙 ─────────────────────────────────────────────

test('코드 비교 키는 공백 · 밑줄 · 가운뎃점을 지우고 대문자로 바꾼다. 전각 공백 · NBSP 는 서버처럼 남긴다', () => {
  assert.equal(rules.normalizeCode('esrs e4'), 'ESRSE4');
  assert.equal(rules.normalizeCode('ESRS·E4'), 'ESRSE4');
  assert.equal(rules.normalizeCode('Es_rs\tE4'), 'ESRSE4');
  assert.equal(rules.normalizeCode('___ · '), '');
  assert.equal(rules.normalizeCode('A　B'), 'A　B');
  assert.equal(rules.normalizeCode('A B'), 'A B');
});

test('등록 폼 검사: 필수 · 길이 · 빈 키 · 같은 코드 · 키만 같은 코드 · 정렬 정수', () => {
  const list = [{ code: 'ESRS_E4', name: '합성', version: null, sort: 1 }];
  const p = (extra, l = list) => rules.formProblems(form(extra), 'register', l);
  assert.deepEqual(p({}), {});
  assert.equal(p({ code: '  ' }).code, 'required');
  assert.equal(p({ code: 'X'.repeat(21) }).code, 'tooLong');
  assert.deepEqual(p({ code: `  ${'X'.repeat(20)}  ` }), {}, '앞뒤 공백은 잘라서 길이를 센다');
  assert.equal(p({ code: '_ ·_' }).code, 'codeInvalid');
  assert.equal(p({ code: ' ESRS_E4 ' }).code, 'codeExists');
  assert.equal(p({ code: 'esrs e4' }).code, 'codeConflict');
  assert.equal(rules.formProblems(form({ code: 'esrs e4' }), 'register', undefined).code, undefined,
    '목록을 못 받았으면 중복 검사는 서버에 맡긴다');
  assert.equal(p({ name: ' ' }).name, 'required');
  assert.equal(p({ name: 'n'.repeat(101) }).name, 'tooLong');
  assert.equal(p({ version: 'v'.repeat(41) }).version, 'tooLong');
  assert.equal(p({ version: '' }).version, undefined, '판은 선택이다');
  for (const sort of ['-1', '1.5', '1e3', 'abc', '2147483648']) assert.equal(p({ sort }).sort, 'sortInvalid', sort);
  assert.equal(p({ sort: ' ' }).sort, 'required');
  assert.deepEqual(p({ sort: ' 0 ' }), {});
  assert.deepEqual(p({ sort: '2147483647' }), {});
});

test('수정 폼은 코드를 보지 않는다(바꿀 수 없음). 요청 본문은 앞뒤 공백을 자르고 빈 판은 null 이다', () => {
  assert.deepEqual(rules.formProblems(form({ code: '' }), 'update', []), {});
  assert.deepEqual(rules.registerBody(form({ code: ' SYN1 ', name: ' 합성 기준 ', version: '  ', sort: ' 7 ' })),
    { code: 'SYN1', name: '합성 기준', version: null, sort: 7 });
  assert.deepEqual(rules.updateBody(form({ version: ' 2025 ' })), { name: '합성 기준', version: '2025', sort: 9 });
  assert.deepEqual(rules.formOf({ code: 'A', name: 'B', version: null }), { code: 'A', name: 'B', version: '', sort: '' });
  assert.deepEqual(rules.formOf({ code: 'A', name: 'B', version: 'v', sort: 0 }), { code: 'A', name: 'B', version: 'v', sort: '0' });
});

test('정렬 안내값은 가장 큰 sort + 1, sort 를 모르면 없다', () => {
  assert.equal(rules.nextSort(undefined), null);
  assert.equal(rules.nextSort([]), 1);
  assert.equal(rules.nextSort([{ sort: 3 }, { sort: 10 }]), 11);
  assert.equal(rules.nextSort([{ sort: 3 }, {}]), null);
});

// ── mock 계약 ─────────────────────────────────────────────

test('관리자 목록은 sort 순 AdminFramework[], 공용 목록은 sort 없이 code · name · version 이다', async () => {
  const admin = await adminFrameworkApi.list();
  assert.deepEqual(codes(admin), ['TNFD', 'GRI101', 'ESRS_E4', 'CDSB']);
  assert.ok(admin.every(f => typeof f.sort === 'number' && 'version' in f));
  const pub = await referenceApi.frameworks();
  assert.deepEqual(Object.keys(pub[0]).sort(), ['code', 'name', 'version']);
});

test('등록 201 → 목록을 다시 받으면 sort 자리에 보이고, 공용 목록 · 공시 기준 바꾸기에도 나온다', async () => {
  const saved = await adminFrameworkApi.register(rules.registerBody(form({ code: ' SYN1 ', name: ' 합성 기준 ', sort: '2' })));
  assert.deepEqual(saved, { code: 'SYN1', name: '합성 기준', version: null, sort: 2 });
  assert.deepEqual(codes(await adminFrameworkApi.list()), ['TNFD', 'GRI101', 'SYN1', 'ESRS_E4', 'CDSB']);
  assert.ok(codes(await referenceApi.frameworks()).includes('SYN1'));

  // 기업 담당자는 바꾸기 창에서 새 기준을 고를 수 있다. 이미 고른 기업의 탭에는 저절로 생기지 않는다
  await login('corp@terre.dev');
  assert.ok(!codes(await reportApi.frameworks()).includes('SYN1'));
  const changed = await reportApi.changeFrameworks({ frameworkCodes: ['TNFD', 'SYN1'] });
  assert.deepEqual(codes(changed), ['TNFD', 'SYN1']);
  const summary = await reportApi.summary('SYN1');
  assert.equal(summary.totalItems, 0, '예시 값이 없는 새 기준은 근거항목 0개(404 가 아니다)');
});

test('코드 규칙 거절(400 · 409)은 목록을 바꾸지 않고, 서버 문구와 코드를 준다', async () => {
  const before = await adminFrameworkApi.list();
  const body = code => ({ code, name: '합성', version: null, sort: 5 });
  const invalid = await rejected(adminFrameworkApi.register(body('_ ·')), 400, 'FRAMEWORK_CODE_INVALID');
  assert.match(invalid.message, /다른 글자가 하나 이상/);
  await rejected(adminFrameworkApi.register(body('TNFD')), 409, 'FRAMEWORK_ALREADY_EXISTS');
  await rejected(adminFrameworkApi.register(body('esrs·e4')), 409, 'FRAMEWORK_CODE_CONFLICT');
  assert.deepEqual(await adminFrameworkApi.list(), before);
});

test('입력 검증은 400 INVALID_REQUEST 와 서버 검증 문구, 정수가 아닌 sort 는 고정 문구다', async () => {
  const before = await adminFrameworkApi.list();
  const cases = [
    [{ code: ' ', name: 'n', sort: 1 }, '공시 기준 코드를 입력해 주세요.'],
    [{ code: 'X'.repeat(21), name: 'n', sort: 1 }, '공시 기준 코드는 20자 이하여야 합니다.'],
    [{ code: 'SYN2', name: '', sort: 1 }, '공시 기준 이름을 입력해 주세요.'],
    [{ code: 'SYN2', name: 'n'.repeat(101), sort: 1 }, '공시 기준 이름은 100자 이하여야 합니다.'],
    [{ code: 'SYN2', name: 'n', version: 'v'.repeat(41), sort: 1 }, '판(version)은 40자 이하여야 합니다.'],
    [{ code: 'SYN2', name: 'n', sort: null }, '정렬 순서를 입력해 주세요.'],
    [{ code: 'SYN2', name: 'n', sort: -1 }, '정렬 순서는 0 이상이어야 합니다.'],
    [{ code: 'SYN2', name: 'n', sort: 1.5 }, '요청 값이 올바르지 않습니다.'],
  ];
  for (const [body, message] of cases) {
    const e = await rejected(adminFrameworkApi.register(body), 400, 'INVALID_REQUEST');
    assert.equal(e.message, message);
  }
  assert.deepEqual(await adminFrameworkApi.list(), before);
});

test('수정 200 은 이름 · 판 · 정렬만 바꾸고, 없는 코드는 404 다. 경로의 코드는 인코딩한다', async () => {
  await adminFrameworkApi.register({ code: 'SYN 3', name: '합성', version: null, sort: 9 });
  const saved = await adminFrameworkApi.update('SYN 3', { name: '합성 수정', version: '2025', sort: 0 });
  assert.deepEqual(saved, { code: 'SYN 3', name: '합성 수정', version: '2025', sort: 0 });
  assert.equal((await adminFrameworkApi.list())[0].code, 'SYN 3');
  await rejected(adminFrameworkApi.update('NOPE', { name: 'n', version: null, sort: 1 }), 404, 'FRAMEWORK_NOT_FOUND');
  await rejected(adminFrameworkApi.update('TNFD', { name: ' ', version: null, sort: 1 }), 400, 'INVALID_REQUEST');
});

test('관리자가 아니면 본문이 맞든 틀리든 403 이고 저장하지 않는다(서버처럼 권한 확인이 입력 검증보다 먼저)', async () => {
  const before = storage.get('terre.mock.frameworks') ?? null;
  await login('corp@terre.dev');
  await rejected(api.get('/admin/frameworks'), 403, 'FORBIDDEN');
  await rejected(adminFrameworkApi.register({ code: 'SYN4', name: 'n', version: null, sort: 1 }), 403, 'FORBIDDEN');
  await rejected(adminFrameworkApi.register({ code: 'SYN4', name: '', sort: 1 }), 403, 'FORBIDDEN');
  await rejected(adminFrameworkApi.update('TNFD', { name: 'n', version: null, sort: 1 }), 403, 'FORBIDDEN');
  await rejected(adminFrameworkApi.update('TNFD', { name: ' ', sort: -1 }), 403, 'FORBIDDEN');
  assert.equal(storage.get('terre.mock.frameworks') ?? null, before);
  await login('admin@terre.dev');
  assert.ok(!codes(await adminFrameworkApi.list()).includes('SYN4'));
  assert.equal((await adminFrameworkApi.list())[0].name, 'TNFD 자연 관련 재무 공시');
});

test('관리자가 아니면 관리자 목록이 없는 서버에서도 403 이고, 공용 목록으로 대신 받지 않는다', async () => {
  storage.set('terre.mock.noAdminFrameworkList', '1');
  await login('corp@terre.dev');
  await rejected(api.get('/admin/frameworks'), 403, 'FORBIDDEN');
  await rejected(adminFrameworkApi.list(), 403, 'FORBIDDEN');
});

test('로그인하지 않으면 관리자 주소는 401 이다', async () => {
  await api.post('/auth/logout');
  await rejected(api.get('/admin/frameworks'), 401);
  await rejected(api.post('/admin/frameworks', { code: 'SYN5', name: 'n', version: null, sort: 1 }), 401);
});

for (const [flag, status] of [['1', 405], ['404', 404]]) {
  test(`관리자 목록 GET 이 오류 코드 없는 ${status} 이면 공용 목록을 sort 없이 대신 받는다`, async () => {
    storage.set('terre.mock.noAdminFrameworkList', flag);
    await rejected(api.get('/admin/frameworks'), status);
    const list = await adminFrameworkApi.list();
    assert.deepEqual(codes(list), ['TNFD', 'GRI101', 'ESRS_E4', 'CDSB']);
    assert.ok(list.every(f => f.sort === undefined));
    assert.equal(rules.nextSort(list), null);
  });
}

test('관리자 목록이 없는 서버에서도 등록 · 수정은 되고, 다시 받은 대체 목록에 반영된다(기존 코드 · 보고서 id 유지)', async () => {
  storage.set('terre.mock.noAdminFrameworkList', '1');
  await login('corp@terre.dev');
  const itemIds = (await reportApi.items('TNFD')).map(it => it.id);
  await login('admin@terre.dev');
  await adminFrameworkApi.register({ code: 'SYN6', name: '합성', version: null, sort: 0 });
  await adminFrameworkApi.update('TNFD', { name: 'TNFD 합성 수정', version: '2023', sort: 9 });
  const list = await adminFrameworkApi.list();
  assert.deepEqual(codes(list), ['SYN6', 'GRI101', 'ESRS_E4', 'CDSB', 'TNFD']);
  assert.equal(list.at(-1).name, 'TNFD 합성 수정');
  await login('corp@terre.dev');
  assert.deepEqual((await reportApi.items('TNFD')).map(it => it.id), itemIds, '정렬이 바뀌어도 근거항목 id 는 그대로다');
});

test('관리자 목록의 다른 오류(5xx)는 공용 목록으로 덮지 않고 그대로 던진다', async () => {
  storage.set('terre.mock.failOnce', 'GET /admin/frameworks');
  await rejected(adminFrameworkApi.list(), 503);
});

test('화면의 미리 검사와 mock 서버의 판단이 같은 코드에서 같은 결론이다', async () => {
  const list = await adminFrameworkApi.list();
  const expected = { codeExists: 'FRAMEWORK_ALREADY_EXISTS', codeConflict: 'FRAMEWORK_CODE_CONFLICT', codeInvalid: 'FRAMEWORK_CODE_INVALID' };
  const samples = ['TNFD', ' tnfd', 'T_N·F D', '　TNFD　', 'TN　FD', 'ESRS E4', 'esrs_e4', '··', 'GRI 101', 'gri102'];
  for (const [i, code] of samples.entries()) {
    const problem = rules.formProblems(form({ code, sort: String(100 + i) }), 'register', list).code;
    const outcome = await adminFrameworkApi.register(rules.registerBody(form({ code, sort: String(100 + i) })))
      .then(() => 'created', e => e.code);
    assert.equal(outcome, problem ? expected[problem] : 'created', JSON.stringify(code));
    // 만들어졌으면 다음 표본이 같은 목록으로 비교되도록 지운다
    if (outcome === 'created') storage.set('terre.mock.frameworks', JSON.stringify(list));
  }
});
