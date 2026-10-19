// 화면 주소(라우트). 로그인한 화면은 모두 Shell(왼쪽 메뉴 + 위쪽 바) 안에 그린다.

import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import type { Role } from './lib/api';
import { useAuth } from './lib/auth';
import { HOME_PATH } from './lib/roles';
import { Shell } from './layout/Shell';
import { Login } from './pages/Login';
import { Blank } from './pages/Blank';
import { Projects } from './pages/Projects';
import { NotFound } from './pages/NotFound';

/** 지도 · 진단 · 액션 · 보고서. 기업 담당자는 /map, 컨설턴트는 /projects/:projectId/map 처럼 쓴다 */
const STEP_PAGES = [
  { path: 'map', title: '지도', desc: '사업장 주변의 보호지역과 생물종을 지도에서 살펴봐요.' },
  { path: 'diagnosis', title: '진단', desc: '사업장이 자연에 주는 영향과 위험을 진단해요.' },
  { path: 'actions', title: '액션', desc: '진단 결과에 맞는 대응 활동을 골라요.' },
  { path: 'report', title: '보고서', desc: '공시 기준에 맞춰 보고서를 만들어요.' },
];

const stepRoutes = STEP_PAGES.map(p => <Route key={p.path} path={p.path} element={<Blank title={p.title} desc={p.desc} />} />);

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route element={<RequireAuth />}>
        <Route element={<Shell />}>
          <Route index element={<HomeRedirect />} />

          <Route element={<RequireRole roles={['CORP']} />}>
            {stepRoutes}
            <Route path="settings" element={<Blank title="사업장 · 공시 기준 설정" desc="사업장과 따를 공시 기준을 정해요." />} />
          </Route>

          <Route element={<RequireRole roles={['CONSULTANT']} />}>
            <Route path="projects" element={<Projects />} />
            <Route path="projects/:projectId">
              <Route index element={<Navigate to="map" replace />} />
              {stepRoutes}
            </Route>
            <Route path="review" element={<Blank title="근거 검토" desc="고객이 올린 근거 자료를 확인하고 승인해요." />} />
          </Route>

          <Route element={<RequireRole roles={['ADMIN']} />}>
            <Route path="admin">
              <Route index element={<Navigate to="accounts" replace />} />
              <Route path="accounts" element={<Blank title="계정" desc="가입 신청을 승인하고 계정을 관리해요." />} />
              <Route path="layers" element={<Blank title="지도 레이어" desc="지도에 보일 레이어를 관리해요." />} />
              <Route path="tables" element={<Blank title="대조표" desc="진단에 쓰는 대조표와 가중치를 관리해요." />} />
              <Route path="uploads" element={<Blank title="업로드 현황" desc="올라온 파일과 분석 상태를 확인해요." />} />
              <Route path="frameworks" element={<Blank title="공시 기준" desc="공시 기준과 지표를 관리해요." />} />
            </Route>
          </Route>

          <Route path="*" element={<NotFound />} />
        </Route>
      </Route>
    </Routes>
  );
}

/** 로그인해야 보이는 화면. 로그인 전이면 로그인 화면으로 보내고, 로그인 뒤 돌아올 주소를 넘긴다 */
function RequireAuth() {
  const { me, checked } = useAuth();
  const location = useLocation();
  if (!checked) return null;
  if (!me) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  return <Outlet />;
}

/** 역할이 맞지 않으면 그 역할의 첫 화면으로 보낸다 */
function RequireRole({ roles }: { roles: Role[] }) {
  const { me } = useAuth();
  if (!me) return null;
  if (!roles.includes(me.role)) return <Navigate to={HOME_PATH[me.role]} replace />;
  return <Outlet />;
}

function HomeRedirect() {
  const { me } = useAuth();
  return me ? <Navigate to={HOME_PATH[me.role]} replace /> : null;
}
