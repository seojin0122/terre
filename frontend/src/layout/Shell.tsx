// 일반 완성본 c893701의 화면 틀. 팀의 인증·열린 프로젝트·단계 이동 계약은 그대로 쓴다.

import { useEffect, useRef, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import type { Role } from '../lib/api';
import { useAuth } from '../lib/auth';
import { OpenProjectProvider, openProjectLabel, useOpenProject } from '../lib/openProject';
import { ROLE_NAME } from '../lib/roles';
import { journeySearch } from '../lib/journey';
import '../styles/shell-parity.css';

interface MenuItem { to: string; label: string; icon: string; keep?: boolean }

const STEP_MENU: MenuItem[] = [
  { to: '/map', label: '지도(현황)', icon: '◎', keep: true },
  { to: '/diagnosis', label: '진단', icon: '◉', keep: true },
  { to: '/action', label: '액션', icon: '✦', keep: true },
  { to: '/report', label: '보고서', icon: '▤', keep: true },
];

const MENU: Record<Role, MenuItem[]> = {
  CORP: STEP_MENU,
  CONSULTANT: [...STEP_MENU, { to: '/projects', label: '고객 프로젝트', icon: '▦' }, { to: '/review', label: '근거 검토', icon: '✓' }],
  ADMIN: [
    { to: '/admin/settings', label: '서비스 설정', icon: '⚙' },
    { to: '/admin/accounts', label: '계정 관리', icon: '☺' },
    { to: '/admin/layers', label: '레이어 설정', icon: '◫' },
    { to: '/admin/tables', label: '활동유형 · 대조표 관리', icon: '▥' },
    { to: '/admin/uploads', label: '업로드 분석 검토', icon: '⇪' },
    { to: '/admin/isic5', label: 'ISIC5 연계', icon: '▥' },
    { to: '/admin/frameworks', label: '공시 기준', icon: '▤' },
  ],
};

export function Shell() {
  return <OpenProjectProvider><ShellFrame /></OpenProjectProvider>;
}

function ShellFrame() {
  const { me, logout } = useAuth();
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const main = useRef<HTMLElement>(null);
  useEffect(() => { main.current?.scrollTo(0, 0); }, [location.pathname]);
  if (!me) return null;
  const mapMode = ['/map', '/diagnosis', '/action', '/report'].includes(location.pathname);
  const closeMenu = () => setMenuOpen(false);
  return (
    <div className={`svc${menuOpen ? ' menu-open' : ''}${mapMode ? ' map-mode' : ''}`}>
      <aside className="side" aria-label="메뉴">
        <div className="brand"><Logo /><b>Terre</b></div>
        <nav className="side-nav" aria-label="메뉴">
          {MENU[me.role].map(item => <MenuLink key={item.to} item={item} onClick={closeMenu} />)}
          <button type="button" className="side-logout" onClick={() => logout()}><i aria-hidden="true">⎋</i>로그아웃</button>
        </nav>
        <div className="side-f">
          {me.role !== 'ADMIN' && <OpenProjectBox />}
          <span>{me.name}<small>{ROLE_NAME[me.role]}</small></span>
          <span>{me.org?.name ?? 'Terre 운영'}</span>
        </div>
      </aside>
      <main className="svc-main content" ref={main}>
        <button type="button" className="menu-btn float" aria-label="메뉴 열기" aria-expanded={menuOpen} onClick={() => setMenuOpen(o => !o)}>☰</button>
        <Outlet />
      </main>
      <div className="side-dim" onClick={closeMenu} aria-hidden="true" />
    </div>
  );
}

function MenuLink({ item, onClick }: { item: MenuItem; onClick: () => void }) {
  const { search } = useLocation();
  const to = item.to + (item.keep ? journeySearch(new URLSearchParams(search), item.to) : '');
  return <NavLink to={to} onClick={onClick} className={({ isActive }) => isActive ? 'on' : undefined}>
    <i aria-hidden="true">{item.icon}</i>{item.label}
  </NavLink>;
}

function OpenProjectBox() {
  const { openProject } = useOpenProject();
  const label = openProject ? openProjectLabel(openProject) : null;
  return <span className="open-proj"><small>열린 프로젝트</small>{label ?? <em>없음</em>}</span>;
}

function Logo() {
  return <svg width="26" height="26" viewBox="0 0 26 26" aria-hidden="true">
    <circle cx="13" cy="13" r="13" fill="#1e80fd" />
    <ellipse cx="13" cy="13" rx="5" ry="8.5" fill="none" stroke="#fff" strokeWidth="1.6" />
    <path d="M4.5 13h17M6 8.5h14M6 17.5h14" stroke="#fff" strokeWidth="1.6" fill="none" />
  </svg>;
}
