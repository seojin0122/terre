// 쿠키 인증 공통 통신. JSON·파일 업로드·다운로드가 같은 재발급 규칙을 사용한다.
export class ApiError extends Error {
  readonly status: number;
  readonly code?: string;
  readonly data?: unknown;
  constructor(status: number, message: string, code?: string, data?: unknown) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.data = data;
  }
}

function defaultMessage(status: number): string {
  if (status === 401) return '로그인이 필요합니다.';
  if (status === 403) return '이 기능을 사용할 권한이 없습니다.';
  if (status >= 500) return '요청을 처리하지 못했습니다. 잠시 후 다시 시도하세요.';
  return '요청을 처리하지 못했습니다. 요청 내용을 확인한 뒤 다시 시도하세요.';
}

async function errorOf(response: Response): Promise<ApiError> {
  const data = await response.json().catch(() => undefined);
  return new ApiError(response.status,
    typeof data?.message === 'string' ? data.message : defaultMessage(response.status),
    typeof data?.code === 'string' ? data.code : undefined, data);
}

const AUTH_ACTIONS = new Set(['/auth/login', '/auth/signup', '/auth/logout']);
const NO_REFRESH = new Set([...AUTH_ACTIONS, '/auth/refresh']);

type SessionChange = 'signed-in' | 'signed-out';
export interface SessionCoordinator {
  exclusive<T>(work: () => Promise<T>): Promise<T>;
  version(): string;
  changed(kind: SessionChange): void;
  subscribe(handler: (kind: SessionChange) => void): void;
}

/** HTTPS/localhost의 Web Locks로 탭 간 인증 변경을 직렬화한다. 저장하는 것은 토큰이 아닌 변경 번호뿐이다. */
function browserCoordinator(): SessionCoordinator | undefined {
  if (typeof window === 'undefined' || !navigator.locks) return undefined;
  const key = 'terre.auth.change';
  let localVersion = '';
  const read = () => {
    try { return window.localStorage.getItem(key) ?? ''; }
    catch { return localVersion; }
  };
  return {
    exclusive: work => navigator.locks.request('terre.auth.session', work),
    version: read,
    changed(kind) {
      localVersion = JSON.stringify({ version: crypto.randomUUID(), kind });
      try { window.localStorage.setItem(key, localVersion); } catch { /* 저장 제한 시에도 Web Lock은 유지한다. */ }
    },
    subscribe(handler) {
      window.addEventListener('storage', event => {
        if (event.key !== key || !event.newValue) return;
        if (event.newValue !== read()) return; // 더 최근 로그인·로그아웃 뒤에 도착한 옛 알림은 버린다.
        try {
          const kind = JSON.parse(event.newValue).kind;
          if (kind === 'signed-in' || kind === 'signed-out') handler(kind);
        } catch { /* 다른 형식의 저장값은 무시한다. */ }
      });
    },
  };
}

export function createHttpClient(fetcher: typeof fetch = (...args) => fetch(...args), coordinator = browserCoordinator()) {
  let onUnauthorized: (() => void) | null = null;
  let onSessionChange: ((kind: SessionChange) => void) | null = null;
  let refreshing: Promise<boolean> | null = null;
  let refreshedCount = 0;
  let sessionVersion = 0;
  let sessionChanging = false;
  let refreshAllowed = true;
  coordinator?.subscribe(kind => {
    sessionVersion += 1;
    refreshAllowed = kind === 'signed-in';
    // 이 탭이 직접 로그인·로그아웃 중이면 그 요청의 결과가 화면 상태를 정한다.
    if (!sessionChanging) onSessionChange?.(kind);
  });

  const exclusive = <T,>(work: () => Promise<T>) => coordinator ? coordinator.exclusive(work) : work();
  const sessionChanged = () => new ApiError(409, '로그인 상태가 변경되었습니다. 다시 시도하세요.', 'SESSION_CHANGED');

  async function send(method: string, path: string, body?: unknown): Promise<Response> {
    const form = body instanceof FormData;
    const bytes = body instanceof Blob;
    try {
      // 재발급 쿠키 Path=/api/v1/auth 를 유지한다. 업무 API만 리뉴얼 호환 경로를 쓴다.
      const base = path.startsWith('/auth/') ? '/api/v1' : '/api/v1/renewal';
      return await fetcher(`${base}${path}`, {
        method, credentials: 'same-origin',
        headers: bytes ? { 'Content-Type': 'application/octet-stream' } : body !== undefined && !form ? { 'Content-Type': 'application/json' } : undefined,
        body: form || bytes ? body : body !== undefined ? JSON.stringify(body) : undefined,
      });
    } catch {
      throw new ApiError(0, '서버 응답을 받지 못했습니다. 연결 상태를 확인한 뒤 다시 시도하세요.');
    }
  }

  function refreshSession(expectedVersion: string | undefined): Promise<boolean> {
    // 회전형 재발급 토큰은 중복 제출하면 폐기되므로 동시에 하나만 보낸다.
    refreshing ??= exclusive(async () => {
      if (coordinator) {
        if (coordinator.version() !== expectedVersion) throw sessionChanged();
        // 다른 탭이 기다리는 동안 쿠키를 바꿨으면 재발급 토큰을 다시 제출하지 않는다.
        const current = await send('GET', '/me');
        if (current.ok) { refreshedCount += 1; return true; }
        if (current.status !== 401) throw await errorOf(current);
      }
      const res = await send('POST', '/auth/refresh');
      if (res.ok) { refreshedCount += 1; return true; }
      if (res.status === 401 || res.status === 403) return false;
      // Redis·서버·통신 장애는 세션 만료로 오인해 로그아웃시키지 않는다.
      throw await errorOf(res);
    }).finally(() => { refreshing = null; });
    return refreshing;
  }

  async function response(method: string, path: string, body?: unknown): Promise<Response> {
    const route = path.split('?')[0];
    if (AUTH_ACTIONS.has(route)) {
      const previousAllowed = refreshAllowed;
      sessionVersion += 1;
      sessionChanging = true;
      // 재발급 응답이 로그아웃 뒤에 도착해 쿠키를 다시 만드는 것을 막는다.
      try {
        await refreshing?.catch(() => undefined);
        return await exclusive(async () => {
          const res = await send(method, path, body);
          if (!res.ok) throw await errorOf(res);
          refreshAllowed = route !== '/auth/logout';
          coordinator?.changed(refreshAllowed ? 'signed-in' : 'signed-out');
          return res;
        });
      } catch (e) {
        refreshAllowed = previousAllowed;
        throw e;
      } finally { sessionChanging = false; }
    }

    const seenRefresh = refreshedCount;
    const seenSession = sessionVersion;
    const seenSharedSession = coordinator?.version();
    let res = await send(method, path, body);
    if (coordinator && coordinator.version() !== seenSharedSession) throw sessionChanged();
    if (res.status === 401 && !NO_REFRESH.has(route) && !sessionChanging && refreshAllowed && seenSession === sessionVersion) {
      // 오래 걸린 이전 요청의 401이면 이미 갱신된 쿠키로만 재시도한다.
      const ready = refreshedCount !== seenRefresh || await refreshSession(seenSharedSession);
      if (coordinator && coordinator.version() !== seenSharedSession) throw sessionChanged();
      if (ready && !sessionChanging && seenSession === sessionVersion) res = await send(method, path, body);
    }
    if (coordinator && coordinator.version() !== seenSharedSession) throw sessionChanged();
    if (res.ok) return res;
    if (res.status === 401 && !sessionChanging && seenSession === sessionVersion) {
      refreshAllowed = false;
      onUnauthorized?.();
    }
    throw await errorOf(res);
  }

  return {
    setUnauthorizedHandler(fn: (() => void) | null) { onUnauthorized = fn; },
    setSessionChangeHandler(fn: ((kind: SessionChange) => void) | null) { onSessionChange = fn; },
    async request<T>(method: string, path: string, body?: unknown): Promise<T> {
      const res = await response(method, path, body);
      if (res.status === 204) return undefined as T;
      const text = await res.text();
      if (!text) return undefined as T;
      try { return JSON.parse(text) as T; }
      catch { throw new ApiError(res.status, '서버 응답을 읽지 못했습니다. 잠시 후 다시 시도하세요.'); }
    },
    async file(path: string) {
      const res = await response('GET', path);
      return { blob: await res.blob(), disposition: res.headers.get('Content-Disposition') };
    },
  };
}
