import { createRoot } from 'react-dom/client';
import { createBrowserRouter, RouterProvider } from 'react-router';
import { RenewalApp } from './renewal/RenewalApp';

// 화면 구조(App 의 Routes)는 그대로 두고 데이터 라우터로 감싼다.
// 저장하지 않은 입력이 있을 때 앱 안의 모든 이동(메뉴 · 본문 링크 · 뒤로/앞으로)을 한곳에서 막으려면 데이터 라우터의 useBlocker 가 필요하다
const router = createBrowserRouter([{ path: '*', element: <RenewalApp /> }]);

createRoot(document.getElementById('root')!).render(<RouterProvider router={router} />);
