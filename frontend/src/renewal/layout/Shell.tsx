// 서비스 화면 틀: 왼쪽 메뉴(역할별 메뉴 · 열린 프로젝트, 기능명세 4행) + 본문. 로그아웃도 왼쪽 메뉴 맨 아래에 있다(5 · 36행).
// 왼쪽 메뉴는 아이콘과 짧은 이름을 세로로 둔 좁은 줄이다. 메뉴의 정식 이름은 마우스를 올리면 보이고, 화면 읽기 프로그램도 읽는다.
// 지도(현황) · 진단 · 액션 · 보고서 사이를 오갈 때 고른 사업장(?site=)과 고객사(?org=)를 그대로 넘긴다.

import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { api, type Project, type ProjectDetail, type Site } from '../lib/api';
import { homeOf, useAuth } from '../lib/auth';
import { ROLE_NAME } from '../lib/format';
import { AppFooter } from '../components/Common';
import { Icon } from '../components/Icon';
import { nextWorkContext, readWorkContext, saveWorkContext, workContextParams } from '../lib/viewState';
import { logoutAndLeave } from '../lib/unsaved';
import { useLeaveGuard } from '../components/LeaveGuard';
import { journeySearch } from '../lib/journey';
import { useUI } from '../lib/ui';
import { JobsButton, JobsProvider, JobsToast } from '../components/JobsDock';
import '../styles/adminWorkspace.css';
import { adminMode } from '../lib/customerContext';

/**
 * label 은 기능명세 4행의 메뉴 이름, short 는 좁은 메뉴 줄에 쓰는 이름, tint 는 앱 아이콘처럼 채우는 메뉴 색.
 * 빨강 · 주황은 확인 우선 그룹(우선 확인 · 확인)에 쓰므로 메뉴 색으로 쓰지 않는다.
 */
interface Item { to: string; label: string; short: string; icon: string; tint: string; keep?: boolean; group?: string }

const CORP_MENU: Item[] = [
  { to: '/map', label: '지도(현황)', short: '지도', icon: 'map', tint: 'var(--m-map)', keep: true },
  { to: '/diagnosis', label: '진단', short: '진단', icon: 'activity', tint: 'var(--m-diag)', keep: true },
  { to: '/action', label: '액션', short: '액션', icon: 'sprout', tint: 'var(--m-act)', keep: true },
  { to: '/report', label: '보고서', short: '보고서', icon: 'report', tint: 'var(--m-rep)', keep: true },
];

// 컨설턴트 · 관리자가 함께 쓰는 고객 업무 메뉴. 아이콘은 모든 메뉴에서 서로 다른 모양을 쓴다
const CUSTOMER_WORK: Item[] = [
  { to: '/projects', label: '고객 프로젝트', short: '프로젝트', icon: 'briefcase', tint: 'var(--m-pink)' },
  { to: '/monitoring', label: '모니터링', short: '모니터링', icon: 'trend', tint: 'var(--m-indigo)' },
  { to: '/review', label: '종 후보 근거 검토', short: '종 후보', icon: 'check', tint: 'var(--m-lime)' },
];

const MENU: Record<string, Item[]> = {
  CORP: [
    { to: '/home', label: '홈', short: '홈', icon: 'home', tint: 'var(--m-home)' },
    ...CORP_MENU,
    // 사업장에 올린 문서(사후환경영향조사 · 보고서 등)와 AI 근거 찾기. 지도에서 고른 사업장을 그대로 연다
    { to: '/materials', label: '사업장 문서', short: '문서', icon: 'folder', tint: 'var(--m-mat)', keep: true },
  ],
  CONSULTANT: [...CORP_MENU, ...CUSTOMER_WORK],
  // 같은 설정을 두 메뉴에 두지 않는다: 서비스 설정은 한 곳, ISIC5 연계는 대조표 관리 안, 공시 기준은 한 화면
  ADMIN: [
    { to: '/admin/customers', label: '고객사 조회', short: '고객사', icon: 'building', tint: 'var(--m-home)', keep: true, group: 'customer' },
    ...CORP_MENU.map(item => ({ ...item, group: 'customer' })),
    ...CUSTOMER_WORK.map(item => ({ ...item, keep: true, group: 'customer' })),
    { to: '/admin/users', label: '계정 관리', short: '계정', icon: 'userCog', tint: 'var(--m-diag)', group: 'ops' },
    { to: '/admin/settings', label: '서비스 설정', short: '설정', icon: 'settings', tint: 'var(--m-home)', group: 'ops' },
    { to: '/admin/frameworks', label: '공시 기준', short: '공시 기준', icon: 'book', tint: 'var(--m-rep)', group: 'ops' },
    { to: '/admin/tables', label: '활동유형 · 대조표 관리', short: '대조표', icon: 'table', tint: 'var(--m-act)', group: 'ops' },
    { to: '/admin/layers', label: '레이어 설정', short: '레이어', icon: 'layers', tint: 'var(--m-map)', group: 'ops' },
    { to: '/admin/reference', label: '기준 자료', short: '기준 자료', icon: 'database', tint: 'var(--m-indigo)', group: 'ops' },
    { to: '/admin/materials', label: '고객사 사후환경영향조사', short: '고객 자료', icon: 'clipboard', tint: 'var(--m-mat)', group: 'ops' },
    { to: '/admin/uploads', label: '업로드 현황', short: '업로드', icon: 'upload', tint: 'var(--m-pink)', group: 'ops' },
  ],
};

/**
 * 관리자 메뉴는 두 가지 일로 나눈다. 한 번에 한쪽 메뉴만 보여 좁은 메뉴 줄이 길어지지 않게 하고,
 * 위쪽 두 단추로 오간다. 지금 화면이 어느 쪽인지는 주소로 정한다(고객사 조회는 고객 업무)
 */
const ADMIN_MODES = [
  { key: 'customer', label: '고객 업무', hint: '고객사를 골라 기업 담당자 화면 보기', to: '/admin/customers' },
  { key: 'ops', label: '운영 관리', hint: '계정 · 기준 자료 · 서비스 설정', to: '/admin/users' },
] as const;


export function Shell() {
  const { me, logout } = useAuth();
  const ui = useUI();
  const nav = useNavigate();
  const loc = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [meOpen, setMeOpen] = useState(false);
  const [menuPath, setMenuPath] = useState(loc.pathname);
  if (menuPath !== loc.pathname) { setMenuPath(loc.pathname); setMenuOpen(false); setMeOpen(false); }
  const main = useRef<HTMLDivElement>(null);
  const leaveGuard = useLeaveGuard();
  useEffect(() => { main.current?.scrollTo(0, 0); }, [loc.pathname]);
  // 작업 대상(고객사 · 사업장)은 렌더할 때 지금 주소로 정하고(전체 고객사 선택 등이 바로 메뉴에 반영된다), 그 값을 기억해 둔다.
  // 주소에 없는 화면(홈 · 운영 관리 · 같은 고객사의 목록)에서 메뉴로 옮길 때 이어 준다
  const work = me ? nextWorkContext(readWorkContext(me.id), me.role, loc.pathname, new URLSearchParams(loc.search)) : null;
  const workKey = JSON.stringify(work);
  useEffect(() => { if (me) saveWorkContext(me.id, workKey === 'null' ? null : JSON.parse(workKey)); }, [me, workKey]);
  if (!me) return null;
  // 고른 사업장 · 고객사는 메뉴를 옮겨도 그대로 넘긴다(메뉴 이동만으로 작업 대상을 지우지 않는다)
  const cur = workContextParams(work, new URLSearchParams(loc.search));
  // 지도 · 진단 · 액션 · 보고서는 지도 위 단계 화면(지도가 본문을 가득 채운다)
  const mapMode = ['/map', '/diagnosis', '/action', '/report'].includes(loc.pathname);
  return (
    <JobsProvider enabled={me.role === 'CORP'}>
    <div className={`svc ${menuOpen ? 'menu-open' : ''} ${mapMode ? 'map-mode' : ''}`}>
      <aside className={`side rail ${me.role === 'ADMIN' ? 'admin-rail' : ''}`}>
        {/* 서비스 로고: 누르면 역할별 홈(기업 담당자 홈 · 컨설턴트 지도 · 관리자 계정 관리)으로 간다. 그림은 public/brand 의 같은 파일 이름으로 바꿔 넣는다 */}
        <Link to={homeOf(me.role) + (me.role === 'CONSULTANT' ? journeySearch(cur, '/map') : '')} className="brand" aria-label="Terre 홈">
          <img className="mark" src="/brand/terre_app_icon.svg" alt="" width={34} height={34} /><b>Terre</b>
        </Link>
        <WorkspaceMenu role={me.role} params={cur} />
        <div className="side-f">
          {me.role === 'CORP' && <JobsButton />}
          <button className={`me-btn ${meOpen ? 'on' : ''}`} aria-expanded={meOpen} aria-label={`${me.name} · ${ROLE_NAME[me.role]}`} onClick={() => setMeOpen(o => !o)}>
            {me.name.slice(0, 1)}</button>
          {meOpen && <div className="me-pop" role="dialog" aria-label="내 정보">
            <span><b>{me.name}</b><small>{ROLE_NAME[me.role]}</small></span>
            <span>{me.org.name ?? 'Terre 운영'}{me.role === 'CORP' && me.paywall && <small>{me.org.plan === 'PRO' ? '유료 이용' : '무료 이용'}</small>}</span>
            <OpenProject consultant={me.role !== 'CORP'} />
          </div>}
          <button className="side-logout" onClick={() => leaveGuard(async () => { try { await logoutAndLeave(logout, () => nav('/login', { replace: true })); } catch (e) { ui.fail(e); } })}>
            <Icon name="logout" size={20} /><span>로그아웃</span>
          </button>
        </div>
      </aside>
      <div className="svc-main" ref={main}>
        <button className="menu-btn float" aria-label="메뉴 열기" onClick={() => setMenuOpen(o => !o)}>☰</button>
        <Outlet />
        {!mapMode && <AppFooter />}
      </div>
      <div className="side-dim" onClick={() => setMenuOpen(false)} />
      {me.role === 'CORP' && <JobsToast />}
    </div>
    </JobsProvider>
  );
}

/** 메뉴는 로그인 역할을 유지한다. 고객 조회를 위해 기업 계정으로 바꾸지 않는다. */
export function WorkspaceMenu({ role, params }: { role: string; params: URLSearchParams }) {
  const { pathname } = useLocation();
  const mode = role === 'ADMIN' ? adminMode(pathname) : null;
  const items = (MENU[role] ?? []).filter(item => !mode || item.group === mode);
  const link = (to: string, keep?: boolean) => keep ? to + journeySearch(params, to) : to;
  return <nav aria-label="메뉴">
    {mode && <div className="mode-switch" role="group" aria-label="관리자 업무">
      {ADMIN_MODES.map(m => <Link key={m.key} to={link(m.to, m.key === 'customer')} className={mode === m.key ? 'on' : ''}
        aria-current={mode === m.key ? 'true' : undefined} data-hint={m.hint} data-hint-side="">{m.label}</Link>)}
    </div>}
    {items.map(item => (
      <NavLink key={item.to} to={link(item.to, item.keep)} className={({ isActive }) => isActive ? 'on' : ''}
        data-hint={item.label !== item.short ? item.label : undefined} data-hint-side="" aria-label={item.label} style={{ '--c': item.tint } as React.CSSProperties}>
        <span className="sq"><Icon name={item.icon} size={21} /></span><span>{item.short}</span>
      </NavLink>))}
  </nav>;
}

/**
 * 열린 프로젝트(기능명세 4행 E열 "역할, 열린 프로젝트"): 지금 보고 있는 사업장(?site=) 또는 고객 프로젝트(/projects/{id}).
 * 컨설턴트는 고객사 이름을 앞에 붙인다. 열린 것이 없으면 "없음"
 */
function OpenProject({ consultant }: { consultant: boolean }) {
  const loc = useLocation();
  const siteId = Number(new URLSearchParams(loc.search).get('site')) || null;
  const projectId = Number(/^\/projects\/(\d+)$/.exec(loc.pathname)?.[1]) || null;
  const [sites, setSites] = useState<Site[]>([]);
  const [project, setProject] = useState<Project | null>(null);
  // 사업장 이름은 목록에서 찾는다. 목록에 없는 사업장(새로 등록)이면 목록을 다시 받는다
  useEffect(() => {
    if (siteId && !sites.some(s => s.id === siteId)) api.get<Site[]>('/sites').then(setSites).catch(() => {});
  }, [siteId]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (projectId) api.get<ProjectDetail>(`/projects/${projectId}`).then(d => setProject(d.project)).catch(() => setProject(null));
  }, [projectId]);
  const site = siteId ? sites.find(s => s.id === siteId) : undefined;
  const label = projectId && project?.id === projectId ? `${project.orgName} · ${project.regionName}`
    : site ? (consultant ? `${site.orgName} · ${site.name}` : site.name) : null;
  return <span className="open-proj"><small>열린 프로젝트</small>{label ?? <em>없음</em>}</span>;
}

/** 페이지 머리말. crumb 가 있으면 "여수 제1공장 › 진단" 처럼 위치 줄 하나로 보인다(진단 · 액션 · 보고서가 같은 모양) */
export function PageHead({ title, desc, right, crumb }: { title: string; desc?: string; right?: React.ReactNode; crumb?: string }) {
  return (
    <div className={`page-h ${crumb ? 'crumbed' : ''}`}>
      <div><h1>{crumb && <span className="crumb">{crumb}<i aria-hidden="true">›</i></span>}{title}</h1>{desc && <p>{desc}</p>}</div>
      {right && <div className="page-r">{right}</div>}
    </div>
  );
}
