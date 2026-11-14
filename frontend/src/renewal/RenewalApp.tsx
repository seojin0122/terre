import { useEffect } from 'react';
import './styles/base.css';
import './styles/app.css';
import './styles/service.css';
import './styles/remodel.css';
import { App } from './App';
import { AuthProvider, useAuth } from './lib/auth';
import { UIProvider } from './lib/ui';
import { ErrorBoundary } from './components/ErrorBoundary';
import { NavigationGuard } from './components/NavigationGuard';
import { setUnauthorizedHandler } from '../lib/api';
import { principalKey } from '../lib/authSession';
import './styles/legacy-admin.css';

// 기존 관리자 화면도 같은 쿠키 세션을 쓴다. 세션이 끝나면 리뉴얼의 로그인 상태를 함께 비운다.
function LegacySessionBridge() {
  const { setMe } = useAuth();
  useEffect(() => {
    setUnauthorizedHandler(() => setMe(null));
    return () => setUnauthorizedHandler(null);
  }, [setMe]);
  return null;
}

function SessionWorkspace() {
  const { me } = useAuth();
  // 같은 계정의 토큰 갱신은 입력을 유지하고, 주체·기업·역할 변경은 초안과 열린 창을 폐기한다.
  return <UIProvider key={principalKey(me)}>
    <LegacySessionBridge /><App /><NavigationGuard />
  </UIProvider>;
}

export function RenewalApp() {
  return <ErrorBoundary><AuthProvider><SessionWorkspace /></AuthProvider></ErrorBoundary>;
}
