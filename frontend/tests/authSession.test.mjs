import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createServer } from 'vite';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('..', import.meta.url));
const json = (value, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } });
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const deferred = () => { let resolve; const promise = new Promise(done => { resolve = done; }); return { promise, resolve }; };

// IDB 요청/transaction의 직렬화·abort를 모의한다. 실제 브라우저 IDB 검증과는 별개다.
function indexedDbModel() {
  const databases = new Map(), modes = [], keys = [];
  const model = { modes, keys, failRevisionRead: false, failRevisionWrite: false };
  const database = name => {
    if (databases.has(name)) return databases.get(name);
    let active;
    const queue = [], values = new Map();
    const activate = () => { if (!active && queue.length) { active = queue.shift(); active.run(); } };
    const db = {
      objectStoreNames: { contains: () => true }, close() {},
      clear() { values.clear(); },
      abortActive() { active?.abort(); },
      transaction(store, mode) {
        modes.push(mode);
        let pending = 0, ended = false;
        const requests = [], writes = new Map();
        const finish = aborted => {
          if (ended) return;
          ended = true;
          const index = queue.indexOf(tx); if (index >= 0) queue.splice(index, 1);
          if (active === tx) active = undefined;
          if (!aborted) for (const [key, value] of writes) values.set(key, value);
          if (aborted) tx.onabort?.(); else tx.oncomplete?.();
          activate();
        };
        const schedule = request => setImmediate(() => {
          if (ended) return;
          if (store === 'revision' && (request.kind === 'get' ? model.failRevisionRead : model.failRevisionWrite)) {
            request.onerror?.(); finish(true); return;
          }
          if (request.kind === 'put') writes.set(request.key, structuredClone(request.value));
          request.result = request.kind === 'put' ? request.key : structuredClone(writes.has(request.key) ? writes.get(request.key) : values.get(request.key));
          request.onsuccess?.(); pending--;
          if (!pending) setImmediate(() => { if (!pending) finish(false); });
        });
        const enqueue = request => {
          if (ended) throw new Error('TransactionInactiveError');
          keys.push(`${store}:${request.key}`); pending++;
          if (active === tx) schedule(request); else requests.push(request);
          return request;
        };
        const tx = {
          abort: () => finish(true),
          run() { requests.splice(0).forEach(schedule); },
          objectStore() { return {
            get: key => enqueue({ kind: 'get', key }),
            put: (value, key) => enqueue({ kind: 'put', key, value }),
          }; },
        };
        queue.push(tx); setImmediate(activate); return tx;
      },
    };
    databases.set(name, db); return db;
  };
  model.abortActive = () => databases.get('terre-auth-session')?.abortActive();
  model.clearRevision = () => databases.get('terre-auth-revision')?.clear();
  model.open = name => { const request = {}; setImmediate(() => { request.result = database(name); request.onsuccess?.(); }); return request; };
  return model;
}

function rotatingServer() {
  const state = { access: false, account: 'A', refresh: 'r0', revoked: false, posts: [], calls: [], next: 1, failRefresh: false, failLogin: false, failLogout: false, writes: [] };
  const used = new Set();
  state.fetcher = async (url, init = {}) => {
    state.calls.push({ url, init });
    if (url.endsWith('/auth/refresh')) {
      const submitted = state.refresh; state.posts.push(submitted);
      await delay(10);
      if (state.failRefresh) return json({ code: 'AUTH_UNAVAILABLE' }, 503);
      if (used.has(submitted)) { state.revoked = true; state.access = false; return json({ code: 'INVALID_REFRESH_TOKEN' }, 401); }
      used.add(submitted); state.access = true; state.refresh = `r${state.next++}`;
      return new Response(null, { status: 204 });
    }
    if (url.endsWith('/auth/logout')) { if (state.failLogout) return json({},503); state.access = false; return new Response(null, { status: 204 }); }
    if (url.endsWith('/auth/login')) { if (state.failLogin) return json({},401); state.account = JSON.parse(init.body || '{}').email === 'B' ? 'B' : 'A'; state.access = true; state.refresh = `r${state.next++}`; return json({ id: state.account === 'A' ? 1 : 2, org: { id: state.account === 'A' ? 100 : 200 }, role: 'CORP' }); }
    if (!state.access || state.revoked) return json({ code: 'ACCESS_EXPIRED' }, 401);
    if (url.endsWith('/me')) return json({ id: state.account === 'A' ? 1 : 2, orgId: state.account === 'A' ? 100 : 200, role: 'CORP' });
    if (init.method === 'POST' && url.endsWith('/proof')) state.writes.push({ account: state.account, body: init.body });
    if (url.includes('/pages/')) return new Response('page image');
    return json({ ready: true });
  };
  return state;
}

async function environment(run, options = {}) {
  const idb = Object.hasOwn(options, 'idb') ? options.idb : indexedDbModel();
  const previous = new Map(['window', 'navigator', 'fetch'].map(key => [key, Object.getOwnPropertyDescriptor(globalThis, key)]));
  const storage = new Map(), storageFaults = { read: false, write: false };
  const storageError = () => new DOMException('blocked', 'QuotaExceededError');
  Object.defineProperty(globalThis, 'window', { configurable: true, value: {
    indexedDB: idb,
    localStorage: { getItem: key => { if(storageFaults.read) throw storageError(); return storage.get(key) ?? null; }, setItem: (key, value) => { if(storageFaults.write) throw storageError(); storage.set(key, value); } },
    addEventListener() {},
  } });
  Object.defineProperty(globalThis, 'navigator', { configurable: true, value: {} });
  const server = await createServer({ root, configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  try {
    const native = await server.ssrLoadModule('/src/lib/api.ts');
    const renewalModule = await server.ssrLoadModule('/src/renewal/lib/httpClient.ts');
    const renewalApi = await server.ssrLoadModule('/src/renewal/lib/api.ts');
    const { uploadFile } = await server.ssrLoadModule('/src/renewal/lib/materials.ts');
    const shared = await server.ssrLoadModule('/src/lib/authSession.ts');
    await run({ native, renewalApi, uploadFile, ...renewalModule, ...shared, idb, storage, storageFaults });
  } finally {
    await server.close();
    for (const [key, descriptor] of previous) {
      if (descriptor) Object.defineProperty(globalThis, key, descriptor); else delete globalThis[key];
    }
  }
}

test('HTTP의 기존·리뉴얼 요청은 같은 탭에서 갱신 Promise와 오류 타입을 공유한다', async () => {
  await environment(async ({ native, createHttpClient, ApiError, idb, storage }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher);
    const results = await Promise.all([native.api.get('/admin/frameworks'), renewal.request('GET', '/sites')]);
    assert.equal(results.length, 2); assert.equal(auth.posts.length, 1); assert.equal(auth.revoked, false);
    assert.equal(native.ApiError, ApiError);
    assert.ok(idb.modes.includes('readwrite'));
    assert.ok(idb.keys.every(key => ['mutex:auth', 'revision:current'].includes(key)));
    assert.equal(storage.size, 0, '자동 갱신은 저장소에 토큰이나 쿠키를 쓰지 않는다');
    assert.ok(auth.calls.some(call => call.url === '/api/v1/admin/frameworks'));
    assert.ok(auth.calls.some(call => call.url === '/api/v1/renewal/sites'));
  });
});

test('서로 다른 탭 상태를 가진 기존·리뉴얼 client도 HTTP IDB 잠금 뒤 /me를 확인한다', async () => {
  await environment(async ({ native, createHttpClient, createIndexedDbMutex, idb }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    // 별도 coordinator 객체는 다른 탭처럼 메모리의 갱신 Promise를 공유하지 않는다.
    const otherTab = { exclusive: createIndexedDbMutex(idb), version: () => '', changed() {}, subscribe() {} };
    const renewal = createHttpClient(auth.fetcher, otherTab);
    await Promise.all([native.api.get('/admin/frameworks'), renewal.request('GET', '/sites')]);
    assert.equal(auth.posts.length, 1); assert.equal(auth.revoked, false);
    assert.ok(idb.modes.length >= 2);
  });
});

test('인증 저장소나 통신 장애는 양쪽 client에서 강제 로그아웃하지 않는다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(); auth.failRefresh = true; globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher);
    let logouts = 0; native.setUnauthorizedHandler(() => logouts++); renewal.setUnauthorizedHandler(() => logouts++);
    for (const request of [() => native.api.get('/admin/frameworks'), () => renewal.request('GET', '/sites')]) {
      await assert.rejects(request(), error => error.status === 503 && error.code === 'AUTH_UNAVAILABLE');
    }
    assert.equal(logouts, 0);
    auth.fetcher = async () => { throw new Error('offline'); }; globalThis.fetch = auth.fetcher;
    await assert.rejects(native.api.get('/admin/frameworks'), error => error.status === 0);
    assert.equal(logouts, 0);
  });
});

test('HTTP에서 IDB가 없으면 무잠금 refresh나 login을 보내지 않고 명시 오류를 준다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher);
    let logouts = 0; native.setUnauthorizedHandler(() => logouts++); renewal.setUnauthorizedHandler(() => logouts++);
    for (const request of [() => native.api.get('/admin/frameworks'), () => renewal.request('GET', '/sites'),
      () => native.authApi.login({ email: 'synthetic@example.invalid', password: 'synthetic' })]) {
      await assert.rejects(request(), error => error.status === 503 && error.code === 'AUTH_COORDINATION_UNAVAILABLE');
    }
    assert.equal(auth.posts.length, 0); assert.equal(logouts, 0);
    assert.equal(auth.calls.some(call => call.url.endsWith('/auth/login')), false);
  }, { idb: undefined });
});

test('HTTP transaction abort는 진행 요청을 중단하고 다음 작업·재로그인용 잠금을 해제한다', async () => {
  await environment(async ({ createIndexedDbMutex, idb }) => {
    const lock = createIndexedDbMutex(idb), started = deferred();
    const first = lock(signal => new Promise((_, reject) => {
      started.resolve(); signal.addEventListener('abort', () => reject(new Error('aborted')), { once: true });
    }));
    const rejected = assert.rejects(first, error => error.code === 'AUTH_COORDINATION_UNAVAILABLE');
    await started.promise;
    const second = lock(async () => 'next operation');
    idb.abortActive();
    await rejected; assert.equal(await second, 'next operation');
    assert.equal(await lock(async () => 'new login allowed'), 'new login allowed');
  });
});

test('native logout은 이미 시작한 renewal refresh 뒤에 처리되고 뒤늦은 갱신이 세션을 되살리지 않는다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(), refreshStarted = deferred(), releaseRefresh = deferred();
    const fetcher = async (url, init) => {
      if (url.endsWith('/auth/refresh')) { refreshStarted.resolve(); await releaseRefresh.promise; }
      return auth.fetcher(url, init);
    };
    globalThis.fetch = fetcher; const renewal = createHttpClient(fetcher);
    const first = renewal.request('GET', '/sites').catch(error => error);
    await refreshStarted.promise;
    const logout = native.authApi.logout();
    assert.equal(auth.calls.some(call => call.url.endsWith('/auth/logout')), false);
    releaseRefresh.resolve(); await Promise.all([first, logout]);
    assert.equal(auth.access, false); assert.equal(auth.posts.length, 1);
    await assert.rejects(renewal.request('GET', '/sites'), error => error.status === 401);
    assert.equal(auth.posts.length, 1, '로그아웃 뒤 옛 refresh를 다시 제출하지 않는다');
  });
});

test('로그인 전에 보낸 늦은 401은 새 세션을 지우거나 추가로 갱신하지 않는다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(), pending = deferred(), started = deferred();
    const fetcher = async (url, init) => {
      if (url.endsWith('/delayed')) { started.resolve(); await pending.promise; return json({}, 401); }
      return auth.fetcher(url, init);
    };
    globalThis.fetch = fetcher; const renewal = createHttpClient(fetcher);
    let logouts = 0; renewal.setUnauthorizedHandler(() => logouts++);
    const old = renewal.request('GET', '/delayed');
    const rejected = assert.rejects(old, error => error.code === 'SESSION_CHANGED');
    await started.promise; await native.authApi.login({ email: 'synthetic@example.invalid', password: 'synthetic' });
    pending.resolve(); await rejected;
    assert.equal(logouts, 0); assert.equal(auth.posts.length, 0); assert.equal(auth.access, true);
  });
});

test('파일전송의 401은 갱신 뒤 명시 재실행을 요구하고 Blob 읽기는 정상 재시도한다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher), form = new FormData(); form.append('note', 'synthetic');
    auth.access = true; await native.authApi.me(); auth.access = false;
    const results = await Promise.allSettled([native.api.post('/uploads', form), renewal.request('GET', '/sites')]);
    assert.equal(results[0].status, 'rejected'); assert.equal(results[0].reason.code, 'AUTH_RETRY_REQUIRED');
    assert.equal(results[1].status, 'fulfilled');
    assert.equal(auth.calls.filter(call => call.url === '/api/v1/uploads').length, 1);
    await native.api.post('/uploads', form);
    const uploads = auth.calls.filter(call => call.url === '/api/v1/uploads');
    assert.equal(uploads.length, 2); assert.equal(uploads[0].init.body, form); assert.equal(uploads[1].init.body, form);
    assert.equal(uploads[0].init.headers, undefined);
    auth.access = false;
    const image = await native.screeningApi.page(1, 1);
    assert.equal(await image.text(), 'page image');
    assert.equal(auth.revoked, false);
  });
});

test('확인된 같은 계정의 일반 JSON 쓰기는 잠금 안에서 갱신·재전송한다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher);
    auth.access = true; await native.authApi.me(); auth.access = false;
    await Promise.all([native.api.post('/proof', { from: 'native' }), renewal.request('POST', '/proof', { from: 'renewal' })]);
    assert.equal(auth.posts.length, 1); assert.equal(auth.revoked, false);
    assert.equal(auth.writes.length, 2); assert.ok(auth.writes.every(row => row.account === 'A'));
  });
});

for (const fault of ['quota', 'read-failure', 'missing-event']) {
  test(`다른 탭 계정 전환(${fault})은 원래 요청과 오래된 화면의 후속 쓰기를 차단한다`, async () => {
    await environment(async ({ native, createHttpClient, browserCoordinator, storageFaults }) => {
      const auth = rotatingServer(), started = deferred(), release = deferred(); let first = true;
      const fetcher = async (url, init) => {
        if (first && url.endsWith('/proof')) { first = false; started.resolve(); await release.promise; return json({}, 401); }
        return auth.fetcher(url, init);
      };
      globalThis.fetch = fetcher;
      const otherTab = createHttpClient(fetcher, { ...browserCoordinator() });
      auth.access = true; await native.authApi.me(); await otherTab.request('GET', '/me'); auth.access = false;
      const original = native.api.post('/proof', { intendedFor: 'A' });
      const rejected = assert.rejects(original, error => error.code === 'SESSION_CHANGED');
      await started.promise;
      storageFaults.write = fault === 'quota'; storageFaults.read = fault === 'read-failure';
      const login = otherTab.request('POST', '/auth/login', { email: 'B' });
      await delay(5);
      assert.equal(auth.calls.some(call => call.url.endsWith('/auth/login')), false, '최초 쓰기 처리 중에는 계정 전환도 기다린다');
      release.resolve(); await login; await rejected;
      assert.equal(auth.account, 'B'); assert.equal(auth.writes.length, 0);
      await assert.rejects(native.api.post('/proof', { intendedFor: 'still-A' }), error => error.code === 'SESSION_CHANGED');
      assert.equal(auth.writes.length, 0);
      assert.equal((await native.authApi.me()).id, 2, '명시적인 내 정보 확인 후에만 새 인증 맥락을 사용한다');
      await native.api.post('/proof', { intendedFor: 'explicit-B' });
      assert.deepEqual(auth.writes.map(row => row.account), ['B']);
    });
  });
}

test('공유 IDB 변경 번호를 읽지 못하면 이미 받은 401 뒤 쓰기를 재전송하지 않는다', async () => {
  await environment(async ({ native, idb }) => {
    const auth = rotatingServer(), started = deferred(), release = deferred(); let first = true;
    const fetcher = async (url, init) => {
      if (first && url.endsWith('/proof')) { first = false; started.resolve(); await release.promise; return json({}, 401); }
      return auth.fetcher(url, init);
    };
    globalThis.fetch = fetcher; auth.access = true; await native.authApi.me(); auth.access = false;
    const original = native.api.post('/proof', { intendedFor: 'A' });
    const rejected = assert.rejects(original, error => error.code === 'AUTH_COORDINATION_UNAVAILABLE');
    await started.promise; idb.failRevisionRead = true; release.resolve(); await rejected;
    assert.equal(auth.writes.length, 0); assert.equal(auth.posts.length, 0);
  });
});

test('IDB 변경 번호를 쓰지 못하면 로그인 전송을 막고, 쓰기 복구 후 재로그인이 가능하다', async () => {
  await environment(async ({ native, idb }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    auth.access = true; await native.authApi.me(); idb.failRevisionWrite = true;
    await assert.rejects(native.authApi.login({ email: 'B', password: 'synthetic' }), error => error.code === 'AUTH_COORDINATION_UNAVAILABLE');
    assert.equal(auth.calls.some(call => call.url.endsWith('/auth/login')), false); assert.equal(auth.account, 'A');
    idb.failRevisionWrite = false;
    await native.authApi.login({ email: 'B', password: 'synthetic' });
    await native.api.post('/proof', { intendedFor: 'B' });
    assert.deepEqual(auth.writes.map(row => row.account), ['B']);
  });
});

test('로그인 응답 뒤 공유 변경 기록 실패도 오래된 요청을 허용하지 않으며 재로그인으로 복구한다', async () => {
  await environment(async ({ native, idb }) => {
    const auth = rotatingServer(); let failCompletion = true;
    const fetcher = async (url, init) => {
      const response = await auth.fetcher(url, init);
      if (failCompletion && url.endsWith('/auth/login')) idb.failRevisionWrite = true;
      return response;
    };
    globalThis.fetch = fetcher; auth.access = true; await native.authApi.me();
    await assert.rejects(native.authApi.login({ email: 'B', password: 'synthetic' }), error => error.code === 'AUTH_COORDINATION_UNAVAILABLE');
    assert.equal(auth.account, 'B');
    idb.failRevisionWrite = false;
    await assert.rejects(native.api.post('/proof', { intendedFor: 'old-A' }), error => error.code === 'SESSION_CHANGED');
    assert.equal(auth.writes.length, 0);
    failCompletion = false; await native.authApi.login({ email: 'B', password: 'synthetic' });
    await native.api.post('/proof', { intendedFor: 'new-B' });
    assert.equal(auth.writes.length, 1);
  });
});

test('명확히 실패한 로그인·로그아웃은 기존 인증 맥락을 유지하고 네트워크 불명 상태는 재로그인을 요구한다', async () => {
  await environment(async ({ native }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    auth.access = true; await native.authApi.me();
    auth.failLogin = true;
    await assert.rejects(native.authApi.login({ email: 'B', password: 'wrong' }), error => error.status === 401);
    auth.failLogin = false;
    await native.api.post('/proof', { intendedFor: 'A' });
    auth.failLogout = true;
    await assert.rejects(native.authApi.logout(), error => error.status === 503);
    auth.failLogout = false;
    await native.api.post('/proof', { intendedFor: 'A' });
    globalThis.fetch = async url => { if (url.endsWith('/auth/login')) throw new Error('offline'); return auth.fetcher(url); };
    await assert.rejects(native.authApi.login({ email: 'B', password: 'synthetic' }), error => error.status === 0);
    globalThis.fetch = auth.fetcher;
    await assert.rejects(native.api.post('/proof', { intendedFor: 'uncertain' }), error => error.code === 'SESSION_CHANGED');
    await native.authApi.login({ email: 'A', password: 'synthetic' });
    await native.api.post('/proof', { intendedFor: 'A' });
    assert.equal(auth.writes.length, 3); assert.ok(auth.writes.every(row => row.account === 'A'));
  });
});

test('신원을 확인하지 않은 쓰기와 기존 긴 PDF 분석의 자동 재전송은 보수적으로 중단한다', async () => {
  await environment(async ({ native }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher; auth.access = true;
    await assert.rejects(native.api.post('/proof', {}), error => error.code === 'AUTH_SESSION_UNCONFIRMED');
    assert.equal(auth.writes.length, 0);
    await native.authApi.me(); auth.access = false;
    await assert.rejects(native.screeningApi.analyze(1, [1], false), error => error.code === 'AUTH_RETRY_REQUIRED');
    assert.equal(auth.calls.filter(call => call.url.endsWith('/uploads/1/screenings')).length, 1);
    assert.equal(auth.posts.length, 1);
  });
});

test('최초 긴 파일 쓰기도 완료 전에 다른 계정 로그인이 끼어들지 못하고 장기 상한을 사용한다', async () => {
  await environment(async ({ native, createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(), started = deferred(), release = deferred(), held = [], owners = [];
    const fetcher = async (url, init) => {
      if (url.endsWith('/uploads')) { owners.push(auth.account); started.resolve(); await release.promise; return json({}, 201); }
      return auth.fetcher(url, init);
    };
    globalThis.fetch = fetcher; auth.access = true; await native.authApi.me();
    const base = browserCoordinator(), original = base.exclusive;
    base.exclusive = (work, options) => { held.push(options?.timeoutMs); return original(work, options); };
    const other = createHttpClient(fetcher, { ...base });
    const form = new FormData(); form.append('synthetic', 'file');
    const upload = native.api.post('/uploads', form).catch(error => error);
    await started.promise;
    const login = other.request('POST', '/auth/login', { email: 'B' });
    await delay(5);
    assert.equal(auth.calls.some(call => call.url.endsWith('/auth/login')), false);
    release.resolve(); await Promise.all([upload, login]);
    assert.deepEqual(owners, ['A']); assert.equal(auth.account, 'B');
    assert.ok(held.some(timeout => timeout >= 900_000));
  });
});

test('장기 작업의 30초 후에도 소유 잠금은 유지하되 다른 인증 작업의 획득 대기는 종료한다', async t => {
  await environment(async ({ createIndexedDbMutex, idb }) => {
    const lock = createIndexedDbMutex(idb), started = deferred(), release = deferred();
    t.mock.timers.enable({ apis: ['setTimeout'] });
    try {
      let signal;
      const long = lock(async current => { signal = current; started.resolve(); await release.promise; return 'uploaded'; }, { timeoutMs: 960_000 });
      await started.promise;
      let entered = false;
      const waiting = lock(async () => { entered = true; });
      const rejected = assert.rejects(waiting, error => error.code === 'AUTH_COORDINATION_UNAVAILABLE');
      await new Promise(resolve => setImmediate(resolve));
      t.mock.timers.tick(30_001); await rejected;
      assert.equal(entered, false); assert.equal(signal.aborted, false);
      release.resolve(); assert.equal(await long, 'uploaded');
      assert.equal(await lock(async () => 'new login'), 'new login');
    } finally { t.mock.timers.reset(); }
  });
});

test('Web Locks 경로도 같은 공유 변경 번호와 인증 요청 signal을 유지한다', async () => {
  await environment(async ({ native }) => {
    const calls = [];
    navigator.locks = { request: async (name, options, work) => {
      calls.push({ name, options }); return work();
    } };
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    await native.api.get('/admin/frameworks');
    assert.equal(auth.posts.length, 1); assert.equal(auth.revoked, false);
    assert.ok(calls.every(call => call.name === 'terre.auth.session' && call.options.signal instanceof AbortSignal));
    assert.ok(auth.calls.filter(call => call.url.endsWith('/auth/refresh')).every(call => call.init.signal instanceof AbortSignal));
  });
});

test('공유 변경 기록이 지워지면 새 고유 번호를 만들고 이전 화면의 쓰기를 차단한다', async () => {
  await environment(async ({ native, browserCoordinator, idb }) => {
    const auth = rotatingServer(); auth.access = true; globalThis.fetch = auth.fetcher;
    await native.authApi.me(); const previous = await browserCoordinator().version();
    idb.clearRevision();
    const current = await browserCoordinator().version();
    assert.ok(previous); assert.ok(current); assert.notEqual(current, previous);
    await assert.rejects(native.api.post('/proof', { intendedFor: 'stale' }), error => error.code === 'SESSION_CHANGED');
    assert.equal(auth.writes.length, 0);
  });
});

for (const client of ['native', 'renewal']) {
  for (const action of ['login', 'logout']) {
    test(`${client}의 오래된 계정 맥락은 실패 ${action}으로 다른 계정에 재바인딩되지 않는다`, async () => {
      await environment(async ({ native, createHttpClient, browserCoordinator }) => {
        const auth = rotatingServer(); auth.access = true; globalThis.fetch = auth.fetcher;
        const local = createHttpClient(auth.fetcher);
        const otherTab = createHttpClient(auth.fetcher, { ...browserCoordinator() });
        const getMe = () => client === 'native' ? native.authApi.me() : local.request('GET', '/me');
        const write = () => client === 'native' ? native.api.post('/proof', { intendedFor: 'A' }) : local.request('POST', '/proof', { intendedFor: 'A' });
        assert.equal((await getMe()).id, 1);
        await otherTab.request('POST', '/auth/login', { email: 'B' });
        assert.equal(auth.account, 'B');
        auth.failLogin = action === 'login'; auth.failLogout = action === 'logout';
        const failed = client === 'native'
          ? action === 'login' ? native.authApi.login({ email: 'wrong', password: 'wrong' }) : native.authApi.logout()
          : local.request('POST', `/auth/${action}`, { email: 'wrong', password: 'wrong' });
        await assert.rejects(failed, error => error.status === (action === 'login' ? 401 : 503));
        await assert.rejects(write(), error => error.code === 'SESSION_CHANGED');
        assert.equal(auth.writes.length, 0); assert.equal(auth.account, 'B');
        assert.equal((await getMe()).id, 2, '명시적인 내 정보 확인은 여전히 정상 복구 경로다');
        await write(); assert.equal(auth.writes.length, 1);
      });
    });
  }
}

test('자동 /me가 다른 계정으로 바뀌어도 열린 사업장 양식의 API는 새 기업에 재바인딩되지 않는다', async () => {
  await environment(async ({ native, renewalApi, createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(); auth.access = true; globalThis.fetch = auth.fetcher;
    await native.authApi.me();
    const oldForm = renewalApi.bindApiToCurrentSession();
    const otherTab = createHttpClient(auth.fetcher, { ...browserCoordinator() });
    await otherTab.request('POST', '/auth/login', { email: 'B' });
    await renewalApi.api.get('/me'); // AuthProvider의 세션 알림 뒤 자동 재조회와 같은 실제 호출
    await assert.rejects(oldForm.post('/proof', { intendedFor: 'A' }), error => error.code === 'SESSION_CHANGED');
    assert.equal(auth.writes.length, 0);
    const newForm = renewalApi.bindApiToCurrentSession();
    await newForm.post('/proof', { intendedFor: 'B' });
    assert.deepEqual(auth.writes.map(row => row.account), ['B']);
  });
});

test('같은 주체의 /me 새 객체·동일 계정 재로그인·토큰 갱신은 양식의 쓰기 맥락을 유지한다', async () => {
  await environment(async ({ native, renewalApi, createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(); auth.access = true; globalThis.fetch = auth.fetcher;
    await renewalApi.api.get('/me');
    const form = renewalApi.bindApiToCurrentSession();
    await native.authApi.me();
    await form.post('/proof', { stage: 'same-me' });
    await createHttpClient(auth.fetcher, { ...browserCoordinator() }).request('POST', '/auth/login', { email: 'A' });
    await renewalApi.api.get('/me');
    await form.post('/proof', { stage: 'same-login' });
    auth.access = false;
    await form.post('/proof', { stage: 'refreshed' });
    assert.equal(auth.posts.length, 1);
    assert.equal(auth.writes.length, 3);
    assert.ok(auth.writes.every(row => row.account === 'A'));
  });
});

for (const changed of ['org', 'role']) {
  test(`같은 회원이라도 ${changed} 변경을 /me에서 확인하면 기존 초안의 쓰기를 차단한다`, async () => {
    await environment(async ({ native, renewalApi }) => {
      const auth = rotatingServer(); auth.access = true;
      let me = { id: 1, org: { id: 100 }, role: 'CORP' };
      globalThis.fetch = (url, init) => url.endsWith('/me') ? Promise.resolve(json(me)) : auth.fetcher(url, init);
      await native.authApi.me();
      const form = renewalApi.bindApiToCurrentSession();
      me = changed === 'org' ? { ...me, org: { id: 300 } } : { ...me, role: 'CONSULTANT' };
      await renewalApi.api.get('/me');
      await assert.rejects(form.post('/proof', { oldDraft: true }), error => error.code === 'SESSION_CHANGED');
      assert.equal(auth.writes.length, 0);
      await renewalApi.bindApiToCurrentSession().post('/proof', { newDraft: true });
      assert.equal(auth.writes.length, 1);
    });
  });
}

test('성공 logout 후 같은 계정으로 다시 로그인해도 이전 양식 맥락은 폐기된다', async () => {
  await environment(async ({ native, renewalApi }) => {
    const auth = rotatingServer(); auth.access = true; globalThis.fetch = auth.fetcher;
    await native.authApi.me(); const form = renewalApi.bindApiToCurrentSession();
    await native.authApi.logout();
    await native.authApi.login({ email: 'A', password: 'synthetic' });
    await renewalApi.api.get('/me');
    await assert.rejects(form.post('/proof', { oldDraft: true }), error => error.code === 'SESSION_CHANGED');
    assert.equal(auth.writes.length, 0);
    await renewalApi.bindApiToCurrentSession().post('/proof', {});
    assert.equal(auth.writes.length, 1);
  });
});

test('원격 signed-out 알림도 기존 양식 맥락을 폐기한다', async () => {
  await environment(async ({ sessionState, confirmSession, captureWriteContext, assertWriteContext }) => {
    let notify;
    const coordinator = { exclusive: work => work(), version: () => 'same', changed() {}, subscribe(fn) { notify = fn; } };
    const state = sessionState(coordinator), me = { id: 1, org: { id: 100 }, role: 'CORP' };
    await confirmSession(state, coordinator, '/me', me, 'same');
    const form = captureWriteContext(state);
    notify('signed-out');
    await confirmSession(state, coordinator, '/me', me, 'same');
    assert.throws(() => assertWriteContext(state, form), error => error.code === 'SESSION_CHANGED');
  });
});

test('workspace 키는 회원·기업·역할에만 따라 바뀌고 표시명·일반 정보 재조회에는 유지된다', async () => {
  await environment(async ({ principalKey }) => {
    const original = { id: 1, org: { id: 100, name: 'before' }, role: 'CORP', name: 'before' };
    assert.equal(principalKey(original), principalKey({ ...original, name: 'after', org: { id: 100, name: 'after' } }));
    assert.equal(principalKey(original), principalKey({ id: 1, orgId: 100, role: 'CORP' }));
    for (const changed of [{ ...original, id: 2 }, { ...original, org: { id: 200 } }, { ...original, role: 'ADMIN' }, null]) {
      assert.notEqual(principalKey(original), principalKey(changed));
    }
  });
});

test('잠금 안 공유 버전 조회 중 같은 revision에서 기업이 바뀌어도 실제 쓰기 전 다시 확인한다', async () => {
  await environment(async ({ createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(); auth.access = true;
    let me = { id: 1, org: { id: 100 }, role: 'CORP' }, pause = false, reads = 0;
    const checking = deferred(), release = deferred(), base = browserCoordinator();
    const coordinator = { ...base, version: async () => {
      if (pause && ++reads === 2) { checking.resolve(); await release.promise; }
      return base.version();
    } };
    const client = createHttpClient((url, init) => url.endsWith('/me') ? Promise.resolve(json(me)) : auth.fetcher(url, init), coordinator);
    await client.request('GET', '/me'); const context = client.captureWriteContext();
    pause = true;
    const writing = client.request('POST', '/proof', { oldDraft: true }, context);
    const rejected = assert.rejects(writing, error => error.code === 'SESSION_CHANGED');
    await checking.promise;
    me = { ...me, org: { id: 200 } }; await client.request('GET', '/me');
    release.resolve(); await rejected;
    assert.equal(auth.writes.length, 0);
  });
});

test('401 갱신 대기 중 /me가 다른 기업을 확인하면 원래 초안을 재전송하지 않는다', async () => {
  await environment(async ({ createHttpClient }) => {
    const auth = rotatingServer(); auth.access = true;
    let orgId = 100;
    const refreshing = deferred(), release = deferred();
    const client = createHttpClient(async (url, init) => {
      if (url.endsWith('/auth/refresh')) { refreshing.resolve(); await release.promise; }
      if (url.endsWith('/me') && auth.access) return json({ id: 1, org: { id: orgId }, role: 'CORP' });
      return auth.fetcher(url, init);
    });
    await client.request('GET', '/me'); const context = client.captureWriteContext();
    auth.access = false;
    const writing = client.request('POST', '/proof', { oldDraft: true }, context);
    const rejected = assert.rejects(writing, error => error.code === 'SESSION_CHANGED');
    await refreshing.promise;
    orgId = 200; auth.access = true; await client.request('GET', '/me');
    release.resolve(); await rejected;
    assert.equal(auth.calls.filter(call => call.url.endsWith('/proof')).length, 1);
    assert.equal(auth.writes.length, 0);
  });
});

test('공통 근거 입력의 업로드 뒤 계정이 바뀌면 후속 기업 근거 PUT은 전송하지 않는다', async () => {
  await environment(async ({ renewalApi, createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(); auth.access = true;
    globalThis.fetch = async (url, init) => {
      if (url.endsWith('/uploads')) return json({ id: 41 });
      return auth.fetcher(url, init);
    };
    await renewalApi.api.get('/me');
    const form = renewalApi.bindApiToCurrentSession();
    const bytes = new FormData(); bytes.append('file', new Blob(['synthetic']), 'proof.pdf');
    const uploaded = await form.upload('/uploads', bytes);
    assert.equal(uploaded.id, 41);
    await createHttpClient(auth.fetcher, { ...browserCoordinator() }).request('POST', '/auth/login', { email: 'B' });
    await renewalApi.api.get('/me');
    await assert.rejects(form.put('/evidence/indicators/7', { valueText: 'old A draft', uploadId: uploaded.id }),
      error => error.code === 'SESSION_CHANGED');
    assert.equal(auth.calls.filter(call => call.init.method === 'PUT' && call.url.endsWith('/evidence/indicators/7')).length, 0);
  });
});

test('다중 자료 업로드 도중 계정이 바뀌면 다음 파일 start와 원본 바이트를 새 기업에 보내지 않는다', async () => {
  await environment(async ({ renewalApi, uploadFile, createHttpClient, browserCoordinator }) => {
    const auth = rotatingServer(); auth.access = true;
    const starts = [], chunks = [];
    globalThis.fetch = async (url, init) => {
      if (url.endsWith('/site-materials/uploads') && init.method === 'POST') {
        starts.push({ account: auth.account, body: init.body });
        return json({ token: `t${starts.length}`, chunkBytes: 100, totalChunks: 1 });
      }
      if (/\/site-materials\/uploads\/t\d+\/chunks\/0$/.test(url)) {
        chunks.push({ account: auth.account, bytes: init.body }); return json({});
      }
      if (/\/site-materials\/uploads\/t\d+\/complete$/.test(url)) return json({});
      return auth.fetcher(url, init);
    };
    await renewalApi.api.get('/me'); const form = renewalApi.bindApiToCurrentSession();
    const deps = {
      start: (fileName, sizeBytes) => form.post('/site-materials/uploads', { fileName, sizeBytes }),
      status: token => { form.assertCurrent(); return form.get(`/site-materials/uploads/${token}`); },
      chunk: (token, index, bytes) => form.putBytes(`/site-materials/uploads/${token}/chunks/${index}`, bytes),
      complete: token => form.post(`/site-materials/uploads/${token}/complete`),
      cancel: token => form.del(`/site-materials/uploads/${token}`),
    };
    await uploadFile(new File(['first A'], 'first.pdf'), {}, undefined, deps);
    await createHttpClient(auth.fetcher, { ...browserCoordinator() }).request('POST', '/auth/login', { email: 'B' });
    await renewalApi.api.get('/me');
    await assert.rejects(uploadFile(new File(['second A'], 'second.pdf'), {}, undefined, deps),
      error => error.code === 'SESSION_CHANGED');
    assert.equal(starts.length, 1); assert.equal(chunks.length, 1);
    assert.ok([...starts, ...chunks].every(call => call.account === 'A'));
  });
});
