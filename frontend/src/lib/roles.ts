import type { Me, Role } from './api';

/** 화면에 보이는 역할 이름 */
export const ROLE_NAME: Record<Role, string> = {
  CORP: '기업 담당자',
  CONSULTANT: '컨설턴트',
  ADMIN: '시스템 관리자',
};

/** 로그인한 뒤 처음 보이는 화면 */
export const HOME_PATH: Record<Role, string> = {
  CORP: '/map',
  CONSULTANT: '/map',
  ADMIN: '/admin/accounts',
};

/**
 * 첫 설정(/welcome)을 해야 하는 사람인지. 첫 설정은 가입 직후 한 번이고 가입하면 기업 담당자라서
 * 기업 담당자만 본다(기능명세 3행). 컨설턴트 · 관리자는 onboarded 와 상관없이 건너뛴다
 */
export function needsOnboarding(me: Me): boolean {
  return me.role === 'CORP' && !me.onboarded;
}

/** 로그인 · 가입 뒤 갈 곳. 첫 설정 전이면 /welcome, 아니면 원래 가려던 곳이나 첫 화면 */
export function pathAfterLogin(me: Me, from?: string): string {
  if (needsOnboarding(me)) return '/welcome';
  return from ?? HOME_PATH[me.role];
}
