// 사업장 자료 조각 업로드: 로그인 갱신으로 파일 요청이 재전송되지 않았을 때(AUTH_RETRY_REQUIRED)
// 받은 조각을 버리지 않고, 같은 계정의 상태 조회를 거쳐 다음 조각부터 이어 올리는지 확인한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const root = fileURLToPath(new URL('..', import.meta.url));
const previousLocation = Object.getOwnPropertyDescriptor(globalThis, 'location');
let server, uploadFile;

before(async () => {
  Object.defineProperty(globalThis, 'location', { configurable: true, value: new URL('http://localhost/') });
  server = await createServer({ root, configFile: false, logLevel: 'silent', appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false }, optimizeDeps: { noDiscovery: true, include: [] } });
  ({ uploadFile } = await server.ssrLoadModule('/src/renewal/lib/materials.ts'));
});
after(async () => {
  await server?.close();
  if (previousLocation) Object.defineProperty(globalThis, 'location', previousLocation); else delete globalThis.location;
});

const fail = (status, code) => Object.assign(new Error(code ?? String(status)), { status, code });
const authRetry = () => fail(409, 'AUTH_RETRY_REQUIRED');
const file = new File([new Uint8Array(30)], 'survey.pdf');

function fakeServer({ chunkFailures = {}, statusError } = {}) {
  const log = { chunks: [], status: 0, completed: 0, cancelled: 0, received: new Set() };
  const deps = {
    start: async () => ({ token: 't1', chunkBytes: 10, totalChunks: 3 }),
    status: async () => {
      log.status += 1;
      if (statusError) throw statusError;
      let next = 0; while (log.received.has(next)) next += 1;
      return { nextChunk: next, totalChunks: 3, chunkBytes: 10 };
    },
    chunk: async (_token, index) => {
      log.chunks.push(index);
      const queued = chunkFailures[index];
      if (queued?.length) throw queued.shift();
      log.received.add(index);
    },
    complete: async () => { log.completed += 1; },
    cancel: async () => { log.cancelled += 1; },
  };
  return { deps, log };
}

test('로그인 갱신으로 조각이 멈추면 받은 조각 다음부터 이어 올리고 취소하지 않는다', async () => {
  const { deps, log } = fakeServer({ chunkFailures: { 1: [authRetry()] } });
  const state = {};
  assert.equal(await uploadFile(file, state, undefined, deps), 't1');
  assert.deepEqual(log.chunks, [0, 1, 1, 2], '0번은 다시 보내지 않는다');
  assert.equal(log.status, 1);
  assert.equal(log.completed, 1);
  assert.equal(log.cancelled, 0);
  assert.equal(state.done, true);
});

test('이어 올리기 상태 조회가 다른 계정 등으로 거절되면 취소를 보내지 않고 이 화면의 표만 버린다', async () => {
  const { deps, log } = fakeServer({ chunkFailures: { 1: [authRetry()] }, statusError: fail(409, 'SESSION_CHANGED') });
  const state = {};
  await assert.rejects(uploadFile(file, state, undefined, deps), { code: 'SESSION_CHANGED' });
  assert.equal(log.cancelled, 0);
  assert.equal(state.token, undefined);
});

test('로그인 갱신이 계속되면 표를 남겨 다음 시도에서 이어 올린다', async () => {
  const { deps, log } = fakeServer({ chunkFailures: { 1: [authRetry(), authRetry(), authRetry()] } });
  const state = {};
  await assert.rejects(uploadFile(file, state, undefined, deps), { code: 'AUTH_RETRY_REQUIRED' });
  assert.equal(log.cancelled, 0);
  assert.equal(state.token, 't1');
  assert.equal(await uploadFile(file, state, undefined, deps), 't1');
  assert.deepEqual(log.chunks.slice(-2), [1, 2]);
});

test('잘못된 파일(4xx)은 지금처럼 받은 조각을 치운다', async () => {
  const { deps, log } = fakeServer({ chunkFailures: { 1: [fail(400, 'BAD_FILE')] } });
  const state = {};
  await assert.rejects(uploadFile(file, state, undefined, deps), { status: 400 });
  assert.equal(log.cancelled, 1);
  assert.equal(state.token, undefined);
});
