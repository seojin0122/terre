// 쿠키 인증 공통 통신. JSON·파일 업로드·다운로드가 같은 재발급 규칙을 사용한다.
import { ApiError } from '../../lib/httpError';
import { assertSessionVersion, assertWriteContext, browserCoordinator, captureWriteContext, clearConfirmedSession,
  confirmSession, manualReplayRequired, requireSessionBinding, requestLockOptions, requiresManualReplay,
  sessionState, type SessionChange, type SessionLockOptions, type WriteContext } from '../../lib/authSession';
export { ApiError } from '../../lib/httpError';
export type { SessionCoordinator } from '../../lib/authSession';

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

export function createHttpClient(fetcher: typeof fetch = (...args) => fetch(...args), coordinator = browserCoordinator()) {
  let onUnauthorized: (() => void) | null = null;
  let onSessionChange: ((kind: SessionChange) => void) | null = null;
  const session = sessionState(coordinator);
  const revisions = new WeakMap<Response, string | undefined>();

  const exclusive = <T,>(work: (signal?: AbortSignal) => Promise<T>, options?: SessionLockOptions) => coordinator ? coordinator.exclusive(work, options) : work();
  const sessionChanged = () => new ApiError(409, '로그인 상태가 변경되었습니다. 다시 시도하세요.', 'SESSION_CHANGED');

  async function send(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<Response> {
    const form = body instanceof FormData;
    const bytes = body instanceof Blob;
    try {
      // 재발급 쿠키 Path=/api/v1/auth 를 유지한다. 업무 API만 리뉴얼 호환 경로를 쓴다.
      const base = path.startsWith('/auth/') ? '/api/v1' : '/api/v1/renewal';
      return await fetcher(`${base}${path}`, {
        method, credentials: 'same-origin', signal,
        headers: bytes ? { 'Content-Type': 'application/octet-stream' } : body !== undefined && !form ? { 'Content-Type': 'application/json' } : undefined,
        body: form || bytes ? body : body !== undefined ? JSON.stringify(body) : undefined,
      });
    } catch {
      throw new ApiError(0, '서버 응답을 받지 못했습니다. 연결 상태를 확인한 뒤 다시 시도하세요.');
    }
  }

  function refreshSession(expectedVersion: string | undefined, signal?: AbortSignal): Promise<boolean> {
    // 회전형 재발급 토큰은 중복 제출하면 폐기되므로 동시에 하나만 보낸다.
    session.refreshing ??= (async () => {
      if (coordinator) {
        await assertSessionVersion(coordinator, expectedVersion);
        // 다른 탭이 기다리는 동안 쿠키를 바꿨으면 재발급 토큰을 다시 제출하지 않는다.
        const current = await send('GET', '/me', undefined, signal);
        if (current.ok) { session.refreshedCount += 1; return true; }
        if (current.status !== 401) throw await errorOf(current);
      }
      const res = await send('POST', '/auth/refresh', undefined, signal);
      if (res.ok) { session.refreshedCount += 1; return true; }
      if (res.status === 401 || res.status === 403) return false;
      // Redis·서버·통신 장애는 세션 만료로 오인해 로그아웃시키지 않는다.
      throw await errorOf(res);
    })().finally(() => { session.refreshing = null; });
    return session.refreshing;
  }

  async function response(method: string, path: string, body?: unknown, context?: WriteContext): Promise<Response> {
    const route = path.split('?')[0];
    const guardDraft = () => { if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) assertWriteContext(session, context); };
    guardDraft();
    if (AUTH_ACTIONS.has(route)) {
      const previousAllowed = session.refreshAllowed;
      const previousTrusted = session.trustedVersion;
      session.version += 1;
      session.changing += 1;
      // 재발급 응답이 로그아웃 뒤에 도착해 쿠키를 다시 만드는 것을 막는다.
      try {
        await session.refreshing?.catch(() => undefined);
        return await exclusive(async signal => {
          let restoreTrusted = false;
          if (coordinator && previousTrusted !== undefined) {
            try { restoreTrusted = previousTrusted === await coordinator.version(); }
            catch (error) {
              if (!(error instanceof ApiError && error.code === 'SESSION_CHANGED')) throw error;
            }
          }
          await coordinator?.beginChange?.();
          const res = await send(method, path, body, signal);
          if (!res.ok) {
            await coordinator?.cancelChange?.(previousAllowed ? 'signed-in' : 'signed-out');
            if (restoreTrusted) session.trustedVersion = await coordinator?.version();
            throw await errorOf(res);
          }
          session.refreshAllowed = route !== '/auth/logout';
          await coordinator?.changed(session.refreshAllowed ? 'signed-in' : 'signed-out');
          if (!session.refreshAllowed) clearConfirmedSession(session);
          revisions.set(res, await coordinator?.version());
          return res;
        });
      } catch (e) {
        session.refreshAllowed = previousAllowed;
        throw e;
      } finally { session.changing -= 1; }
    }

    const seenRefresh = session.refreshedCount;
    const seenSession = session.version;
    const seenSharedSession = await coordinator?.version();
    guardDraft();
    requireSessionBinding(session, coordinator, method, route, seenSharedSession);
    const guardedWrite = !['GET', 'HEAD', 'OPTIONS'].includes(method);
    let res = guardedWrite ? await exclusive(async signal => {
      guardDraft();
      await assertSessionVersion(coordinator, seenSharedSession);
      requireSessionBinding(session, coordinator, method, route, seenSharedSession);
      guardDraft();
      return send(method, path, body, signal);
    }, requestLockOptions(method, route, body)) : await send(method, path, body);
    await assertSessionVersion(coordinator, seenSharedSession);
    if (res.status === 401 && !NO_REFRESH.has(route) && !session.changing && session.refreshAllowed && seenSession === session.version) {
      const restore = async (signal?: AbortSignal) => {
        guardDraft();
        await assertSessionVersion(coordinator, seenSharedSession);
        requireSessionBinding(session, coordinator, method, route, seenSharedSession);
        if (session.changing || seenSession !== session.version) throw sessionChanged();
        guardDraft();
        const ready = session.refreshedCount !== seenRefresh || await refreshSession(seenSharedSession, signal);
        await assertSessionVersion(coordinator, seenSharedSession);
        if (session.changing || seenSession !== session.version) throw sessionChanged();
        guardDraft();
        return ready;
      };
      if (['GET', 'HEAD', 'OPTIONS'].includes(method)) {
        // 긴 읽기 응답 동안 인증 잠금을 붙잡지 않는다. 응답 후에도 변경 번호를 다시 확인한다.
        if (await exclusive(restore)) res = await send(method, path, body);
      } else {
        // 공유 버전 확인과 실제 쓰기 재전송 사이에 다른 계정 로그인이 끼어들지 못한다.
        res = await exclusive(async signal => {
          if (!await restore(signal)) return res;
          if (requiresManualReplay(method, route, body)) throw manualReplayRequired();
          guardDraft();
          return send(method, path, body, signal);
        });
      }
    }
    await assertSessionVersion(coordinator, seenSharedSession);
    guardDraft();
    if (res.ok) { revisions.set(res, seenSharedSession); return res; }
    if (res.status === 401 && !session.changing && seenSession === session.version) {
      session.refreshAllowed = false;
      onUnauthorized?.();
    }
    throw await errorOf(res);
  }

  return {
    captureWriteContext() { return captureWriteContext(session); },
    assertWriteContext(context: WriteContext) { assertWriteContext(session, context); },
    setUnauthorizedHandler(fn: (() => void) | null) { onUnauthorized = fn; },
    setSessionChangeHandler(fn: ((kind: SessionChange) => void) | null) {
      if (onSessionChange) session.changeHandlers.delete(onSessionChange);
      onSessionChange = fn;
      if (fn) session.changeHandlers.add(fn);
    },
    async request<T>(method: string, path: string, body?: unknown, context?: WriteContext): Promise<T> {
      const res = await response(method, path, body, context);
      if (res.status === 204) return undefined as T;
      const text = await res.text();
      if (!text) return undefined as T;
      try {
        const data = JSON.parse(text) as T;
        await confirmSession(session, coordinator, path.split('?')[0], data, revisions.get(res));
        if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) assertWriteContext(session, context);
        return data;
      }
      catch (error) {
        if (error instanceof ApiError) throw error;
        throw new ApiError(res.status, '서버 응답을 읽지 못했습니다. 잠시 후 다시 시도하세요.');
      }
    },
    async file(path: string) {
      const res = await response('GET', path);
      return { blob: await res.blob(), disposition: res.headers.get('Content-Disposition') };
    },
  };
}
