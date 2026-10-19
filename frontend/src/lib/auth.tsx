// 로그인 상태. 모든 화면이 useAuth() 로 내 정보(me)와 로그인 · 로그아웃을 꺼내 쓴다.
// 토큰은 HttpOnly 쿠키라 여기서는 "누가 로그인했나"(me)만 기억한다.

import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router';
import { authApi, setUnauthorizedHandler, type Me, type OnboardingRequest, type SignupRequest } from './api';

interface Auth {
  /** 로그인한 사람. 로그인 전이면 null */
  me: Me | null;
  /** 처음 로그인 상태 확인(GET /me)이 끝났는지. 끝나기 전에는 화면을 그리지 않는다 */
  checked: boolean;
  login: (email: string, password: string) => Promise<Me>;
  /** 가입하면 바로 로그인된다 */
  signup: (req: SignupRequest) => Promise<Me>;
  /** 첫 설정 저장 · 건너뛰기 */
  saveOnboarding: (req: OnboardingRequest) => Promise<Me>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<Auth | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const navigate = useNavigate();
  const [me, setMe] = useState<Me | null>(null);
  const [checked, setChecked] = useState(false);

  useEffect(() => {
    // 어떤 API 든 401 이 오면 로그인 상태를 비운다 → RequireAuth 가 로그인 화면으로 보낸다
    setUnauthorizedHandler(() => setMe(null));
    authApi
      .me()
      .then(setMe)
      .catch(() => setMe(null))
      .finally(() => setChecked(true));
    return () => setUnauthorizedHandler(null);
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const m = await authApi.login({ email, password });
    setMe(m);
    return m;
  }, []);

  const signup = useCallback(async (req: SignupRequest) => {
    const m = await authApi.signup(req);
    setMe(m);
    return m;
  }, []);

  const saveOnboarding = useCallback(async (req: OnboardingRequest) => {
    const m = await authApi.saveOnboarding(req);
    setMe(m);
    return m;
  }, []);

  const logout = useCallback(async () => {
    // 서버가 실패해도 화면에서는 로그아웃한다
    await authApi.logout().catch(() => undefined);
    setMe(null);
    navigate('/login', { replace: true });
  }, [navigate]);

  const value = useMemo(
    () => ({ me, checked, login, signup, saveOnboarding, logout }),
    [me, checked, login, signup, saveOnboarding, logout],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth 는 AuthProvider 안에서만 쓸 수 있어요');
  return auth;
}
