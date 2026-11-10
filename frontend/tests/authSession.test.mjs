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
  let active;
  const queue = [], modes = [], keys = [];
  const activate = () => { if (!active && queue.length) { active = queue.shift(); active.run(); } };
  const db = {
    objectStoreNames: { contains: () => true }, close() {},
    transaction(store, mode) {
      assert.equal(store, 'mutex'); modes.push(mode);
      let pending = 0, ended = false;
      const requests = [];
      const finish = aborted => {
        if (ended) return;
        ended = true;
        const index = queue.indexOf(tx); if (index >= 0) queue.splice(index, 1);
        if (active === tx) active = undefined;
        if (aborted) tx.onabort?.(); else tx.oncomplete?.();
        activate();
      };
      const schedule = request => setImmediate(() => {
        if (ended) return;
        request.result = undefined;
        request.onsuccess?.(); pending--;
        if (!pending) setImmediate(() => { if (!pending) finish(false); });
      });
      const tx = {
        abort: () => finish(true),
        run() { requests.splice(0).forEach(schedule); },
        objectStore() {
          return { get(key) {
            if (ended) throw new Error('TransactionInactiveError');
            keys.push(key); pending++;
            const request = {};
            if (active === tx) schedule(request); else requests.push(request);
            return request;
          } };
        },
      };
      queue.push(tx); setImmediate(activate); return tx;
    },
  };
  return {
    modes, keys,
    abortActive() { active?.abort(); },
    open() { const request = {}; setImmediate(() => { request.result = db; request.onsuccess?.(); }); return request; },
  };
}

function rotatingServer() {
  const state = { access: false, refresh: 'r0', revoked: false, posts: [], calls: [], next: 1, failRefresh: false };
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
    if (url.endsWith('/auth/logout')) { state.access = false; return new Response(null, { status: 204 }); }
    if (url.endsWith('/auth/login')) { state.access = true; state.refresh = `r${state.next++}`; return json({ id: 1 }); }
    if (!state.access || state.revoked) return json({ code: 'ACCESS_EXPIRED' }, 401);
    if (url.includes('/pages/')) return new Response('page image');
    return json({ ready: true });
  };
  return state;
}

async function environment(run, options = {}) {
  const idb = Object.hasOwn(options, 'idb') ? options.idb : indexedDbModel();
  const previous = new Map(['window', 'navigator', 'fetch'].map(key => [key, Object.getOwnPropertyDescriptor(globalThis, key)]));
  const storage = new Map();
  Object.defineProperty(globalThis, 'window', { configurable: true, value: {
    indexedDB: idb,
    localStorage: { getItem: key => storage.get(key) ?? null, setItem: (key, value) => storage.set(key, value) },
    addEventListener() {},
  } });
  Object.defineProperty(globalThis, 'navigator', { configurable: true, value: {} });
  const server = await createServer({ root, configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  try {
    const native = await server.ssrLoadModule('/src/lib/api.ts');
    const renewalModule = await server.ssrLoadModule('/src/renewal/lib/httpClient.ts');
    const shared = await server.ssrLoadModule('/src/lib/authSession.ts');
    await run({ native, ...renewalModule, ...shared, idb, storage });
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
    assert.ok(idb.modes.every(mode => mode === 'readwrite'));
    assert.ok(idb.keys.every(key => key === 'auth'));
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

test('기존 FormData 업로드와 Blob 조회도 같은 인증 조정을 거쳐 원래 요청을 재시도한다', async () => {
  await environment(async ({ native, createHttpClient }) => {
    const auth = rotatingServer(); globalThis.fetch = auth.fetcher;
    const renewal = createHttpClient(auth.fetcher), form = new FormData(); form.append('note', 'synthetic');
    await Promise.all([native.api.post('/uploads', form), renewal.request('GET', '/sites')]);
    const uploads = auth.calls.filter(call => call.url === '/api/v1/uploads');
    assert.equal(uploads.length, 2); assert.equal(uploads[0].init.body, form); assert.equal(uploads[1].init.body, form);
    assert.equal(uploads[0].init.headers, undefined);
    auth.access = false;
    const image = await native.screeningApi.page(1, 1);
    assert.equal(await image.text(), 'page image');
    assert.equal(auth.revoked, false);
  });
});
