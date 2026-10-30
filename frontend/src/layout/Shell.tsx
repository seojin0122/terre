// 서비스 화면 틀: 왼쪽 메뉴(역할별) + 열린 프로젝트 + 위쪽 바(계정 메뉴) + 본문(<Outlet />)

import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation } from 'react-router';
import type { Role } from '../lib/api';
import { useAuth } from '../lib/auth';
import { OpenProjectProvider, openProjectLabel, useOpenProject } from '../lib/openProject';
import { ROLE_NAME } from '../lib/roles';

interface MenuItem {
  to: string;
  label: string;
  /** 지도 · 진단 · 액션 · 보고서 단계 번호(TNFD LEAP 순서). 단계끼리 옮겨도 고른 사업장 · 고객사(?site=&org=)를 이어 간다 */
  step?: number;
}

/** 단계를 옮길 때 이어 가는 주소 값 */
const KEEP_PARAMS = ['site', 'org'];

const STEP_MENU: MenuItem[] = [
  { to: '/map', label: '지도', step: 1 },
  { to: '/diagnosis', label: '진단', step: 2 },
  { to: '/action', label: '액션', step: 3 },
  { to: '/report', label: '보고서', step: 4 },
];

const MENU: Record<Role, MenuItem[]> = {
  CORP: STEP_MENU,
  CONSULTANT: [...STEP_MENU, { to: '/projects', label: '고객 프로젝트' }, { to: '/review', label: '근거 검토' }],
  ADMIN: [
    { to: '/admin/accounts', label: '계정' },
    { to: '/admin/layers', label: '지도 레이어' },
    { to: '/admin/tables', label: '대조표' },
    { to: '/admin/isic5', label: 'ISIC5 연계' },
    { to: '/admin/uploads', label: '업로드 현황' },
    { to: '/admin/frameworks', label: '공시 기준' },
  ],
};

export function Shell() {
  return (
    <OpenProjectProvider>
      <ShellFrame />
    </OpenProjectProvider>
  );
}

function ShellFrame() {
  const { me } = useAuth();
  const [menuOpen, setMenuOpen] = useState(false);
  if (!me) return null;

  const closeMenu = () => setMenuOpen(false);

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
        {me.role !== 'ADMIN' && <OpenProjectBox />}
      </aside>
      <div className="side-dim" onClick={closeMenu} aria-hidden="true" />

      <div className="shell-main">
        <header className="top">
          <button type="button" className="menu-btn" aria-label="메뉴 열기" aria-expanded={menuOpen} onClick={() => setMenuOpen(o => !o)}>
            ☰
          </button>
          <div className="grow" />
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
  const { search } = useLocation();
  let to: string = item.to;
  if (item.step) {
    const current = new URLSearchParams(search);
    const keep = new URLSearchParams();
    KEEP_PARAMS.forEach(k => {
      const v = current.get(k);
      if (v) keep.set(k, v);
    });
    const query = keep.toString();
    if (query) to += `?${query}`;
  }
  return (
    <NavLink to={to} onClick={onClick} className={({ isActive }) => (isActive ? 'on' : undefined)}>
      {item.step && <span className="step-no">{item.step}</span>}
      {item.label}
    </NavLink>
  );
}

function OpenProjectBox() {
  const { openProject } = useOpenProject();
  const label = openProject ? openProjectLabel(openProject) : null;
  return (
    <div className="side-project">
      <small>열린 프로젝트</small>
      <b className={label ? undefined : 'muted'} title={label ?? undefined}>
        {label ?? '없음'}
      </b>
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
          <div className="account-legal">
            <Link to="/terms" target="_blank" rel="noopener">
              이용약관
            </Link>
            ·
            <Link to="/privacy" target="_blank" rel="noopener">
              개인정보 처리방침
            </Link>
          </div>
        </div>
      )}
    </div>
  );
}
