// 화면 주소(라우트). 모든 화면은 왼쪽 메뉴 틀(Shell) 안에 있다. 메뉴는 기능명세 4행(역할별 좌측 메뉴)을 따른다.

import { lazy, Suspense, useEffect } from 'react';
import { matchPath, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';
import { homeOf, useAuth } from './lib/auth';
import { Shell } from './layout/Shell';
import { Login } from './pages/Login';
import { PendingApproval, Welcome } from './pages/Welcome';
import { Diagnosis } from './pages/Diagnosis';
import { Action } from './pages/Action';
import { Report } from './pages/Report';
import { InPanel } from './lib/panel';
import { ProjectDetailPage, Projects } from './pages/Projects';
import { AdminUsers } from './pages/admin/Users';
import { AdminCustomers } from './pages/admin/Customers';
import { Monitoring, MonitoringReport } from './pages/Monitoring';
import { Review } from './pages/Review';
import { AdminLayers } from './pages/admin/Layers';
import { AdminReference } from './pages/admin/Reference';
import { AdminMaterials } from './pages/admin/Materials';
import { MaterialPage, SiteMaterials } from './pages/SiteMaterials';
import { AdminTables } from './pages/admin/Tables';
import { AdminUploads } from './pages/admin/Uploads';
import { AdminSettings } from './pages/admin/Settings';
import { NotFound, Privacy, Terms } from './pages/Legal';
import { Home as HomePage } from './pages/Home';
import { DocAnalysis } from './pages/DocAnalysis';
import { EvidenceFilePage } from './pages/EvidenceFile';

// 지도 라이브러리(MapLibre)는 지도 위 단계 화면에서만 써서, 그 화면에 들어갈 때 따로 받는다
const MapPage = lazy(() => import('./analysis/AnalysisPage').then(m => ({ default: m.AnalysisPage })));
const LegacyIsic5 = lazy(() => import('../pages/AdminIsic5Mappings').then(m => ({ default: m.AdminIsic5Mappings })));
const LegacyFrameworks = lazy(() => import('../pages/AdminFrameworks').then(m => ({ default: m.AdminFrameworks })));
const LegacyServiceSettings = lazy(() => import('../pages/AdminServiceSettings').then(m => ({ default: m.AdminServiceSettings })));

export function App() {
  return (
    <Suspense fallback={null}>
    <PageTitle />
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/signup" element={<Login signup />} />
      <Route path="/terms" element={<Terms />} />
      <Route path="/privacy" element={<Privacy />} />
      <Route element={<Guard />}>
        <Route path="/welcome" element={<Welcome />} />
        <Route path="/pending" element={<PendingApproval />} />
        <Route element={<Shell />}>
          <Route index element={<Home />} />
          <Route path="/home" element={<Staff allow={['CORP']}><HomePage /></Staff>} />
          {/* 지도 위 단계 화면: 지도는 그대로 두고 패널만 바뀐다(01 지도 · 02 진단 · 03 액션 · 04 보고서) */}
          <Route element={<Staff allow={['CORP', 'CONSULTANT', 'ADMIN']}><MapPage /></Staff>}>
            <Route path="/map" element={null} />
            <Route path="/diagnosis" element={<InPanel><Diagnosis /></InPanel>} />
            <Route path="/action" element={<InPanel><Action /></InPanel>} />
            <Route path="/report" element={<InPanel><Report /></InPanel>} />
          </Route>
          <Route path="/materials" element={<Staff allow={['CORP']}><SiteMaterials /></Staff>} />
          <Route path="/materials/:id" element={<Staff allow={['CORP']}><MaterialPage /></Staff>} />
          <Route path="/evidence/files/:id" element={<Staff allow={['CORP']}><EvidenceFilePage /></Staff>} />
          <Route path="/materials/legacy/:id" element={<Staff allow={['CORP', 'ADMIN']}><EvidenceFilePage /></Staff>} />
          <Route path="/analyses/:id" element={<Staff allow={['CORP', 'ADMIN']}><DocAnalysis /></Staff>} />
          <Route path="/projects" element={<Staff allow={['CONSULTANT', 'ADMIN']}><Projects /></Staff>} />
          <Route path="/projects/:id" element={<Staff allow={['CONSULTANT', 'ADMIN']}><ProjectDetailPage /></Staff>} />
          <Route path="/monitoring" element={<Staff allow={['CONSULTANT', 'ADMIN']}><Monitoring /></Staff>} />
          <Route path="/monitoring/report" element={<Staff allow={['CONSULTANT', 'ADMIN']}><MonitoringReport /></Staff>} />
          <Route path="/review" element={<Staff allow={['CONSULTANT', 'ADMIN']}><Review /></Staff>} />
          <Route path="/admin/customers" element={<Staff allow={['ADMIN']}><AdminCustomers /></Staff>} />
          <Route path="/admin/users" element={<Staff allow={['ADMIN']}><AdminUsers /></Staff>} />
          <Route path="/admin/layers" element={<Staff allow={['ADMIN']}><AdminLayers /></Staff>} />
          <Route path="/admin/reference" element={<Staff allow={['ADMIN']}><AdminReference /></Staff>} />
          <Route path="/admin/materials" element={<Staff allow={['ADMIN']}><AdminMaterials /></Staff>} />
          <Route path="/admin/tables" element={<Staff allow={['ADMIN']}><AdminTables /></Staff>} />
          <Route path="/admin/uploads" element={<Staff allow={['ADMIN']}><AdminUploads /></Staff>} />
          <Route path="/admin/settings" element={<Staff allow={['ADMIN']}><div className="page legacy-admin"><LegacyServiceSettings /></div></Staff>} />
          <Route path="/admin/service-settings" element={<Navigate to="/admin/settings" replace />} />
          <Route path="/admin/preferences" element={<Staff allow={['ADMIN']}><AdminSettings /></Staff>} />
          <Route path="/admin/isic5" element={<Staff allow={['ADMIN']}><div className="page legacy-admin"><LegacyIsic5 /></div></Staff>} />
          <Route path="/admin/frameworks" element={<Staff allow={['ADMIN']}><div className="page legacy-admin"><LegacyFrameworks /></div></Staff>} />
          <Route path="/admin/accounts" element={<Navigate to="/admin/users" replace />} />
        </Route>
      </Route>
      <Route path="*" element={<NotFound />} />
    </Routes>
    </Suspense>
  );
}

/** 브라우저 탭 제목: "지도(현황) · Terre" */
const TITLES: [string, string][] = [
  ['/login', '로그인'], ['/signup', '회원가입'], ['/welcome', '첫 설정'], ['/terms', '이용약관'], ['/privacy', '개인정보 처리방침'],
  ['/pending', '가입 승인 대기'], ['/home', '홈'],
  ['/map', '지도(현황)'], ['/diagnosis', '진단'], ['/action', '액션'], ['/report', '보고서'], ['/materials', '사업장 문서'], ['/materials/:id', '사업장 문서'], ['/evidence/files/:id', '근거 첨부 문서'], ['/materials/legacy/:id', '근거 첨부 문서'], ['/analyses/:id', 'AI 근거 찾기'], ['/admin/materials', '고객사 사후환경영향조사'],
  ['/projects', '고객 프로젝트'], ['/projects/:id', '고객 프로젝트'], ['/monitoring', '모니터링'], ['/monitoring/report', '모니터링 중간 보고서'], ['/review', '근거 검토'],
  ['/admin/users', '계정 관리'], ['/admin/customers', '고객사 조회'], ['/admin/layers', '레이어 설정'], ['/admin/tables', '활동유형 · 대조표 관리'], ['/admin/uploads', '업로드 현황'],
  ['/admin/settings', '서비스 설정'], ['/admin/preferences', '가입 · 서비스 설정'], ['/admin/isic5', 'ISIC5 연계'], ['/admin/frameworks', '공시 기준'],
];

function PageTitle() {
  const { pathname } = useLocation();
  useEffect(() => {
    const hit = TITLES.find(([p]) => matchPath(p, pathname));
    document.title = `${hit ? hit[1] : 'Terre'} · Terre`;
  }, [pathname]);
  return null;
}

/** 로그인 확인 → (가입 직후 첫 설정 전이면) 첫 설정 */
function Guard() {
  const { me, checked } = useAuth();
  const loc = useLocation();
  if (!checked) return null;
  if (!me) return <Navigate to="/login" replace />;
  if (me.role === 'CORP' && !me.onboarded && loc.pathname !== '/welcome') return <Navigate to="/welcome" replace />;
  if (me.status === 'PENDING' && me.onboarded && loc.pathname !== '/pending') return <Navigate to="/pending" replace />;
  return <Outlet />;
}

function Home() {
  const { me } = useAuth();
  return <Navigate to={homeOf(me?.role)} replace />;
}

function Staff({ allow, children }: { allow: string[]; children: React.ReactNode }) {
  const { me } = useAuth();
  return me && allow.includes(me.role) ? <>{children}</> : <Navigate to={homeOf(me?.role)} replace />;
}
