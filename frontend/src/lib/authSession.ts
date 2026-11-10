import { ApiError } from './httpError';

export type SessionChange = 'signed-in' | 'signed-out';
export interface SessionLockOptions { timeoutMs?: number }
export interface SessionCoordinator {
  exclusive<T>(work: (signal?: AbortSignal) => Promise<T>, options?: SessionLockOptions): Promise<T>;
  version(): string | Promise<string>;
  beginChange?(): void | Promise<void>;
  cancelChange?(kind: SessionChange): void | Promise<void>;
  changed(kind: SessionChange): void | Promise<void>;
  subscribe(handler: (kind: SessionChange) => void): void;
}

const unavailable = () => new ApiError(503,
  '로그인 상태를 안전하게 확인하지 못했습니다. 브라우저 설정과 다른 탭의 작업을 확인한 뒤 다시 시도하세요.', 'AUTH_COORDINATION_UNAVAILABLE');

/**
 * HTTP에서도 같은 origin의 인증 변경을 직렬화한다. readwrite transaction 자체가 잠금이며
 * 저장하는 자격증명이나 만료 lease는 없다. 탭 종료/연결 중단 시 브라우저가 transaction을 해제한다.
 * 네트워크 응답을 기다리는 동안 짧은 읽기 요청을 이어 transaction을 활성 상태로 유지한다.
 */
export function createIndexedDbMutex(factory: IDBFactory | undefined) {
  let opening: Promise<IDBDatabase> | null = null;
  const database = () => {
    if (!factory) return Promise.reject(unavailable());
    opening ??= new Promise<IDBDatabase>((resolve, reject) => {
      const req = factory.open('terre-auth-session', 1);
      let settled = false;
      req.onupgradeneeded = () => {
        if (!req.result.objectStoreNames.contains('mutex')) req.result.createObjectStore('mutex');
      };
      req.onerror = req.onblocked = () => { settled = true; opening = null; reject(unavailable()); };
      req.onsuccess = () => {
        if (settled) { req.result.close(); return; }
        const db = req.result;
        db.onversionchange = () => { db.close(); opening = null; };
        resolve(db);
      };
    }).catch(() => { opening = null; throw unavailable(); });
    return opening;
  };
  return async <T>(work: (signal?: AbortSignal) => Promise<T>, options?: SessionLockOptions): Promise<T> => {
    const db = await database();
    return new Promise<T>((resolve, reject) => {
      const aborter = new AbortController();
      let tx: IDBTransaction;
      try { tx = db.transaction('mutex', 'readwrite'); }
      catch { opening = null; reject(unavailable()); return; }
      let started = false, finished = false, settled = false, failed = false;
      let result: T | undefined, failure: unknown;
      const complete = (error?: unknown) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        if (error) { aborter.abort(); reject(error); }
        else if (failed) reject(failure);
        else resolve(result as T);
      };
      const timedOut = () => {
        aborter.abort();
        try { tx.abort(); } catch { /* 이미 끝난 transaction */ }
        complete(unavailable());
      };
      // 획득 대기는 30초다. 이미 획득한 긴 파일/분석 요청은 별도 상한을 사용한다.
      let timer = setTimeout(timedOut, 30_000);
      tx.onabort = tx.onerror = () => complete(unavailable());
      tx.oncomplete = () => complete(finished ? undefined : unavailable());
      const pulse = () => {
        let req: IDBRequest;
        try { req = tx.objectStore('mutex').get('auth'); }
        catch { complete(unavailable()); return; }
        req.onerror = () => { try { tx.abort(); } catch { complete(unavailable()); } };
        req.onsuccess = () => {
          if (settled) return;
          if (!started) {
            started = true;
            clearTimeout(timer);
            timer = setTimeout(timedOut, options?.timeoutMs ?? 30_000);
            void Promise.resolve().then(() => work(aborter.signal)).then(
              value => { result = value; finished = true; },
              error => { failure = error; failed = true; finished = true; },
            );
          }
          if (!finished) pulse();
          // 마지막 읽기가 끝나면 자동 commit한다. 성공/실패 알림은 oncomplete에서 처리한다.
        };
      };
      pulse();
    });
  };
}

function webExclusive<T>(work: (signal?: AbortSignal) => Promise<T>, options?: SessionLockOptions): Promise<T> {
  const queued = new AbortController();
  const timer = setTimeout(() => queued.abort(), 30_000);
  return navigator.locks.request('terre.auth.session', { signal: queued.signal }, async () => {
    clearTimeout(timer);
    const running = new AbortController();
    let expired = false;
    const holdTimer = setTimeout(() => { expired = true; running.abort(); }, options?.timeoutMs ?? 30_000);
    try { return await work(running.signal); }
    catch (error) { if (expired) throw unavailable(); throw error; }
    finally { clearTimeout(holdTimer); }
  }).catch(error => { if (queued.signal.aborted) throw unavailable(); throw error; })
    .finally(() => clearTimeout(timer));
}

let browserSession: SessionCoordinator | undefined;
let changeSequence = 0;
const changedSession = () => new ApiError(409, '로그인 상태가 변경되었습니다. 로그인 정보를 다시 확인하세요.', 'SESSION_CHANGED');
const nextRevision = () => `${Date.now()}:${++changeSequence}:${Math.random()}`;

/** 계정·토큰 대신 인증 변경 번호만 보관한다. 잠금 store와 분리하여 잠금 안에서도 조회한다. */
function revisionStore(factory: IDBFactory | undefined) {
  let opening: Promise<IDBDatabase> | null = null;
  const database = () => {
    if (!factory) return Promise.reject(unavailable());
    opening ??= new Promise<IDBDatabase>((resolve, reject) => {
      const request = factory.open('terre-auth-revision', 1);
      let settled = false;
      request.onupgradeneeded = () => {
        if (!request.result.objectStoreNames.contains('revision')) request.result.createObjectStore('revision');
      };
      request.onerror = request.onblocked = () => { settled = true; opening = null; reject(unavailable()); };
      request.onsuccess = () => {
        if (settled) { request.result.close(); return; }
        request.result.onversionchange = () => { request.result.close(); opening = null; };
        resolve(request.result);
      };
    }).catch(() => { opening = null; throw unavailable(); });
    return opening;
  };
  type Revision = { value: string; changing: boolean };
  return {
    async read(): Promise<string> {
      const db = await database();
      return new Promise((resolve, reject) => {
        let tx: IDBTransaction;
        // 처음이거나 기록이 지워졌으면 고유 번호를 원자적으로 만든다. 옛 빈 번호를 재사용하지 않는다.
        try { tx = db.transaction('revision', 'readwrite'); }
        catch { opening = null; reject(unavailable()); return; }
        let request: IDBRequest;
        try { request = tx.objectStore('revision').get('current'); }
        catch { reject(unavailable()); return; }
        let state: Revision | undefined;
        request.onsuccess = () => {
          state = request.result as Revision | undefined;
          if (state === undefined) {
            state = { value: nextRevision(), changing: false };
            tx.objectStore('revision').put(state, 'current');
          }
        };
        tx.onabort = tx.onerror = () => reject(unavailable());
        tx.oncomplete = () => {
          if (!state || typeof state.value !== 'string' || !state.value || typeof state.changing !== 'boolean') { reject(unavailable()); return; }
          if (state?.changing) { reject(changedSession()); return; }
          resolve(state.value);
        };
      });
    },
    async write(changing: boolean): Promise<string> {
      const db = await database();
      const value = nextRevision();
      return new Promise((resolve, reject) => {
        let tx: IDBTransaction;
        try {
          tx = db.transaction('revision', 'readwrite');
          tx.objectStore('revision').put({ value, changing } satisfies Revision, 'current');
        } catch { opening = null; reject(unavailable()); return; }
        tx.onabort = tx.onerror = () => reject(unavailable());
        tx.oncomplete = () => resolve(value);
      });
    },
  };
}

export function browserCoordinator(): SessionCoordinator | undefined {
  if (typeof window === 'undefined') return undefined;
  if (browserSession) return browserSession;
  const key = 'terre.auth.change';
  let factory: IDBFactory | undefined;
  try { factory = window.indexedDB; } catch { /* 저장소가 막혔으면 잠금을 거절하고 중복 전송하지 않는다. */ }
  const indexedExclusive = createIndexedDbMutex(factory);
  const revision = revisionStore(factory);
  const publish = async (kind: SessionChange) => {
    const value = await revision.write(false);
    // localStorage는 알림용이다. 읽기·쓰기 실패에도 authoritative revision은 IDB에 남는다.
    try { window.localStorage.setItem(key, JSON.stringify({ version: value, kind })); } catch { /* 알림 누락은 요청 시 IDB 조회로 검출한다. */ }
  };
  browserSession = {
    exclusive: (work, options) => navigator.locks ? webExclusive(work, options) : indexedExclusive(work, options),
    version: revision.read,
    beginChange: async () => { await revision.write(true); },
    cancelChange: publish,
    changed: publish,
    subscribe(handler) {
      window.addEventListener('storage', event => {
        if (event.key !== key || !event.newValue) return;
        try {
          const { kind, version } = JSON.parse(event.newValue);
          if (kind === 'signed-in' || kind === 'signed-out') {
            void revision.read().then(current => { if (current === version) handler(kind); }).catch(() => undefined);
          }
        } catch { /* 다른 형식의 값은 무시한다. */ }
      });
    },
  };
  return browserSession;
}

interface SessionState {
  refreshing: Promise<boolean> | null;
  refreshedCount: number;
  version: number;
  changing: number;
  refreshAllowed: boolean;
  trustedVersion: string | undefined;
  principal: string | undefined;
  writeScope: object;
  changeHandlers: Set<(kind: SessionChange) => void>;
}
const sessions = new WeakMap<SessionCoordinator, SessionState>();
const initial = (): SessionState => ({ refreshing: null, refreshedCount: 0, version: 0, changing: 0,
  refreshAllowed: true, trustedVersion: undefined, principal: undefined, writeScope: {}, changeHandlers: new Set() });

/** 같은 탭의 기존/리뉴얼 client도 하나의 갱신 결과와 세션 변경 번호를 공유한다. */
export function sessionState(coordinator: SessionCoordinator | undefined): SessionState {
  if (!coordinator) return initial();
  const existing = sessions.get(coordinator);
  if (existing) return existing;
  const state = initial();
  sessions.set(coordinator, state);
  coordinator.subscribe(kind => {
    state.version += 1;
    state.refreshAllowed = kind === 'signed-in';
    if (kind === 'signed-out') clearConfirmedSession(state);
    if (!state.changing) state.changeHandlers.forEach(handler => handler(kind));
  });
  return state;
}

export async function assertSessionVersion(coordinator: SessionCoordinator | undefined, expected: string | undefined) {
  if (coordinator && await coordinator.version() !== expected) throw changedSession();
}

/** 알림이 누락돼도 화면이 확인했던 인증 맥락과 다른 계정으로 쓰지 않는다. */
export function requireSessionBinding(state: SessionState, coordinator: SessionCoordinator | undefined,
                                      method: string, route: string, revision: string | undefined) {
  if (!coordinator || route === '/me' || route.startsWith('/auth/')) return;
  if (state.trustedVersion !== undefined && state.trustedVersion !== revision) throw changedSession();
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && state.trustedVersion === undefined) {
    throw new ApiError(409, '로그인 정보를 다시 확인한 뒤 작업을 실행하세요.', 'AUTH_SESSION_UNCONFIRMED');
  }
}

export async function confirmSession(state: SessionState, coordinator: SessionCoordinator | undefined,
                                     route: string, data: unknown, revision: string | undefined) {
  if (!coordinator || !['/me', '/auth/login', '/auth/signup'].includes(route)) return;
  if (!data || typeof data !== 'object' || !('id' in data) || !['number', 'string'].includes(typeof data.id)) {
    if (route === '/me') throw unavailable();
    return;
  }
  await assertSessionVersion(coordinator, revision);
  const principal = principalKey(data);
  if (state.principal !== principal) {
    state.principal = principal;
    state.writeScope = {};
  }
  state.trustedVersion = revision;
}

/** 화면 상태와 쓰기 초안이 귀속되는 주체. 표시명이나 일반 재조회 객체 변경은 포함하지 않는다. */
export function principalKey(data: unknown): string {
  if (!data || typeof data !== 'object' || !('id' in data)) return 'anonymous';
  const me = data as { id: unknown; role?: unknown; orgId?: unknown; org?: { id?: unknown } | null };
  const orgId = me.org?.id ?? me.orgId;
  return JSON.stringify([String(me.id), orgId == null ? null : String(orgId), me.role ?? null]);
}

export function clearConfirmedSession(state: SessionState) {
  state.trustedVersion = undefined;
  state.principal = undefined;
  state.writeScope = {};
}

export interface WriteContext { readonly scope: object | null }
export function captureWriteContext(state: SessionState): WriteContext {
  return { scope: state.principal ? state.writeScope : null };
}
export function assertWriteContext(state: SessionState, context?: WriteContext) {
  if (context && (context.scope === null || context.scope !== state.writeScope)) throw changedSession();
}

/** 긴 파일 전송·기존 동기 PDF 분석은 401 뒤 자동 재전송하지 않는다. */
export function requiresManualReplay(method: string, route: string, body: unknown) {
  return !['GET', 'HEAD', 'OPTIONS'].includes(method)
    && (body instanceof FormData || body instanceof Blob || /^\/uploads\/\d+\/screenings\/?$/.test(route));
}

export function requestLockOptions(method: string, route: string, body: unknown): SessionLockOptions | undefined {
  // 기존 동기 PDF 기한(최대 900초)과 파일 전송을 30초 인증 제한으로 끊지 않는다.
  return requiresManualReplay(method, route, body) ? { timeoutMs: 960_000 } : undefined;
}

export const manualReplayRequired = () => new ApiError(409,
  '로그인 상태를 확인했습니다. 파일 전송이나 분석 작업을 다시 실행하세요.', 'AUTH_RETRY_REQUIRED');
