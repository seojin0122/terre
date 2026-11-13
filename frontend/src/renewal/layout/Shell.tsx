// 서비스 화면 틀: 왼쪽 메뉴(역할별 메뉴 · 열린 프로젝트, 기능명세 4행) + 본문. 로그아웃도 왼쪽 메뉴 맨 아래에 있다(5 · 36행).
// 왼쪽 메뉴는 아이콘과 짧은 이름을 세로로 둔 좁은 줄이다. 메뉴의 정식 이름은 마우스를 올리면 보이고, 화면 읽기 프로그램도 읽는다.
// 지도(현황) · 진단 · 액션 · 보고서 사이를 오갈 때 고른 사업장(?site=)과 고객사(?org=)를 그대로 넘긴다.

import { Fragment, useEffect, useRef, useState } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { api, type Project, type ProjectDetail, type Site } from '../lib/api';
import { useAuth } from '../lib/auth';
import { ROLE_NAME } from '../lib/format';
import { AppFooter } from '../components/Common';
import { Icon } from '../components/Icon';
import { journeySearch } from '../lib/journey';
import { useUI } from '../lib/ui';
import { JobsButton, JobsProvider, JobsToast } from '../components/JobsDock';
import '../styles/adminWorkspace.css';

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

const MENU: Record<string, Item[]> = {
  CORP: [
    { to: '/home', label: '홈', short: '홈', icon: 'home', tint: 'var(--m-home)' },
    ...CORP_MENU,
    // 사업장에 올린 문서(사후환경영향조사 · 보고서 등)와 AI 근거 찾기. 지도에서 고른 사업장을 그대로 연다
    { to: '/materials', label: '사업장 문서', short: '문서', icon: 'file', tint: 'var(--m-mat)', keep: true },
  ],
  CONSULTANT: [
    ...CORP_MENU,
    { to: '/projects', label: '고객 프로젝트', short: '고객', icon: 'folder', tint: 'var(--m-pink)' },
    { to: '/monitoring', label: '모니터링', short: '모니터링', icon: 'trend', tint: 'var(--m-indigo)' },
    { to: '/review', label: '종 후보 근거 검토', short: '종 후보', icon: 'check', tint: 'var(--m-lime)' },
  ],
  ADMIN: [
    { to: '/admin/customers', label: '고객사 조회', short: '기업 조회', icon: 'users', tint: 'var(--m-home)', keep: true, group: '고객 업무' },
    ...CORP_MENU,
    { to: '/projects', label: '고객 프로젝트', short: '고객', icon: 'folder', tint: 'var(--m-pink)' },
    { to: '/monitoring', label: '모니터링', short: '모니터링', icon: 'trend', tint: 'var(--m-indigo)' },
    { to: '/review', label: '종 후보 근거 검토', short: '종 후보', icon: 'check', tint: 'var(--m-lime)' },
    { to: '/admin/settings', label: '서비스 설정', short: '설정', icon: 'settings', tint: 'var(--m-home)', group: '운영 관리' },
    { to: '/admin/isic5', label: 'ISIC5 연계', short: 'ISIC5', icon: 'table', tint: 'var(--m-act)' },
    { to: '/admin/frameworks', label: '공시 기준', short: '공시', icon: 'folder', tint: 'var(--m-rep)' },
    { to: '/admin/preferences', label: '가입 · 서비스 설정', short: '가입', icon: 'settings', tint: 'var(--m-home)' },
    { to: '/admin/users', label: '계정 관리', short: '계정', icon: 'users', tint: 'var(--m-diag)' },
    { to: '/admin/layers', label: '레이어 설정', short: '레이어', icon: 'layers', tint: 'var(--m-map)' },
    { to: '/admin/reference', label: '기준 자료', short: '기준 자료', icon: 'folder', tint: 'var(--m-rep)' },
    { to: '/admin/materials', label: '고객사 사후환경영향조사', short: '고객 자료', icon: 'report', tint: 'var(--m-mat)' },
    { to: '/admin/tables', label: '활동유형 · 대조표 관리', short: '대조표', icon: 'table', tint: 'var(--m-act)' },
    { to: '/admin/uploads', label: '업로드 현황', short: '업로드', icon: 'upload', tint: 'var(--m-pink)' },
  ],
};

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
  useEffect(() => { main.current?.scrollTo(0, 0); }, [loc.pathname]);
  if (!me) return null;
  // 고른 사업장 · 고객사는 지도 · 진단 · 액션 · 보고서 메뉴로 옮겨 갈 때 그대로 넘긴다
  const cur = new URLSearchParams(loc.search);
  // 지도 · 진단 · 액션 · 보고서는 지도 위 단계 화면(지도가 본문을 가득 채운다)
  const mapMode = ['/map', '/diagnosis', '/action', '/report'].includes(loc.pathname);
  return (
    <JobsProvider enabled={me.role === 'CORP'}>
    <div className={`svc ${menuOpen ? 'menu-open' : ''} ${mapMode ? 'map-mode' : ''}`}>
      <aside className={`side rail ${me.role === 'ADMIN' ? 'admin-rail' : ''}`}>
        <div className="brand"><span className="mark">T</span><b>Terre</b></div>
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
          <button className="side-logout" onClick={async () => { try { await logout(); nav('/login', { replace: true }); } catch (e) { ui.fail(e); } }}>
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
  return <nav aria-label="메뉴">
    {(MENU[role] ?? []).map(item => <Fragment key={item.to}>
      {item.group && <span className="nav-group">{item.group}</span>}
      <NavLink to={item.keep ? item.to + journeySearch(params, item.to) : item.to} className={({ isActive }) => isActive ? 'on' : ''}
        data-hint={item.label !== item.short ? item.label : undefined} data-hint-side="" aria-label={item.label} style={{ '--c': item.tint } as React.CSSProperties}>
        <span className="sq"><Icon name={item.icon} size={21} /></span><span>{item.short}</span>
      </NavLink>
    </Fragment>)}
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
