import { ApiError } from './httpError';

export type SessionChange = 'signed-in' | 'signed-out';
export interface SessionCoordinator {
  exclusive<T>(work: (signal?: AbortSignal) => Promise<T>): Promise<T>;
  version(): string;
  changed(kind: SessionChange): void;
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
  return async <T>(work: (signal?: AbortSignal) => Promise<T>): Promise<T> => {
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
      // 대기까지 포함해 상한을 둔다. 시간 초과 때 다른 작업의 잠금을 빼앗지 않는다.
      const timer = setTimeout(() => {
        aborter.abort();
        try { tx.abort(); } catch { /* 이미 끝난 transaction */ }
        complete(unavailable());
      }, 30_000);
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

let browserSession: SessionCoordinator | undefined;
let changeSequence = 0;
export function browserCoordinator(): SessionCoordinator | undefined {
  if (typeof window === 'undefined') return undefined;
  if (browserSession) return browserSession;
  const key = 'terre.auth.change';
  let localVersion = '';
  const read = () => {
    try { return window.localStorage.getItem(key) ?? ''; }
    catch { return localVersion; }
  };
  let factory: IDBFactory | undefined;
  try { factory = window.indexedDB; } catch { /* 저장소가 막혔으면 잠금을 거절하고 중복 전송하지 않는다. */ }
  const indexedExclusive = createIndexedDbMutex(factory);
  browserSession = {
    exclusive: work => navigator.locks
      ? navigator.locks.request('terre.auth.session', () => work())
      : indexedExclusive(work),
    version: read,
    changed(kind) {
      // HTTP에서는 randomUUID가 없을 수 있다. 토큰이 아닌 변경 알림 식별자만 만든다.
      localVersion = JSON.stringify({ version: `${Date.now()}:${++changeSequence}:${Math.random()}`, kind });
      try { window.localStorage.setItem(key, localVersion); } catch { /* 잠금과 탭 내부 상태는 유지한다. */ }
    },
    subscribe(handler) {
      window.addEventListener('storage', event => {
        if (event.key !== key || !event.newValue || event.newValue !== read()) return;
        try {
          const kind = JSON.parse(event.newValue).kind;
          if (kind === 'signed-in' || kind === 'signed-out') handler(kind);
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
  changeHandlers: Set<(kind: SessionChange) => void>;
}
const sessions = new WeakMap<SessionCoordinator, SessionState>();
const initial = (): SessionState => ({ refreshing: null, refreshedCount: 0, version: 0, changing: 0,
  refreshAllowed: true, changeHandlers: new Set() });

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
    if (!state.changing) state.changeHandlers.forEach(handler => handler(kind));
  });
  return state;
}
