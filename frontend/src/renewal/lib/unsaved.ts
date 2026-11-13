// 저장하지 않은 입력: 메뉴 이동 · 본문 링크 · 뒤로 가기 · 고객사 · 사업장 바꾸기로 조용히 사라지지 않게 화면이 알린다.
// 입력 화면은 useUnsavedChanges(입력이 바뀌었는지)만 부른다. 표시는 그 화면이 실제로 사라질 때(언마운트) 또는 입력이 저장 · 되돌려질 때만 지운다.
// 앱 안의 이동은 NavigationGuard(공통 라우터 차단)가, 이동 없이 입력 카드를 없애는 동작은 useLeaveGuard 가 묻는다.

import { useEffect, useId } from 'react';

const dirty = new Set<string>();
let bypassing = false;

export const hasUnsavedChanges = () => dirty.size > 0;
/** 앱을 떠나는 경우(로그아웃)처럼 모든 입력 화면이 함께 사라질 때만 쓴다 */
export const discardUnsavedChanges = () => dirty.clear();

/** 사용자가 이미 이동을 확인한 동작 안에서 일어나는 이동은 다시 묻지 않는다(같은 차례에서만) */
export function runConfirmed(fn: () => void) {
  bypassing = true;
  try { fn(); } finally { bypassing = false; }
}
export const isConfirmedNavigation = () => bypassing;

function beforeUnload(e: BeforeUnloadEvent) {
  if (!hasUnsavedChanges()) return;
  e.preventDefault();
  e.returnValue = '';
}

export function markUnsaved(id: string, changed: boolean) {
  if (changed) dirty.add(id); else dirty.delete(id);
  if (typeof window === 'undefined') return;
  window.removeEventListener('beforeunload', beforeUnload);
  if (dirty.size) window.addEventListener('beforeunload', beforeUnload);
}

/** 입력 화면: 저장하지 않은 변경이 있으면 true 를 넘긴다(저장 응답 전까지는 저장된 것으로 보지 않는다) */
export function useUnsavedChanges(changed: boolean) {
  const id = useId();
  useEffect(() => {
    markUnsaved(id, changed);
    return () => markUnsaved(id, false);
  }, [id, changed]);
}

/**
 * 로그아웃: 성공한 뒤에만 입력 보호를 정리하고 이동한다(라우터 차단은 이동을 부르는 순간 동기적으로 검사한다).
 * 실패하면 화면 · 입력 · 보호를 그대로 두고 오류를 돌려준다
 */
export async function logoutAndLeave(logout: () => Promise<void>, leave: () => void) {
  await logout();
  discardUnsavedChanges();
  leave();
}

/** 검색어 순서만 다른 주소(?site=1&org=3 과 ?org=3&site=1)는 같은 화면이다 */
const sameQuery = (a: string, b: string) => {
  const norm = (q: string) => [...new URLSearchParams(q)].map(([k, v]) => `${k}=${v}`).sort().join('&');
  return norm(a) === norm(b);
};

/** 이 이동에서 입력을 잃는지: 같은 주소로 가는 것(지금 메뉴를 다시 누름)은 입력이 남으므로 묻지 않는다 */
export function shouldBlockNavigation(current: { pathname: string; search: string }, next: { pathname: string; search: string }) {
  if (bypassing || !hasUnsavedChanges()) return false;
  return current.pathname !== next.pathname || !sameQuery(current.search, next.search);
}
