// 개발용 가짜 API. 백엔드가 없을 때 .env 의 VITE_MOCK_API=true 로 켠다(api.ts 의 USE_MOCK, 개발 서버에서만).
// 실제 API 와 같은 경로 · 같은 응답 모양을 흉내 낸다. 쿠키 대신 탭을 닫으면 지워지는 sessionStorage 에
// "누구로 로그인했는지"(이메일)만 적어 둔다. 토큰이 아니다.

import type { LoginRequest, Me, Project, RawResponse } from './api';

export const MOCK_ACCOUNTS: Me[] = [
  { id: 1, email: 'corp@terre.dev', name: '김기업', role: 'CORP', org: { id: 10, name: '테르전자' } },
  { id: 2, email: 'consultant@terre.dev', name: '이컨설', role: 'CONSULTANT', org: null },
  { id: 3, email: 'admin@terre.dev', name: '박관리', role: 'ADMIN', org: null },
];

const PROJECTS: Project[] = [
  { id: 10, name: '테르전자 2026 자연 공시', orgName: '테르전자' },
  { id: 11, name: '한빛식품 TNFD 준비', orgName: '한빛식품' },
];

const KEY = 'terre.mock.email';

function session(): Me | null {
  let email: string | null = null;
  try {
    email = sessionStorage.getItem(KEY);
  } catch {
    return null;
  }
  return MOCK_ACCOUNTS.find(a => a.email === email) ?? null;
}

function setSession(email: string | null) {
  try {
    if (email) sessionStorage.setItem(KEY, email);
    else sessionStorage.removeItem(KEY);
  } catch {
    // 저장소를 못 쓰면 새로 고칠 때 로그인이 풀릴 뿐이다
  }
}

const ok = (data: unknown, status = 200): RawResponse => ({ status, data });
const fail = (status: number, message: string): RawResponse => ({ status, data: { message } });

export async function mockSend(method: string, path: string, body?: unknown): Promise<RawResponse> {
  await new Promise(r => setTimeout(r, 200));
  const me = session();
  const route = `${method} ${path}`;

  if (route === 'POST /auth/login') {
    const { email, password } = (body ?? {}) as Partial<LoginRequest>;
    const user = MOCK_ACCOUNTS.find(a => a.email === email?.trim().toLowerCase());
    if (!user || !password) return fail(401, '이메일 또는 비밀번호가 맞지 않아요.');
    setSession(user.email);
    return ok(user);
  }
  if (route === 'POST /auth/logout') {
    setSession(null);
    return ok(undefined, 204);
  }

  if (!me) return fail(401, '로그인이 필요해요.');
  if (route === 'GET /auth/me') return ok(me);

  if (route === 'GET /projects') {
    return me.role === 'CONSULTANT' ? ok(PROJECTS) : fail(403, '이 기능을 쓸 권한이 없어요.');
  }
  const hit = /^GET \/projects\/(\d+)$/.exec(route);
  if (hit) {
    if (me.role !== 'CONSULTANT') return fail(403, '이 기능을 쓸 권한이 없어요.');
    const project = PROJECTS.find(p => p.id === Number(hit[1]));
    return project ? ok(project) : fail(404, '프로젝트를 찾을 수 없어요.');
  }
  return fail(404, `가짜 API 에 없는 주소예요: ${route}`);
}
