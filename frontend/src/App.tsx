// 화면 주소(라우트). 로그인한 화면은 모두 Shell(왼쪽 메뉴 + 위쪽 바) 안에 그린다.

import type { ReactNode } from 'react';
import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import type { Role } from './lib/api';
import { useAuth } from './lib/auth';
import { HOME_PATH, needsOnboarding } from './lib/roles';
import { Shell } from './layout/Shell';
import { Login } from './pages/Login';
import { Blank } from './pages/Blank';
import { Welcome } from './pages/Welcome';
import { Legal } from './pages/Legal';
import { NotFound } from './pages/NotFound';
import { AnalysisPage } from './analysis/AnalysisPage';
import { ConflictNotice } from './components/ConflictNotice';

/**
 * 진단 · 액션 · 보고서 (기업 담당자 · 컨설턴트). 지도(/map)와 함께 지도 화면(AnalysisPage) 하나 안에서
 * 오른쪽 패널로 열린다. 고른 사업장 · 고객사는 ?site=&org= 로 넘긴다.
 */
const STEP_PAGES: { path: string; title: string; desc: string; children?: ReactNode }[] = [
  { path: 'diagnosis', title: '진단', desc: '사업장이 자연에 주는 영향과 위험을 진단합니다.' },
  { path: 'action', title: '액션', desc: '진단 결과에 맞는 대응 활동을 고릅니다.' },
  // 보고서 화면(#54)이 생기기 전에도 이해상충 고지는 늘 보이게 한다
  { path: 'report', title: '보고서', desc: '공시 기준에 맞춰 보고서를 만듭니다.', children: <ConflictNotice /> },
];

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/signup" element={<Login />} />
      {/* 약관 · 처리방침은 가입 전에도 읽어야 해서 로그인 없이 연다 */}
      <Route path="/terms" element={<Legal doc="terms" />} />
      <Route path="/privacy" element={<Legal doc="privacy" />} />
      <Route element={<RequireAuth />}>
        <Route path="/welcome" element={<Welcome />} />
        <Route element={<Shell />}>
          <Route index element={<HomeRedirect />} />

          <Route element={<RequireRole roles={['CORP', 'CONSULTANT']} />}>
            <Route element={<AnalysisPage />}>
              {/* 지도 단계의 패널은 AnalysisPage 가 직접 그린다 */}
              <Route path="map" element={null} />
              {STEP_PAGES.map(p => (
                <Route key={p.path} path={p.path} element={<Blank title={p.title} desc={p.desc}>{p.children}</Blank>} />
              ))}
            </Route>
          </Route>

          <Route element={<RequireRole roles={['CORP']} />}>
            <Route path="settings" element={<Blank title="사업장 · 공시 기준 설정" desc="사업장과 따를 공시 기준을 정합니다." />} />
          </Route>

          <Route element={<RequireRole roles={['CONSULTANT']} />}>
            <Route path="projects" element={<Blank title="고객 프로젝트" desc="고객사 대상지의 종 관측 기록을 관리합니다." />} />
            <Route path="review" element={<Blank title="근거 검토" desc="고객이 올린 근거 자료를 확인하고 승인합니다." />} />
          </Route>

          <Route element={<RequireRole roles={['ADMIN']} />}>
            <Route path="admin">
              <Route index element={<Navigate to="accounts" replace />} />
              <Route path="accounts" element={<Blank title="계정" desc="계정과 권한을 관리합니다." />} />
              <Route path="layers" element={<Blank title="지도 레이어" desc="지도에 보일 레이어를 관리합니다." />} />
              <Route path="tables" element={<Blank title="대조표" desc="진단에 쓰는 대조표와 가중치를 관리합니다." />} />
              <Route path="uploads" element={<Blank title="업로드 현황" desc="올라온 파일과 분석 상태를 확인합니다." />} />
              <Route path="frameworks" element={<Blank title="공시 기준" desc="공시 기준과 지표를 관리합니다." />} />
            </Route>
          </Route>

          <Route path="*" element={<NotFound />} />
        </Route>
      </Route>
    </Routes>
  );
}

/**
 * 로그인해야 보이는 화면. 로그인 전이면 로그인 화면으로 보내고, 로그인 뒤 돌아올 주소를 넘긴다.
 * 첫 설정 전인 기업 담당자는 어느 화면으로 오든 /welcome 으로 보낸다.
 */
function RequireAuth() {
  const { me, checked } = useAuth();
  const location = useLocation();
  if (!checked) return null;
  if (!me) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  if (needsOnboarding(me) && location.pathname !== '/welcome') return <Navigate to="/welcome" replace />;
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
