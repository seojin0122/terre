import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import './styles/base.css';
import './styles/app.css';
import './styles/service.css';
import './styles/remodel.css';
import { App } from './App';
import { AuthProvider } from './lib/auth';
import { UIProvider } from './lib/ui';
import { ErrorBoundary } from './components/ErrorBoundary';

// StrictMode 는 쓰지 않는다: 개발 모드에서 효과를 두 번 돌리며 지도(MapLibre)를 지웠다 다시 만들면 워커가 멈추는 문제가 있어서
createRoot(document.getElementById('root')!).render(
  <ErrorBoundary>
  <BrowserRouter>
    <AuthProvider>
      <UIProvider>
        <App />
      </UIProvider>
    </AuthProvider>
  </BrowserRouter>
  </ErrorBoundary>,
);
