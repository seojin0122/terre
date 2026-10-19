import type { Role } from './api';

/** 화면에 보이는 역할 이름 */
export const ROLE_NAME: Record<Role, string> = {
  CORP: '기업 담당자',
  CONSULTANT: '컨설턴트',
  ADMIN: '시스템 관리자',
};

/** 로그인한 뒤 처음 보이는 화면 */
export const HOME_PATH: Record<Role, string> = {
  CORP: '/map',
  CONSULTANT: '/projects',
  ADMIN: '/admin/accounts',
};
