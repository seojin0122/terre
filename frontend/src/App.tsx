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
import { Diagnosis } from './pages/Diagnosis';
import { Action } from './pages/Action';
import { Report } from './pages/Report';
import { Projects, ProjectsDenied } from './pages/Projects';
import { ProjectDetailPage } from './pages/ProjectDetail';
import { AdminIsic5Mappings } from './pages/AdminIsic5Mappings';
import { AdminUploads } from './pages/AdminUploads';
import { AdminFrameworks } from './pages/AdminFrameworks';
import { AdminServiceSettings } from './pages/AdminServiceSettings';

/**
 * 진단 · 액션 · 보고서 (기업 담당자 · 컨설턴트). 지도(/map)와 함께 지도 화면(AnalysisPage) 하나 안에서
 * 오른쪽 패널로 열린다. 고른 사업장 · 고객사는 ?site=&org= 로 넘긴다.
 */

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
              <Route path="action" element={<Action />} />
              <Route path="diagnosis" element={<Diagnosis />} />
              <Route path="report" element={<Report />} />
            </Route>
          </Route>

          <Route element={<RequireRole roles={['CORP']} />}>
            <Route path="settings" element={<Blank title="사업장 · 공시 기준 설정" desc="사업장과 따를 공시 기준을 정합니다." />} />
          </Route>

          {/* 고객 프로젝트(#67): 컨설턴트 · 관리자. 기업 담당자가 주소로 들어오면 첫 화면으로 보내지 않고 접근 거절을 보인다 */}
          <Route element={<RequireRole roles={['CONSULTANT', 'ADMIN']} denied={<ProjectsDenied />} />}>
            <Route path="projects" element={<Projects />} />
            <Route path="projects/:id" element={<ProjectDetailPage />} />
          </Route>

          <Route element={<RequireRole roles={['CONSULTANT']} />}>
            <Route path="review" element={<Blank title="근거 검토" desc="고객이 올린 근거 자료를 확인하고 승인합니다." />} />
          </Route>

          <Route element={<RequireRole roles={['ADMIN']} />}>
            <Route path="admin">
              <Route index element={<Navigate to="accounts" replace />} />
              <Route path="accounts" element={<Blank title="계정" desc="계정과 권한을 관리합니다." />} />
              <Route path="layers" element={<Blank title="지도 레이어" desc="지도에 보일 레이어를 관리합니다." />} />
              <Route path="tables" element={<Blank title="대조표" desc="진단에 쓰는 대조표와 가중치를 관리합니다." />} />
              {/* ISIC5 연계 파일(#128). 압력 대조표 · 공시 기준과 따로 둔다 */}
              <Route path="isic5" element={<AdminIsic5Mappings />} />
              {/* PDF 분석 검토(#158): 관리자는 보고서 경로 대신 이 화면에서 업로드 번호로 연다 */}
              <Route path="uploads" element={<AdminUploads />} />
              <Route path="frameworks" element={<AdminFrameworks />} />
              {/* 무료 열람 범위 · 역할별 종 정보 표시 항목(#98) */}
              <Route path="settings" element={<AdminServiceSettings />} />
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

/** 역할이 맞지 않으면 그 역할의 첫 화면으로 보낸다. denied 를 주면 보내지 않고 그 화면(접근 거절)을 보인다 */
function RequireRole({ roles, denied }: { roles: Role[]; denied?: ReactNode }) {
  const { me } = useAuth();
  if (!me) return null;
  if (!roles.includes(me.role)) return denied ?? <Navigate to={HOME_PATH[me.role]} replace />;
  return <Outlet />;
}

function HomeRedirect() {
  const { me } = useAuth();
  return me ? <Navigate to={HOME_PATH[me.role]} replace /> : null;
}
