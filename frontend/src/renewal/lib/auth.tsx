// 로그인 상태: 내 정보(me)와 로그인·로그아웃. 모든 화면이 useAuth() 로 꺼내 쓴다.

import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { clearViewState } from './viewState';
import { api, ApiError, setUnauthorizedHandler, setSessionChangeHandler, type Me } from './api';

/** 로그인한 뒤 첫 화면: 기업 담당자는 홈(내 정보 · 진행 단계), 컨설턴트는 지도(현황), 시스템 관리자는 첫 관리 메뉴 */
export const homeOf = (role: string | undefined) => (role === 'ADMIN' ? '/admin/users' : role === 'CORP' ? '/home' : '/map');

/** 가입 직후 첫 설정 → 승인 대기 → 역할별 업무 화면. */
export const entryOf = (me: Me) => me.role === 'CORP' && !me.onboarded ? '/welcome'
  : me.status === 'PENDING' ? '/pending' : homeOf(me.role);

interface Auth {
  me: Me | null;
  checked: boolean;
  login: (email: string, password: string) => Promise<Me>;
  logout: () => Promise<void>;
  refresh: () => Promise<Me | null>;
  setMe: (m: Me | null) => void;
}

const Ctx = createContext<Auth | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [checked, setChecked] = useState(false);
  const [checking, setChecking] = useState(true);
  const [connectionError, setConnectionError] = useState<string | null>(null);
  const refresh = useCallback(() => api.get<Me>('/me')
    .then(m => {
      setMe(m);
      setConnectionError(null);
      return m;
    }).catch(e => {
      if (e instanceof ApiError && (e.status === 401 || e.status === 403)) {
        setMe(null);
        setConnectionError(null);
      } else if (!(e instanceof ApiError && e.code === 'SESSION_CHANGED')) {
        setConnectionError(e instanceof Error ? e.message : '서버에 연결하지 못했습니다. 잠시 뒤에 다시 시도해 주세요.');
      }
      return null;
    }).finally(() => {
      setChecked(true);
      setChecking(false);
    }), []);
  useEffect(() => {
    setUnauthorizedHandler(() => { setMe(null); setConnectionError(null); });
    setSessionChangeHandler(kind => {
      if (kind === 'signed-out') { setMe(null); setConnectionError(null); }
      else refresh();
    });
    refresh();
    return () => { setUnauthorizedHandler(null); setSessionChangeHandler(null); };
  }, [refresh]);
  const login = async (email: string, password: string) => {
    await api.post('/auth/login', { email, password });
    const m = await api.get<Me>('/me');
    setMe(m);
    setConnectionError(null);
    return m;
  };
  const logout = async () => {
    await api.post('/auth/logout');
    clearViewState();
    setMe(null);
    setConnectionError(null);
  };
  return <Ctx.Provider value={{ me, checked, login, logout, refresh, setMe }}>
    {!me && connectionError ? <main className="auth-main" style={{ minHeight: '100vh' }}>
      <section className="auth-card" role="alert">
        <h3>연결을 확인하지 못했습니다</h3>
        <p className="s">{connectionError}</p>
        <button className="primary" disabled={checking} onClick={() => { setChecking(true); void refresh(); }}>
          {checking ? '확인 중…' : '다시 확인'}
        </button>
      </section>
    </main> : children}
  </Ctx.Provider>;
}

export function useAuth() {
  const a = useContext(Ctx);
  if (!a) throw new Error('AuthProvider 안에서만 쓸 수 있습니다');
  return a;
}
