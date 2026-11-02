// 실제 네트워크 대신 fetch 응답을 주입해 관리자 공시 기준(#17)의 HTTP 경로 · 본문 · 목록 대체 조회 조건을 확인한다(mock 아님).
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, adminFrameworkApi, ApiError;
const originalFetch = globalThis.fetch;
const requests = [];
/** 주소(메서드 포함)별 응답. 없으면 테스트가 실패하도록 500 */
let replies = {};
const PUBLIC = [{ code: 'SYN_A', name: '합성 A', version: '2000' }, { code: 'SYN_B', name: '합성 B', version: null }];

const fakeFetch = async (url, init = {}) => {
  const key = `${init.method ?? 'GET'} ${url}`;
  requests.push({ key, ...init });
  const r = replies[key] ?? { status: 500, body: { message: `준비하지 않은 요청 ${key}` } };
  return new Response(r.body === undefined ? null : JSON.stringify(r.body), { status: r.status });
};

before(async () => {
  globalThis.fetch = fakeFetch;
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"false"' },
  });
  ({ adminFrameworkApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});
after(async () => { await server?.close(); globalThis.fetch = originalFetch; });
beforeEach(() => {
  requests.length = 0;
  replies = { 'GET /api/v1/frameworks': { status: 200, body: PUBLIC } };
});

const keys = () => requests.map(r => r.key);
// Spring 기본 오류 본문처럼 업무 오류 코드(code)가 없다
const springError = status => ({ status, body: { timestamp: '2000-01-01T00:00:00Z', status, error: 'Synthetic', path: '/api/v1/admin/frameworks' } });

test('관리자 목록이 있으면 그것만 받는다(sort 포함)', async () => {
  replies['GET /api/v1/admin/frameworks'] = { status: 200, body: [{ ...PUBLIC[0], sort: 1 }] };
  assert.deepEqual(await adminFrameworkApi.list(), [{ ...PUBLIC[0], sort: 1 }]);
  assert.deepEqual(keys(), ['GET /api/v1/admin/frameworks']);
});

for (const status of [405, 404]) {
  test(`관리자 목록 GET 이 업무 코드 없는 ${status} 이면 공용 목록을 한 번 받아 sort 없이 돌려준다`, async () => {
    replies['GET /api/v1/admin/frameworks'] = springError(status);
    const list = await adminFrameworkApi.list();
    assert.deepEqual(list, PUBLIC.map(f => ({ code: f.code, name: f.name, version: f.version })));
    assert.ok(list.every(f => !('sort' in f)));
    assert.deepEqual(keys(), ['GET /api/v1/admin/frameworks', 'GET /api/v1/frameworks']);
  });
}

const passThrough = [
  ['403', { status: 403, body: { message: '권한이 없습니다.', code: 'FORBIDDEN' } }],
  ['403(코드 없음)', springError(403)],
  ['500', { status: 500, body: { message: '합성 서버 오류' } }],
  ['503', { status: 503, body: { message: '합성 저장소 오류', code: 'SERVICE_UNAVAILABLE' } }],
  ['업무 코드가 있는 404', { status: 404, body: { message: '공시 기준을 찾을 수 없습니다.', code: 'FRAMEWORK_NOT_FOUND' } }],
  ['업무 코드가 있는 405', { status: 405, body: { message: '합성', code: 'SYNTHETIC' } }],
];
for (const [name, reply] of passThrough) {
  test(`관리자 목록 GET 이 ${name} 이면 공용 목록을 부르지 않고 원래 오류를 던진다`, async () => {
    replies['GET /api/v1/admin/frameworks'] = reply;
    const e = await adminFrameworkApi.list().then(() => assert.fail('거절되어야 합니다'), x => x);
    assert.ok(e instanceof ApiError);
    assert.equal(e.status, reply.status);
    assert.equal(e.code, reply.body.code);
    assert.deepEqual(keys(), ['GET /api/v1/admin/frameworks']);
  });
}

test('연결 실패(0)도 공용 목록으로 덮지 않는다', async () => {
  globalThis.fetch = async (url, init = {}) => { requests.push({ key: `${init.method ?? 'GET'} ${url}` }); throw new Error('synthetic offline'); };
  try {
    await assert.rejects(adminFrameworkApi.list(), e => e instanceof ApiError && e.status === 0);
    assert.deepEqual(keys(), ['GET /api/v1/admin/frameworks']);
  } finally {
    globalThis.fetch = fakeFetch;
  }
});

test('등록은 POST JSON 본문 그대로, 수정은 코드를 경로에 인코딩하고 본문에 code 를 넣지 않는다', async () => {
  const body = { code: 'SYN C', name: '합성 C', version: null, sort: 3 };
  replies['POST /api/v1/admin/frameworks'] = { status: 201, body };
  assert.deepEqual(await adminFrameworkApi.register(body), body);
  assert.deepEqual(JSON.parse(requests.at(-1).body), body);
  assert.equal(requests.at(-1).credentials, 'include');

  replies['PUT /api/v1/admin/frameworks/SYN%20C%2FD'] = { status: 200, body: { ...body, code: 'SYN C/D' } };
  await adminFrameworkApi.update('SYN C/D', { name: '합성 C', version: '1', sort: 0 });
  assert.equal(requests.at(-1).key, 'PUT /api/v1/admin/frameworks/SYN%20C%2FD');
  assert.deepEqual(JSON.parse(requests.at(-1).body), { name: '합성 C', version: '1', sort: 0 });
});
