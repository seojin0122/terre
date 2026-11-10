import { useEffect } from 'react';
import { App } from './App';
import { AuthProvider, useAuth } from './lib/auth';
import { UIProvider } from './lib/ui';
import { ErrorBoundary } from './components/ErrorBoundary';
import { setUnauthorizedHandler } from '../lib/api';
import './styles/base.css';
import './styles/app.css';
import './styles/service.css';
import './styles/remodel.css';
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

export function RenewalApp() {
  return <ErrorBoundary><AuthProvider><UIProvider>
    <LegacySessionBridge /><App />
  </UIProvider></AuthProvider></ErrorBoundary>;
}
