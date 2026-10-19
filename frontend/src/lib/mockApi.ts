// 개발용 가짜 API. 백엔드가 없을 때 .env 의 VITE_MOCK_API=true 로 켠다(api.ts 의 USE_MOCK, 개발 서버에서만).
// 실제 API 와 같은 경로 · 같은 응답 모양을 흉내 낸다. 쿠키 대신 탭을 닫으면 지워지는 sessionStorage 에
// "누구로 로그인했는지"(이메일)와 등록한 사업장만 적어 둔다. 토큰이 아니다.

import type {
  Area, DiagnosisReference, IndustryHit, LoginRequest, MapLayers, Me, RawResponse, RegionHit, RegionLevel, SiteBody, SiteDetail,
} from './api';

export const MOCK_ACCOUNTS: Me[] = [
  { id: 1, email: 'corp@terre.dev', name: '김기업', role: 'CORP', org: { id: 10, name: '테르전자' } },
  { id: 2, email: 'consultant@terre.dev', name: '이컨설', role: 'CONSULTANT', org: null },
  { id: 3, email: 'admin@terre.dev', name: '박관리', role: 'ADMIN', org: null },
];

// 행정구역 검색 · 차례 고르기용 예시. 이름은 실제 지명이지만 코드 · 범위(bbox)는 화면 확인용 어림값이다.
// 아래 단계의 코드는 위 단계 코드로 시작한다(시도 2자리 → 시군구 5자리 → 읍면동)
const REGIONS: RegionHit[] = [
  { code: '11', name: '서울특별시', fullName: '서울특별시', level: 'SIDO', bbox: [126.76, 37.41, 127.19, 37.72] },
  { code: '29', name: '광주광역시', fullName: '광주광역시', level: 'SIDO', bbox: [126.64, 35.05, 127.03, 35.26] },
  { code: '46', name: '전라남도', fullName: '전라남도', level: 'SIDO', bbox: [125.06, 33.9, 127.9, 35.5] },
  { code: '51', name: '강원특별자치도', fullName: '강원특별자치도', level: 'SIDO', bbox: [127.08, 37.03, 129.37, 38.62] },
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

// 업종 검색용 예시: 기준 업종표(KSIC 11차)의 실제 이름과 연결된 ISIC 몇 줄
const INDUSTRIES: IndustryHit[] = ([
  ['01110', '곡물 및 기타 식량작물 재배업', '0111,0112,0113', '0111 곡물(쌀 제외), 콩류, 종실유 재배업 / 0112 쌀 재배업 / 0113 야채와 멜론, 구근, 덩이줄기 재배업', true, 3, null],
  ['20111', '석유화학계 기초 화학물질 제조업', '2011', '2011 기초 화학물질 제조업', false, 1, null],
  ['24111', '제철업', '2410', '2410 1차 철강 제조업', false, 1, null],
  ['28202', '운송장비용 이차전지 제조업', '2720', '2720 일차전지 및 축전지 제조업', false, 1, null],
  ['35114', '태양력 발전업', '3510', '3510 발전, 송전, 배전업', false, 9, 'auto'],
  ['35115', '풍력 발전업', '3510', '3510 발전, 송전, 배전업', false, 9, 'auto'],
  ['35119', '기타 발전업', '3510', '3510 발전, 송전, 배전업', false, 9, 'select'],
  ['35130', '전기 판매업', '3510', '3510 발전, 송전, 배전업', false, 9, 'none'],
  ['52102', '냉장 및 냉동 창고업', '5210', '5210 보관 및 창고업', false, 1, null],
] as const).map(([code, name, isicCodes, isicNames, multiIsic, encoreRows, energyMode]) => ({
  code, name, isicCodes, isicNames, multiIsic, encoreRows, energyMode,
}));

const REFERENCE: DiagnosisReference = {
  energySources: [
    ['E01', '바이오매스 발전'], ['E02', '지열 발전'], ['E03', '수력 발전'], ['E04', '화석연료 발전'], ['E05', '해양에너지 발전'],
    ['E06', '원자력 발전'], ['E07', '태양광 발전'], ['E08', '풍력 발전'], ['E09', '송배전'],
  ].map(([code, name]) => ({ code, name })),
};

const KEY = 'terre.mock.email';
const SITES_KEY = 'terre.mock.sites';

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

function loadSites(): SiteDetail[] {
  try {
    return JSON.parse(sessionStorage.getItem(SITES_KEY) ?? '[]') as SiteDetail[];
  } catch {
    return [];
  }
}

function saveSites(rows: SiteDetail[]) {
  try {
    sessionStorage.setItem(SITES_KEY, JSON.stringify(rows));
  } catch {
    // 저장소를 못 쓰면 새로 고칠 때 등록한 사업장이 사라질 뿐이다
  }
}

const LEVELS: RegionLevel[] = ['SIDO', 'SGG', 'EMD'];
const inBox = (b: RegionHit['bbox'], lng: number, lat: number) => lng >= b[0] && lng <= b[2] && lat >= b[1] && lat <= b[3];

/** 영역 면적(ha). 사업장 하나 크기에서 쓰는 평면 근사(신발끈 공식). 첫 고리는 바깥, 나머지는 구멍 */
function areaHa(a: Area): number {
  const polys = a.type === 'Polygon' ? [a.coordinates] : a.coordinates;
  let m2 = 0;
  for (const rings of polys) {
    rings.forEach((ring, i) => {
      let s = 0;
      for (let j = 0; j + 1 < ring.length; j++) s += ring[j][0] * ring[j + 1][1] - ring[j + 1][0] * ring[j][1];
      const ringM2 = (Math.abs(s) / 2) * 110574 * 111320 * Math.cos((ring[0][1] * Math.PI) / 180);
      m2 += i === 0 ? ringM2 : -ringM2;
    });
  }
  return Math.round(m2 / 100) / 100;
}

/** 사업장 등록 · 수정 요청을 저장할 모양으로 바꾼다. 잘못된 요청이면 오류 문구 */
function toSite(b: Partial<SiteBody>, base: { id: number; orgId: number; orgName: string }): SiteDetail | string {
  const name = b.name?.trim();
  if (!name) return '사업장 이름을 적어 주세요.';
  const { lat, lng } = b;
  if (typeof lat !== 'number' || typeof lng !== 'number') return '사업장 위치를 지도에서 찍어 주세요.';
  if (b.areaHa != null && !(b.areaHa >= 0)) return '면적은 0 이상의 숫자로 적어 주세요.';
  const ind = b.industryCode ? INDUSTRIES.find(i => i.code === b.industryCode) : undefined;
  if (b.industryCode && !ind) return '없는 업종이에요.';
  // 실제 서버는 좌표가 든 읍면동을 붙인다. 가짜 지역 목록에는 읍면동이 몇 개뿐이라 없으면 시군구 · 시도로 붙인다
  const region = [...REGIONS].sort((x, y) => LEVELS.indexOf(y.level) - LEVELS.indexOf(x.level))
    .find(r => inBox(r.bbox, lng, lat));
  const boundary = b.boundary ?? null;
  return {
    ...base, name, lat, lng,
    regionCode: region?.code ?? null, regionName: region?.fullName ?? null,
    industryCode: ind?.code ?? null, industryName: ind?.name ?? null, energyMode: ind?.energyMode ?? null,
    energySource: ind?.energyMode === 'select' ? (b.energySource ?? null) : null,
    areaHa: b.areaHa ?? (boundary ? areaHa(boundary) : null), hasBoundary: !!boundary, boundary,
    activityNote: b.activityNote?.trim() || null, processText: b.processText ?? null,
    scaleText: b.scaleText ?? null, materialText: b.materialText ?? null,
  };
}

const ok = (data: unknown, status = 200): RawResponse => ({ status, data });
const fail = (status: number, message: string): RawResponse => ({ status, data: { message } });

export async function mockSend(method: string, path: string, body?: unknown): Promise<RawResponse> {
  await new Promise(r => setTimeout(r, 200));
  const me = session();
  const [pathname, query = ''] = path.split('?');
  const params = new URLSearchParams(query);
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
    // 낱말마다 이름에 들어 있어야 한다. level 을 주면 그 단계만
    const words = (params.get('q') ?? '').trim().split(/\s+/).filter(Boolean);
    const level = params.get('level');
    return ok(words.length ? REGIONS.filter(r => words.every(w => r.fullName.includes(w)) && (!level || r.level === level)) : []);
  }
  if (route === 'GET /regions/list') {
    // 한 단계 아래 지역(이름 순). parent 가 없으면 시도
    const parent = REGIONS.find(r => r.code === params.get('parent'));
    const level = parent ? LEVELS[LEVELS.indexOf(parent.level) + 1] : 'SIDO';
    return ok(REGIONS.filter(r => r.level === level && (!parent || r.code.startsWith(parent.code)))
      .sort((x, y) => x.name.localeCompare(y.name, 'ko')));
  }
  if (route === 'GET /layers') return ok(LAYERS);

  if (route === 'GET /reference/industries') {
    const q = (params.get('q') ?? '').trim();
    return ok(q ? INDUSTRIES.filter(i => i.code.startsWith(q) || i.name.includes(q) || i.isicNames?.includes(q)).slice(0, 30) : []);
  }
  if (route === 'GET /reference/diagnosis') return ok(REFERENCE);

  // 사업장: 기업 담당자는 자기 기업 것만. 저장한 값을 화면이 바꾸지 못하게 복사본을 준다
  const sites = loadSites();
  const visible = sites.filter(x => me.role !== 'CORP' || x.orgId === me.org?.id);
  if (route === 'GET /sites') return ok(visible.map(x => ({ ...x, boundary: undefined })));
  if (route === 'POST /sites') {
    const b = (body ?? {}) as Partial<SiteBody>;
    if (me.role !== 'CORP' && b.orgId == null) return fail(400, '사업장을 등록할 기업을 골라 주세요.');
    const org = me.org ?? { id: b.orgId!, name: `기업 ${b.orgId}` };
    const site = toSite(b, { id: Math.max(0, ...sites.map(x => x.id)) + 1, orgId: org.id, orgName: org.name });
    if (typeof site === 'string') return fail(400, site);
    saveSites([...sites, site]);
    return ok(structuredClone(site), 201);
  }
  const siteId = pathname.match(/^\/sites\/(\d+)$/)?.[1];
  const found = siteId ? visible.find(x => x.id === Number(siteId)) : undefined;
  if (siteId && !found) return fail(404, '찾는 사업장이 없어요.');
  if (found && method === 'GET') return ok(structuredClone(found));
  if (found && method === 'PUT') {
    const site = toSite((body ?? {}) as Partial<SiteBody>, found);
    if (typeof site === 'string') return fail(400, site);
    saveSites(sites.map(x => (x.id === found.id ? site : x)));
    return ok(structuredClone(site));
  }
  if (found && method === 'DELETE') {
    saveSites(sites.filter(x => x.id !== found.id));
    return ok(undefined, 204);
  }

  return fail(404, `가짜 API 에 없는 주소예요: ${route}`);
}
