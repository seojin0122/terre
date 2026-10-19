// 서비스 화면 틀: 왼쪽 메뉴(역할별) + 위쪽 바(열린 프로젝트 · 계정 메뉴) + 본문(<Outlet />)

import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet } from 'react-router';
import type { Role } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useOpenProject } from '../lib/project';
import { ROLE_NAME } from '../lib/roles';

interface MenuItem {
  to: string;
  label: string;
  /** 지도 · 진단 · 액션 · 보고서 단계 번호(TNFD LEAP 순서) */
  step?: number;
  end?: boolean;
}

/** 지도 · 진단 · 액션 · 보고서. 기업 담당자는 바로, 컨설턴트는 프로젝트를 열면 나온다 */
function stepMenu(base: string): MenuItem[] {
  return [
    { to: `${base}/map`, label: '지도', step: 1 },
    { to: `${base}/diagnosis`, label: '진단', step: 2 },
    { to: `${base}/actions`, label: '액션', step: 3 },
    { to: `${base}/report`, label: '보고서', step: 4 },
  ];
}

const MENU: Record<Role, MenuItem[]> = {
  CORP: stepMenu(''),
  CONSULTANT: [
    { to: '/projects', label: '고객 프로젝트', end: true },
    { to: '/review', label: '근거 검토' },
  ],
  ADMIN: [
    { to: '/admin/accounts', label: '계정' },
    { to: '/admin/layers', label: '지도 레이어' },
    { to: '/admin/tables', label: '대조표' },
    { to: '/admin/uploads', label: '업로드 현황' },
    { to: '/admin/frameworks', label: '공시 기준' },
  ],
};

export function Shell() {
  const { me } = useAuth();
  const project = useOpenProject();
  const [menuOpen, setMenuOpen] = useState(false);
  if (!me) return null;

  const closeMenu = () => setMenuOpen(false);
  const projectMenu = me.role === 'CONSULTANT' && project.state === 'open' ? stepMenu(`/projects/${project.id}`) : null;

  return (
    <div className={`shell${menuOpen ? ' menu-open' : ''}`}>
      <aside className="side" aria-label="메뉴">
        <Link to="/" className="brand" onClick={closeMenu}>
          <b>Terre</b>
        </Link>
        <nav className="side-nav">
          {MENU[me.role].map(item => (
            <MenuLink key={item.to} item={item} onClick={closeMenu} />
          ))}
        </nav>
        {projectMenu && project.state === 'open' && (
          <nav className="side-nav side-project" aria-label="열린 프로젝트">
            <div className="side-project-h">
              <small>열린 프로젝트</small>
              <b>{project.name}</b>
            </div>
            {projectMenu.map(item => (
              <MenuLink key={item.to} item={item} onClick={closeMenu} />
            ))}
            <Link to="/projects" className="side-project-close" onClick={closeMenu}>
              프로젝트 닫기
            </Link>
          </nav>
        )}
      </aside>
      <div className="side-dim" onClick={closeMenu} aria-hidden="true" />

      <div className="shell-main">
        <header className="top">
          <button type="button" className="menu-btn" aria-label="메뉴 열기" aria-expanded={menuOpen} onClick={() => setMenuOpen(o => !o)}>
            ☰
          </button>
          <ProjectName project={project} />
          <AccountMenu />
        </header>
        <main className="content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}

function MenuLink({ item, onClick }: { item: MenuItem; onClick: () => void }) {
  return (
    <NavLink to={item.to} end={item.end} onClick={onClick} className={({ isActive }) => (isActive ? 'on' : undefined)}>
      {item.step && <span className="step-no">{item.step}</span>}
      {item.label}
    </NavLink>
  );
}

function ProjectName({ project }: { project: ReturnType<typeof useOpenProject> }) {
  if (project.state === 'none') return <div className="top-project" />;
  if (project.state === 'loading') return <div className="top-project muted">프로젝트를 여는 중…</div>;
  if (project.state === 'error') return <div className="top-project error">{project.message}</div>;
  return (
    <div className="top-project" title={project.name}>
      {project.name}
    </div>
  );
}

function AccountMenu() {
  const { me, logout } = useAuth();
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    const onClick = (e: MouseEvent) => {
      if (!box.current?.contains(e.target as Node)) setOpen(false);
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    document.addEventListener('click', onClick);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('click', onClick);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  if (!me) return null;
  return (
    <div className="account" ref={box}>
      <button type="button" className="account-btn" aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen(o => !o)}>
        <span className="avatar" aria-hidden="true">
          {me.name.slice(0, 1)}
        </span>
        <span className="account-name">
          {me.name}
          <small>{ROLE_NAME[me.role]}</small>
        </span>
      </button>
      {open && (
        <div className="account-pop" role="menu">
          <div className="account-me">
            <b>{me.name}</b>
            {me.email}
          </div>
          {me.role === 'CORP' && (
            <Link to="/settings" role="menuitem" onClick={() => setOpen(false)}>
              사업장 · 공시 기준 설정
            </Link>
          )}
          <button type="button" role="menuitem" onClick={() => logout()}>
            로그아웃
          </button>
        </div>
      )}
    </div>
  );
}
