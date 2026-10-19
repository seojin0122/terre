// 개발용 가짜 API. 백엔드가 없을 때 .env 의 VITE_MOCK_API=true 로 켠다(api.ts 의 USE_MOCK, 개발 서버에서만).
// 실제 API 와 같은 경로 · 같은 응답 모양을 흉내 낸다. 쿠키 대신 탭을 닫으면 지워지는 sessionStorage 에
// "누구로 로그인했는지"(이메일)만 적어 둔다. 토큰이 아니다.

import type { LoginRequest, MapLayers, Me, RawResponse, RegionHit } from './api';

export const MOCK_ACCOUNTS: Me[] = [
  { id: 1, email: 'corp@terre.dev', name: '김기업', role: 'CORP', org: { id: 10, name: '테르전자' } },
  { id: 2, email: 'consultant@terre.dev', name: '이컨설', role: 'CONSULTANT', org: null },
  { id: 3, email: 'admin@terre.dev', name: '박관리', role: 'ADMIN', org: null },
];

// 행정구역 검색용 예시. 이름은 실제 지명이지만 코드 · 범위(bbox)는 화면 확인용 어림값이다
const REGIONS: RegionHit[] = [
  { code: '11110', name: '종로구', fullName: '서울특별시 종로구', level: 'SGG', bbox: [126.945, 37.565, 127.025, 37.635] },
  { code: '29200', name: '광산구', fullName: '광주광역시 광산구', level: 'SGG', bbox: [126.65, 35.08, 126.88, 35.27] },
  { code: '2920067000', name: '하남동', fullName: '광주광역시 광산구 하남동', level: 'EMD', bbox: [126.76, 35.18, 126.81, 35.21] },
  { code: '46150', name: '순천시', fullName: '전라남도 순천시', level: 'SGG', bbox: [127.2, 34.83, 127.6, 35.18] },
  { code: '4615025000', name: '해룡면', fullName: '전라남도 순천시 해룡면', level: 'EMD', bbox: [127.47, 34.88, 127.6, 34.98] },
  { code: '51810', name: '인제군', fullName: '강원특별자치도 인제군', level: 'SGG', bbox: [127.95, 37.85, 128.55, 38.3] },
  { code: '5181035000', name: '북면', fullName: '강원특별자치도 인제군 북면', level: 'EMD', bbox: [128.15, 38.05, 128.45, 38.25] },
];

// 보호지역 레이어 예시(관리자 레이어 설정의 기본값과 같은 이름 · 색)
const LAYERS: MapLayers = {
  revision: 'mock',
  layers: [
    ['NATIONAL_PARK', '국립공원', '#1f9d61'],
    ['WETLAND', '습지보호지역', '#0f9fb5'],
    ['MARINE_PROTECTED', '해양보호구역', '#1d6fb8'],
    ['BAEKDUDAEGAN', '백두대간보호지역', '#3f7d32'],
    ['PROVINCIAL_PARK', '도립공원', '#4fae76'],
    ['WATER_SOURCE', '상수원보호구역', '#3d8bfd'],
    ['NATIONAL_PARK_3KM', '국립공원 주변 3km', '#1f9d61'],
  ].map(([code, name, color]) => ({
    code, name, color, defaultOn: true, sensitiveArea: code !== 'NATIONAL_PARK_3KM', sensitiveType: null,
    source: '가짜 데이터', refDate: null, dashed: code === 'NATIONAL_PARK_3KM',
  })),
};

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
  const [pathname, query = ''] = path.split('?');
  const route = `${method} ${pathname}`;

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
  if (route === 'GET /me') return ok(me);

  if (route === 'GET /regions') {
    const q = (new URLSearchParams(query).get('q') ?? '').trim();
    return ok(q ? REGIONS.filter(r => r.fullName.includes(q)) : []);
  }
  if (route === 'GET /layers') return ok(LAYERS);

  return fail(404, `가짜 API 에 없는 주소예요: ${route}`);
}
