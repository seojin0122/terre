// 개발용 가짜 API. 백엔드가 없을 때 .env 의 VITE_MOCK_API=true 로 켠다(api.ts 의 USE_MOCK, 개발 서버에서만).
// 실제 API 와 같은 경로 · 같은 응답 모양을 흉내 낸다. 탭을 닫으면 지워지는 sessionStorage 에
// "누구로 로그인했는지"(이메일), 접속 토큰이 끝나는 시각, 가입한 계정의 내 정보, 등록한 사업장,
// 보고서에 저장한 근거 · 못 채운 이유와 올린 파일 이름 · 크기(파일 내용은 저장하지 않는다)만 적어 둔다.
// 토큰 · 비밀번호는 저장하지 않는다.
// 그래서 가짜 API 로그인은 비밀번호를 검사하지 않는다(비어 있지만 않으면 통과).
//
// 가짜 API 목록 (검색: "[가짜 API]" 는 지워도 되는 가짜 응답, "TODO(API 협의)" 는 백엔드와 맞출 가정)
// | 주소                    | 실제 담당     | 상태     |
// | POST /auth/login        | #30 이성훈    | 미협의   |
// | POST /auth/logout       | #30 이성훈    | 미협의   |
// | POST /auth/refresh      | #30 이성훈    | 반영(!32) |
// | GET  /me                | #30 이성훈    | 미협의   |
// | POST /auth/signup       | #30 이성훈    | 미협의   |
// | GET  /frameworks        | #79 이성훈    | 반영(FrameworkController) |
// | PUT  /me/onboarding     | #30 이성훈    | 미협의   |
// | PUT  /me/frameworks     | #101 이성훈   | 미협의   |
// | GET  /regions           | #44 이성훈    | 미협의   |
// | GET  /regions/list      | #44 이성훈    | 미협의   |
// | GET  /regions/{code}    | #44 이성훈    | 미협의   |
// | GET  /regions/summary   | #44 이성훈    | 미협의   |
// | GET  /regions/species   | 미정          | 미협의   |
// | GET  /layers            | 미정          | 미협의   |
// | GET  /reference/industries | 미정       | 미협의   |
// | GET  /reference/diagnosis  | 미정       | 미협의   |
// | GET  /sites, POST /sites, GET · PUT · DELETE /sites/{id} | #31 이성훈 | 미협의 |
// | GET  /sites/{id}/nearby  | #45 이성훈    | 미협의   |
// | POST /sites/{id}/assessments, GET /sites/{id}/assessments/latest | #46 이성훈 | 미협의 |
// | GET  /report/frameworks | #59 이성훈    | 미협의   |
// | GET  /report/summary    | #59 이성훈    | 미협의   |
// | GET  /report/items      | 미정          | 미협의   |
// | PUT  /report/items/{id}/evidence    | #60 이성훈 | 미협의 |
// | PUT  /report/items/{id}/explanation | #60 이성훈 | 미협의 |
// | POST /uploads           | #60 이성훈    | 미협의   |
// | POST · GET /uploads/{id}/screenings, GET /screenings/{id}(/pages/{p}), .../range-evidence | #135 · #146 백승학 | 반영(PdfAnalysisController) |
// | POST /report/exports, GET /report/exports/{id} | #71 · #85 이성훈 | 미협의 |
// | GET  /projects, GET /projects/customers, POST /projects | #103 이성훈 | 미협의 |
// | GET  /projects/{id}, GET /projects/{id}/observations/points | #103 이성훈 | 미협의 |
// | POST /projects/{id}/observations | #62 백승학 | 미협의 |
// | POST /admin/isic5-mappings, GET .../versions, POST .../{id}/activate | #107 백승학 | 반영(!81) |
// | POST /admin/frameworks, PUT /admin/frameworks/{code} | #16 이성훈 | 반영(!99) |
// | GET  /admin/frameworks  | 미정(#16 후속 요청) | 미협의 |
// | GET · PUT /admin/service-settings | #97 | 반영(!103) |
//   무료 열람 범위는 진단 결과(POST · GET .../assessments)와 활동 추천(GET /assessments/{id}/actions) 조회에 적용한다(#98)

import { mockHexParams, mockHexResult } from './mockHex';
import { mockIndustryMapping } from './mockIndustryMapping';
import {
  PASSWORD_MIN_LENGTH,
  UPLOAD_EXTENSIONS,
  uploadMaxBytes,
  ISIC5_MAPPING_MAX_BYTES,
  type Area,
  type Assessment,
  type DiagnosisReference,
  OBSERVATION_UPLOAD,
  type AdminFramework,
  type Framework,
  type FrameworkRegisterRequest,
  type FrameworksRequest,
  type ObservationGrade,
  type ObservationPoints,
  type ObservationUploadRejected,
  type ObservationUploadSaved,
  type Project,
  type ProjectDetail,
  type ProjectCreateRequest,
  type ProjectCustomer,
  type IndustryHit,
  type IndustryMappingPreview,
  type IndustryMappingUpload,
  type IndustryMappingVersion,
  type LoginRequest,
  type MapLayers,
  type Me,
  type NearbyArea,
  type OnboardingRequest,
  type Pressure,
  type PressureLevel,
  type ProtectedOverlap,
  type RawResponse,
  type RegionDetail,
  type RegionHit,
  type RegionLevel,
  type EvidenceClass,
  type EvidenceInput,
  type ExplanationInput,
  type ExplanationKind,
  type ItemEvidence,
  type ItemExplanation,
  type ItemStatus,
  type ExportInput,
  type ReportExport,
  type ReportExportStatus,
  type ReportFormat,
  type ReportItem,
  type ReportSummary,
  type SignupRequest,
  type SiteBody,
  type SiteDetail,
  type SiteNearby,
  type Role,
  type ServiceSettings,
  type SpeciesCard,
  DEFAULT_SPECIES_FIELDS,
  type UploadedFile,
} from './api';
import { mockDiagnosisIssues } from './mockDiagnosisIssues';
import { mockScreeningRoute, type MockUpload } from './mockScreening';
import { mockActionPlan, sortMockActions } from './mockActions';
import type { ActionPlan, ActionPreparation, ActionSort, InquiryInput } from './actionPanel';
import { decodeCsv, parseObservationCsv, type ObservationCsvRow, type ObservedPrecision } from './observationCsv';

/** 처음부터 있는 계정. 첫 설정을 이미 마쳤다 */
export const MOCK_ACCOUNTS: Me[] = [
  { id: 1, email: 'corp@terre.dev', name: '김기업', role: 'CORP', org: { id: 10, name: '테르전자' }, onboarded: true },
  { id: 2, email: 'consultant@terre.dev', name: '이컨설', role: 'CONSULTANT', org: null, onboarded: true },
  { id: 3, email: 'admin@terre.dev', name: '박관리', role: 'ADMIN', org: null, onboarded: true },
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
  { code: '4615031000', name: '별량면', fullName: '전라남도 순천시 별량면', level: 'EMD', bbox: [127.38, 34.83, 127.5, 34.93] },
  { code: '4615051000', name: '도사동', fullName: '전라남도 순천시 도사동', level: 'EMD', bbox: [127.47, 34.92, 127.53, 34.97] },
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
  // 미연결 응답 검사용 합성 업종. 실제 기준표의 업종/연계 정보가 아니다.
  ['99998', '합성 검사용 19후보 업종', null, null, false, 0, null],
  ['99999', '합성 검사용 미연결 업종', null, null, false, 0, null],
] as const).map(([code, name, isicCodes, isicNames, multiIsic, encoreRows, energyMode]) => ({
  code, name, isicCodes, isicNames, multiIsic, encoreRows, energyMode, industryMapping: mockIndustryMapping(code),
}));

// 지역 자연 현황 예시(화면 확인용 어림값). 종 이름 · 등급은 실제 멸종위기 야생생물 목록 그대로이고, 사진은 넣지 않는다.
// source 는 국가생물종목록 원본 열을 흉내 낸 합성 값(목 · 과)이다. 키는 아래 MOCK_SOURCE_FIELDS 의 합성 키
type MockSpecies = { koreanName: string; scientificName: string; taxonGroup: string; grade: string; source: [string, string] };
const SPECIES: Record<string, MockSpecies> = {
  s1: { koreanName: '수달', scientificName: 'Lutra lutra', taxonGroup: '포유류', grade: 'I', source: ['식육목', '족제비과'] },
  s2: { koreanName: '저어새', scientificName: 'Platalea minor', taxonGroup: '조류', grade: 'I', source: ['사다새목', '저어새과'] },
  s3: { koreanName: '산양', scientificName: 'Naemorhedus caudatus', taxonGroup: '포유류', grade: 'I', source: ['소목', '소과'] },
  s4: { koreanName: '흑두루미', scientificName: 'Grus monacha', taxonGroup: '조류', grade: 'II', source: ['두루미목', '두루미과'] },
  s5: { koreanName: '검은머리갈매기', scientificName: 'Saundersilarus saundersi', taxonGroup: '조류', grade: 'II', source: ['도요목', '갈매기과'] },
  s6: { koreanName: '삵', scientificName: 'Prionailurus bengalensis', taxonGroup: '포유류', grade: 'II', source: ['식육목', '고양이과'] },
  s7: { koreanName: '담비', scientificName: 'Martes flavigula', taxonGroup: '포유류', grade: 'II', source: ['식육목', '족제비과'] },
  s8: { koreanName: '하늘다람쥐', scientificName: 'Pteromys volans', taxonGroup: '포유류', grade: 'II', source: ['설치목', '청서과'] },
};
/** 지역 코드 → [고도 최저 · 최고 · 평균(m)], 겹치는 보호지역 [번호, 종류, 종류 이름, 이름, 겹친 면적 km²], 관측 기록이 있는 종 */
const NATURE: Record<string, { elev: [number, number, number]; areas: [number, string, string, string, number][]; species: string[] }> = {
  '46150': { elev: [0, 884, 112], areas: [[1, 'WETLAND', '습지보호지역', '순천만 습지보호지역', 28.0], [2, 'PROVINCIAL_PARK', '도립공원', '조계산 도립공원', 27.4]], species: ['s1', 's2', 's4', 's5', 's6', 's7'] },
  '4615025000': { elev: [0, 386, 48], areas: [[1, 'WETLAND', '습지보호지역', '순천만 습지보호지역', 9.6]], species: ['s1', 's2', 's4', 's5'] },
  '4615031000': { elev: [0, 410, 61], areas: [[1, 'WETLAND', '습지보호지역', '순천만 습지보호지역', 14.2]], species: ['s2', 's4', 's6'] },
  '4615051000': { elev: [2, 95, 14], areas: [[1, 'WETLAND', '습지보호지역', '순천만 습지보호지역', 2.1]], species: [] },
  '51810': { elev: [190, 1708, 640], areas: [[3, 'NATIONAL_PARK', '국립공원', '설악산 국립공원', 162.5], [4, 'BAEKDUDAEGAN', '백두대간보호지역', '백두대간보호지역', 95.3]], species: ['s1', 's3', 's7', 's8'] },
  '5181035000': { elev: [230, 1708, 720], areas: [[3, 'NATIONAL_PARK', '국립공원', '설악산 국립공원', 120.4]], species: ['s3', 's8'] },
};

/** 범위(bbox)로 어림한 면적(km²). 실제 경계는 범위보다 작아서 0.55 를 곱한다 */
const bboxKm2 = (b: RegionHit['bbox']) => (b[2] - b[0]) * 111.32 * Math.cos((((b[1] + b[3]) / 2) * Math.PI) / 180) * (b[3] - b[1]) * 110.574 * 0.55;
const round2 = (v: number) => Math.round(v * 100) / 100;

/** 지역(여러 곳이면 합친 구역) 자연 현황 요약. 잘못된 요청이면 [상태, 오류 문구] */
function regionDetail(codes: string[]): RegionDetail | [number, string] {
  const rows = codes.map(c => REGIONS.find(r => r.code === c));
  if (!rows.length || rows.some(r => !r)) return [404, '찾는 지역이 없습니다.'];
  const rs = rows as RegionHit[];
  if (rs.length > 20) return [400, '한 번에 20곳까지 함께 고를 수 있습니다.'];
  if (rs.length > 1 && rs.some(r => r.level !== 'EMD')) return [400, '여러 곳은 읍면동끼리 함께 고를 수 있습니다.'];
  const area = round2(rs.reduce((a, r) => a + bboxKm2(r.bbox), 0));
  const nature = rs.map(r => NATURE[r.code]).filter(Boolean);
  // 같은 보호지역이 여러 읍면동에 걸치면 한 건으로 묶고 겹친 면적은 더한다
  const byId = new Map<number, ProtectedOverlap>();
  nature.flatMap(n => n.areas).forEach(([id, kind, kindName, name, km2]) => {
    const p = byId.get(id) ?? { id, kind, kindName, name, overlapKm2: 0, shareOfRegion: 0, source: '가짜 데이터', asOf: null };
    p.overlapKm2 = round2(p.overlapKm2 + km2);
    p.shareOfRegion = round2(p.overlapKm2 / area);
    byId.set(id, p);
  });
  const areas = [...byId.values()].sort((x, y) => y.overlapKm2 - x.overlapKm2);
  const unionKm2 = round2(areas.reduce((a, p) => a + p.overlapKm2, 0));
  const sp = [...new Set(nature.flatMap(n => n.species))].map(k => SPECIES[k]);
  const names = rs.map(r => r.name);
  const name = rs.length === 1 ? rs[0].name : names.length <= 3 ? names.join(' · ') : `${names[0]} 외 ${names.length - 1}곳`;
  const parent = rs.length > 1 ? REGIONS.find(r => rs[0].code.startsWith(r.code) && r.level === 'SGG') : undefined;
  const box: RegionHit['bbox'] = [Math.min(...rs.map(r => r.bbox[0])), Math.min(...rs.map(r => r.bbox[1])),
    Math.max(...rs.map(r => r.bbox[2])), Math.max(...rs.map(r => r.bbox[3]))];
  return {
    code: rs[0].code, name, fullName: rs.length === 1 ? rs[0].fullName : `${parent?.fullName ?? ''} ${name}`.trim(),
    level: rs[0].level, parentCode: parent?.code ?? null, codes: rs.map(r => r.code), bbox: box,
    center: [(box[0] + box[2]) / 2, (box[1] + box[3]) / 2], areaKm2: area, boundarySource: '가짜 데이터',
    elevation: nature.length ? {
      minM: Math.min(...nature.map(n => n.elev[0])), maxM: Math.max(...nature.map(n => n.elev[1])),
      meanM: Math.round(nature.reduce((a, n) => a + n.elev[2], 0) / nature.length), source: '가짜 데이터',
    } : null,
    protectedLayer: true, protectedAreas: areas,
    protectedTotal: { designations: areas.length, overlapKm2: unionKm2, shareOfRegion: round2(unionKm2 / area) },
    species: {
      endangeredCount: sp.length, grade1: sp.filter(s => s.grade === 'I').length, grade2: sp.filter(s => s.grade === 'II').length,
      lastObservedYear: sp.length ? 2025 : null, source: '가짜 데이터',
      note: sp.length
        ? '종 관측 기록 기준입니다. 정확한 위치는 보여 주지 않습니다.'
        : '이 지역에 올라온 멸종위기종 관측 기록이 없습니다. 조사 범위가 확인된 자료가 아니라서 서식하지 않는다는 뜻은 아닙니다.',
    },
  };
}

/**
 * 보호종 사진 카드: 고른 지역(여러 곳이면 합친 구역)의 관측 기록에서 멸종위기 등급 순 5종.
 * 서버(SpeciesDisplaySelection.project)처럼 보는 사람 역할의 표시 설정에서 뺀 기본 항목은 키째 빼고,
 * 고른 항목을 displayFields 로 고른 순서대로 붙인다. 설정이 손상됐으면 카드를 빈 객체로 보낸다
 */
function speciesCards(codes: string[], role: Role): SpeciesCard[] {
  const { settings, valid } = loadServiceSettings();
  const selected = settings.speciesFieldsByRole[role as keyof ServiceSettings['speciesFieldsByRole']] ?? [];
  const labels = new Map(MOCK_SPECIES_FIELDS.map(f => [f.key, f.label]));
  return [...new Set(codes.flatMap(c => NATURE[c]?.species ?? []))]
    .map(k => ({ ktsn: k, ...SPECIES[k] }))
    .sort((x, y) => x.grade.localeCompare(y.grade) || x.koreanName.localeCompare(y.koreanName, 'ko'))
    .slice(0, 5)
    .map(({ source, ...s }): SpeciesCard => {
      if (!valid) return {};
      const values: Record<string, string | null> = {
        ktsn: s.ktsn, koreanName: s.koreanName, scientificName: s.scientificName, taxonGroup: s.taxonGroup,
        [MOCK_SOURCE_FIELDS[0].key]: source[0], [MOCK_SOURCE_FIELDS[1].key]: source[1],
      };
      const card: SpeciesCard = { ...s, photoUrl: null, photoCredit: null, photoPage: null };
      for (const key of DEFAULT_SPECIES_FIELDS) if (!selected.includes(key)) delete card[key as keyof SpeciesCard];
      card.displayFields = selected.map(key => ({ key, label: labels.get(key) ?? key, value: values[key] ?? null }));
      return card;
    });
}

/** [가짜 API] 표시를 허용한 국가생물종목록 원본 열(합성). 실제 서버는 species_source_column 에서 source.<20자리 hex> 키를 준다 */
const MOCK_SOURCE_FIELDS = [
  { key: 'source.00000000000000000a01', label: '목' },
  { key: 'source.00000000000000000a02', label: '과' },
];
const MOCK_SPECIES_FIELDS = [
  { key: 'ktsn', label: '종 번호' }, { key: 'koreanName', label: '국명' },
  { key: 'scientificName', label: '학명' }, { key: 'taxonGroup', label: '분류군' },
  ...MOCK_SOURCE_FIELDS,
];

/** [가짜 API] 관리자 서비스 설정(#97). 값이 JSON 으로 읽히지 않으면 서버의 손상된 설정(INVALID)처럼 다룬다 */
const SERVICE_SETTINGS_KEY = 'terre.mock.serviceSettings';
type StoredSettings = Omit<ServiceSettings, 'availableSpeciesFields' | 'status'>;
const defaultFields = () => ({ CORP: [...DEFAULT_SPECIES_FIELDS], CONSULTANT: [...DEFAULT_SPECIES_FIELDS], ADMIN: [...DEFAULT_SPECIES_FIELDS] });

function loadServiceSettings(): { settings: StoredSettings; valid: boolean } {
  const raw = read(SERVICE_SETTINGS_KEY);
  // 설정이 없으면 서버 기본값: 전체 무료(제한을 켜면 FIRST 상위 3건) · 역할마다 기본 4개
  if (raw == null) return { settings: { paywallEnabled: false, freeIssueGroups: ['FIRST'], freeIssueLimit: 3, speciesFieldsByRole: defaultFields() }, valid: true };
  try {
    const s = JSON.parse(raw) as StoredSettings;
    if (serviceSettingsProblem(s)) throw new Error('invalid');
    return { settings: s, valid: true };
  } catch {
    // 서버처럼 손상된 정책은 무료 기업에 닫고(제한 켜짐 · 0건), 표시 항목은 비운다
    return { settings: { paywallEnabled: true, freeIssueGroups: [], freeIssueLimit: 0, speciesFieldsByRole: { CORP: [], CONSULTANT: [], ADMIN: [] } }, valid: false };
  }
}

/** 서버 검증(FreeIssuePolicy.validated · SpeciesDisplaySettings.validate)과 같은 순서 · 같은 문구. 문제가 없으면 null */
function serviceSettingsProblem(b: unknown): RawResponse | null {
  if (!b || typeof b !== 'object') return fail(400, '요청 값이 올바르지 않습니다.', 'INVALID_REQUEST');
  const req = b as Partial<Record<keyof StoredSettings, unknown>>;
  const groups = req.freeIssueGroups;
  const limit = req.freeIssueLimit;
  const groupsOk = Array.isArray(groups) && groups.length > 0
    && groups.every(g => ['ALL', 'FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE'].includes(g as string))
    && new Set(groups).size === groups.length && (!groups.includes('ALL') || groups.length === 1);
  if (typeof req.paywallEnabled !== 'boolean' || typeof limit !== 'number' || !Number.isInteger(limit) || limit < 0 || limit > 1000 || !groupsOk) {
    return fail(400, '무료 그룹과 0~1,000 범위의 정수 건수를 확인해 주세요.', 'INVALID_REQUEST');
  }
  const roles = req.speciesFieldsByRole as Record<string, unknown> | null | undefined;
  const allowed = new Set(MOCK_SPECIES_FIELDS.map(f => f.key));
  const rolesOk = !!roles && typeof roles === 'object'
    && Object.keys(roles).sort().join() === 'ADMIN,CONSULTANT,CORP'
    && Object.values(roles).every(v => Array.isArray(v) && v.every(k => allowed.has(k as string)) && new Set(v).size === v.length);
  if (!rolesOk) return fail(400, '역할별 표시 항목을 허용 목록에서 골라 주세요.', 'INVALID_REQUEST');
  return null;
}

function serviceSettingsView(): ServiceSettings {
  const { settings, valid } = loadServiceSettings();
  return { ...settings, availableSpeciesFields: MOCK_SPECIES_FIELDS, status: valid ? 'AVAILABLE' : 'INVALID' };
}

/** 집계 반경 · 민감지역 판정 반경 · 보호종 수를 보여 줄 가장 작은 반경(m). 2차 멘토링: 5 km 로 시작, 1 km 종 표시는 지양 */
const RADII_M = [1000, 5000, 10000];
const CORE_RADIUS_M = 5000;
const SPECIES_MIN_RADIUS_M = 5000;

/**
 * 사업장 주변 집계(화면 확인용 어림값). 사업장이 든 지역(과 그 위 지역)의 보호지역 예시를 쓰고,
 * 거리는 사업장 · 보호지역 번호로 정한 고정 값이라 같은 사업장은 늘 같은 결과가 나온다
 */
function siteNearby(site: SiteDetail): SiteNearby {
  const codes = Object.keys(NATURE).filter(c => site.regionCode?.startsWith(c));
  const seen = new Map<number, NearbyArea>();
  codes.flatMap(c => NATURE[c].areas).forEach(([id, kind, kindName, name, km2]) => {
    if (seen.has(id)) return;
    const raw = ((site.id * 7919 + id * 104729) % 9000) + 200;
    const distanceM = raw < 900 ? 0 : raw;
    const overlapM2 = Object.fromEntries(RADII_M.map(r => {
      const reach = Math.max(0, r - distanceM);
      return [String(r), Math.round(Math.min(km2 * 1e6, Math.PI * reach * reach * 0.3))];
    }));
    seen.set(id, { id, kind, kindName, name, distanceM, inside: distanceM === 0, overlapM2, source: '가짜 데이터' });
  });
  const areas = [...seen.values()].filter(a => a.distanceM <= RADII_M[RADII_M.length - 1]).sort((a, b) => a.distanceM - b.distanceM);
  const sensitive = new Set(LAYERS.layers.filter(l => l.sensitiveArea).map(l => l.code));
  const sp = [...new Set(codes.flatMap(c => NATURE[c].species))].map(k => SPECIES[k]);
  return {
    siteId: site.id, radiiM: RADII_M, coreRadiusM: CORE_RADIUS_M,
    protectedAreas: areas, sensitiveAreas: areas.filter(a => sensitive.has(a.kind)),
    protectedUnionM2: Object.fromEntries(RADII_M.map(r => [String(r), areas.reduce((t, a) => t + (a.overlapM2[String(r)] ?? 0), 0)])),
    // 반경이 크면 더 많은 종이 든다고 어림한다(작은 반경은 위치를 짐작할 수 있어 내지 않는다)
    species: RADII_M.filter(r => r >= SPECIES_MIN_RADIUS_M).map((r, i) => {
      const n = sp.slice(0, Math.max(0, sp.length - 1 + i));
      return { radiusM: r, total: n.length, grade1: n.filter(x => x.grade === 'I').length, grade2: n.filter(x => x.grade === 'II').length };
    }),
    speciesMinRadiusM: SPECIES_MIN_RADIUS_M, sources: ['가짜 데이터'],
    protectedLayer: true, sensitiveLayer: true, speciesLayer: true,
  };
}

// 압력 13개: ENCORE 의 공개 압력 분류를 우리말로 옮긴 예시 이름 · 코드(실제 이름 · 코드는 서버의 대조표에서 온다)
const PRESSURES: [string, string, string][] = [
  ['P01', '육지 이용 면적', '토지 · 해양 이용 변화'],
  ['P02', '담수 이용 면적', '토지 · 해양 이용 변화'],
  ['P03', '해저 이용 면적', '토지 · 해양 이용 변화'],
  ['P04', '용수 사용량', '자원 이용'],
  ['P05', '생물 자원 채취', '자원 이용'],
  ['P06', '비생물 자원 채취', '자원 이용'],
  ['P07', '온실가스 배출', '기후 변화'],
  ['P08', '대기오염물질 배출', '오염'],
  ['P09', '물 · 흙의 독성물질 배출', '오염'],
  ['P10', '물 · 흙의 영양물질 배출', '오염'],
  ['P11', '고형 폐기물 발생', '오염'],
  ['P12', '소음 · 빛 등 교란', '오염'],
  ['P13', '침입 외래종 유입', '침입 외래종'],
];
const LEVEL_POOL: PressureLevel[] = ['VH', 'H', 'M', 'L', 'VL', 'NA', 'ND', 'M', 'L'];

/** 업종(· 발전원)마다 늘 같은 압력 수준(화면 확인용으로 지어낸 값. 대조표 값이 아니다) */
function mockPressures(industryCode: string, energySource: string | null): Pressure[] {
  const seed = [...`${industryCode}:${energySource ?? ''}`].reduce((a, ch) => (a * 31 + ch.charCodeAt(0)) % 100003, 7);
  return PRESSURES.map(([code, name, driver], i) => ({
    code, name, driver, level: LEVEL_POOL[(seed + i * 7919) % LEVEL_POOL.length], levelLabel: null, source: '가짜 데이터',
  }));
}

const ASSESS_KEY = 'terre.mock.assessments';
/** 진단 한 번: 결과와, 그때의 사업장 정보(바뀌었는지 비교용) */
type MockAssessment = Assessment & { siteId: number; snapshot: string; invalidated?: boolean; actionPlan?: ActionPlan };

function loadAssessments(): MockAssessment[] {
  try {
    return JSON.parse(sessionStorage.getItem(ASSESS_KEY) ?? '[]') as MockAssessment[];
  } catch {
    return [];
  }
}

function saveAssessments(rows: MockAssessment[]) {
  try {
    sessionStorage.setItem(ASSESS_KEY, JSON.stringify(rows));
  } catch {
    // 저장소를 못 쓰면 새로 고칠 때 진단 기록이 사라질 뿐이다
  }
}

/** V9 입력 버전 트리거의 비교 필드. 계산식 사용 여부와 무관하게 입력이 바뀌면 과거 진단이다. */
const snapshotOf = (s: SiteDetail) => JSON.stringify([
  s.orgId, s.industryCode, s.energySource, s.areaHa, s.activityNote, s.processText, s.scaleText, s.materialText,
  s.lat, s.lng, s.boundary,
]);

/** 응답 모양으로(비교용 값은 빼고, 지금 사업장 정보와 다르면 stale). 무료 열람 범위는 조회할 때만 적용하고 저장된 진단은 바꾸지 않는다 */
function toAssessment(a: MockAssessment, site: SiteDetail, me: Me): Assessment {
  const stale = !!a.invalidated || a.snapshot !== snapshotOf(site);
  // 제한 여부 · 정책은 한 번만 읽어 이슈와 issueLimit 을 같은 값으로 만든다
  const access = freeIssueAccess(a.issues, me, site.orgId);
  return structuredClone({
    id: a.id, createdAt: a.createdAt, input: a.input, summary: a.summary, pressures: a.pressures,
    issues: visibleIssues(a.issues, access), issueLimit: access?.limit ?? null, tableVersions: a.tableVersions,
    stale, staleReason: stale ? '진단한 뒤 사업장 정보가 바뀌었습니다.' : null,
    site: { id: site.id, orgId: site.orgId, name: site.name }, actionSnapshotAvailable: a.actionPlan != null,
  });
}

/** [가짜 API] 기업 플랜. 실제 서버는 DB 의 기업 플랜을 읽는다. sessionStorage['terre.mock.orgPlans'] 에 {"10":"PRO"} 처럼 넣어 바꾸고, 없으면 FREE */
const ORG_PLANS_KEY = 'terre.mock.orgPlans';
function orgPlan(orgId: number | null | undefined): 'FREE' | 'PRO' {
  try {
    return (JSON.parse(read(ORG_PLANS_KEY) ?? '{}') as Record<string, string>)[String(orgId)] === 'PRO' ? 'PRO' : 'FREE';
  } catch {
    return 'FREE';
  }
}

/**
 * [가짜 API] 무료 열람 제한. null 이면 제한 없이 전부 연다(PRO 기업 · 컨설턴트 · 관리자 · 제한 꺼짐).
 * open 은 내용을 여는 이슈(저장 순서 = 순위의 위치), limit 은 응답의 issueLimit(0 이어도 제한 상태다).
 * 팀 97 IssueAccessService.select 와 같은 규칙: 제한을 켠 FREE 기업 담당자만 해당 없음을 빼고 고른 그룹에서 순위 순으로 건수만큼 연다.
 * 손상된 정책은 FREE 기업에 아무것도 열지 않는다
 */
function freeIssueAccess(issues: unknown, me: Me, orgId: number | null | undefined): { open: Set<number>; limit: number } | null {
  if (me.role !== 'CORP' || orgPlan(orgId) !== 'FREE') return null;
  const { settings, valid } = loadServiceSettings();
  if (valid && !settings.paywallEnabled) return null;
  if (!valid || !Array.isArray(issues)) return { open: new Set(), limit: 0 };
  const groups: string[] = settings.freeIssueGroups;
  const open = issues.flatMap((row, index) => {
    const group = (row as { group?: unknown } | null)?.group;
    return typeof group === 'string' && group !== 'NOT_RELEVANT' && (groups.includes('ALL') || groups.includes(group)) ? [index] : [];
  });
  return { open: new Set(open.slice(0, settings.freeIssueLimit)), limit: settings.freeIssueLimit };
}

/** 유료에서만 보내는 이슈 상세(기능명세 D17 근거 원자료 · 신뢰도 세부). 완성본 AssessmentResultService.view 와 같다 */
const PAID_ISSUE_DETAIL = ['product', 'locationNote', 'evidence'];

/**
 * 잠긴 이슈는 순위 · 그룹만 보낸다(완성본 Issue.Locked). 무료로 연 이슈도 이름 · 그룹 · 압력 수준 · 신뢰도 같은 미리보기만 두고
 * 유료 상세(PAID_ISSUE_DETAIL)는 뺀다. 제한이 없으면 저장된 그대로 보낸다
 */
function visibleIssues(issues: unknown, access: { open: Set<number> } | null): unknown {
  if (access == null || !Array.isArray(issues)) return issues;
  return issues.map((row, index) => {
    if (!access.open.has(index)) return { rank: index + 1, locked: true, group: (row as { group?: unknown } | null)?.group ?? null };
    const preview = { ...(row as Record<string, unknown>) };
    for (const key of PAID_ISSUE_DETAIL) delete preview[key];
    return preview;
  });
}

function runAssessment(site: SiteDetail): MockAssessment | string {
  const ind = INDUSTRIES.find(i => i.code === site.industryCode);
  if (!ind) return '업종을 먼저 골라 주세요.';
  if (ind.energyMode === 'select' && !site.energySource) return '발전원을 골라 주세요.';
  const all = loadAssessments();
  const a: MockAssessment = {
    id: Math.max(0, ...all.map(x => x.id)) + 1, siteId: site.id, snapshot: snapshotOf(site),
    createdAt: new Date().toISOString(), stale: false, staleReason: null,
    input: { industryCode: ind.code, industryName: ind.name, processText: site.processText, scaleText: site.scaleText, materialText: site.materialText },
    summary: {
      industry: {
        code: ind.code, name: ind.name, isicCodes: ind.isicCodes, multiIsic: ind.multiIsic,
        multiActivity: (ind.encoreRows ?? 0) >= 2 && ind.energyMode !== 'auto',
        energySource: ind.energyMode === 'select' ? site.energySource : null,
        industryMapping: structuredClone(ind.industryMapping ?? null),
      },
    },
    pressures: mockPressures(ind.code, ind.energyMode === 'select' ? site.energySource : null),
    issues: mockDiagnosisIssues(),
    tableVersions: [{ label: '가짜 대조표' }],
  };
  a.actionPlan = mockActionPlan(a);
  saveAssessments([...all, a]);
  return a;
}

const REFERENCE: DiagnosisReference = {
  energySources: [
    ['E01', '바이오매스 발전'], ['E02', '지열 발전'], ['E03', '수력 발전'], ['E04', '화석연료 발전'], ['E05', '해양에너지 발전'],
    ['E06', '원자력 발전'], ['E07', '태양광 발전'], ['E08', '풍력 발전'], ['E09', '송배전'],
  ].map(([code, name]) => ({ code, name })),
};

const SITES_KEY = 'terre.mock.sites';
const SITE_SEQ_KEY = 'terre.mock.siteSeq';

// 공시 기준 목록: 기능명세 16·20행. 코드는 기준 데이터(framework.code)와 같다. ISSB · KSSB 는 확인 후 추가
// 관리자 공시 기준 화면(#17)이 등록 · 수정하므로 sessionStorage 에 둔다. 처음에는 아래 예시 값이다
const DEFAULT_FRAMEWORKS: AdminFramework[] = [
  { code: 'TNFD', name: 'TNFD 자연 관련 재무 공시', version: '2023', sort: 1 },
  { code: 'GRI101', name: 'GRI 101 생물다양성', version: '2024', sort: 2 },
  { code: 'ESRS_E4', name: 'ESRS E4 생물다양성과 생태계', version: '2023', sort: 3 },
  { code: 'CDSB', name: 'CDSB 생물다양성 적용 지침', version: '2021', sort: 4 },
];
const FRAMEWORKS_KEY = 'terre.mock.frameworks';

const SESSION_KEY = 'terre.mock.email';
/** 접속 토큰이 끝나는 시각(ms). 지나면 일반 API 가 401 → api.ts 가 /auth/refresh 로 다시 받는다 */
const ACCESS_UNTIL_KEY = 'terre.mock.accessUntil';
// [가짜 API] 실제 접속 토큰은 30분. 재발급을 개발 서버에서 바로 보려고 1분으로 줄였다
const ACCESS_TTL_MS = 60_000;
const ACCOUNTS_KEY = 'terre.mock.accounts';
/** 기업이 첫 설정에서 고른 공시 기준(org_framework). { 기업 id: 코드[] } */
const ORG_FRAMEWORKS_KEY = 'terre.mock.orgFrameworks';

// [가짜 API] 예시 값: 처음부터 있는 기업(테르전자)이 고른 공시 기준. CDSB 는 근거항목이 0개인 경우를 보려고 넣었다
const DEFAULT_ORG_FRAMEWORKS: Record<number, string[]> = { 10: ['TNFD', 'GRI101', 'CDSB'] };

// [가짜 API] 예시 값: 공시 기준별 근거 준비 수준(기업 전체, 근거항목 수). 숫자는 화면 확인용으로 지어낸 것
const REPORT_SUMMARY: Record<string, Omit<ReportSummary, 'framework' | 'responseRate'>> = {
  TNFD: { totalItems: 14, met: 5, explained: 2, unmet: 7, evidenceClass: { SECURED: 6, OBTAINABLE: 5, CORP_INPUT: 3 }, updatedAt: '2026-10-17T09:30:00+09:00' },
  GRI101: { totalItems: 12, met: 3, explained: 1, unmet: 8, evidenceClass: { SECURED: 4, OBTAINABLE: 3, CORP_INPUT: 5 }, updatedAt: '2026-10-15T14:10:00+09:00' },
  ESRS_E4: { totalItems: 16, met: 2, explained: 0, unmet: 14, evidenceClass: { SECURED: 3, OBTAINABLE: 6, CORP_INPUT: 7 }, updatedAt: '2026-10-12T11:00:00+09:00' },
  CDSB: { totalItems: 0, met: 0, explained: 0, unmet: 0, evidenceClass: { SECURED: 0, OBTAINABLE: 0, CORP_INPUT: 0 }, updatedAt: null },
};
/** 관리자가 새로 등록한 공시 기준(#17)처럼 예시 값이 없는 기준은 근거항목 0개로 본다 */
const EMPTY_REPORT_ROW: Omit<ReportSummary, 'framework' | 'responseRate'> = {
  totalItems: 0, met: 0, explained: 0, unmet: 0, evidenceClass: { SECURED: 0, OBTAINABLE: 0, CORP_INPUT: 0 }, updatedAt: null,
};

// [가짜 API] 예시 값: 근거항목 이름 · 영역 · 필요한 자료 · 충족일 때 보여 줄 근거. 공시 기준마다 앞에서부터 totalItems 개를 쓴다
// 이름과 값은 화면 확인용으로 지어낸 것
/** num 이 있으면 숫자 근거로 내려준다. 작은 소수 · 빈 글 값처럼 화면이 놓치기 쉬운 경우를 일부러 넣었다 */
const ITEM_BASE: { name: string; pillar: string; requiredData: string; value: string; num?: { value: number; unit: string } }[] = [
  { name: '사업장과 보호지역의 거리', pillar: '전략', requiredData: '사업장 위치', value: '가장 가까운 보호지역까지 1.2km' },
  { name: '사업장 주변 멸종위기종 분포', pillar: '전략', requiredData: '사업장 위치 · 분석 반경', value: '반경 안 멸종위기종 3종' },
  { name: '토지 이용 변화 면적', pillar: '지표와 목표', requiredData: '사업장 영역', value: '', num: { value: 0.0004, unit: 'ha' } },
  { name: '생태계 상태 지표', pillar: '지표와 목표', requiredData: '자연 진단 결과', value: '생태계 상태 보통' },
  { name: '자연 관련 위험 식별 절차', pillar: '위험 관리', requiredData: '자연 진단 결과', value: '자연 진단으로 압력 요인 5개 식별' },
  { name: '생태계 서비스 의존도', pillar: '전략', requiredData: '업종 · 자연 진단 결과', value: '수자원 의존도 높음' },
  { name: '수자원 취수량', pillar: '지표와 목표', requiredData: '연간 취수량(㎥)', value: '연 12,400㎥', num: { value: 12400.5, unit: '㎥' } },
  { name: '복원 · 보전 활동 실적', pillar: '지표와 목표', requiredData: '실행 프로젝트 기록', value: '하천 정화 활동 2회' },
  { name: '침입외래종 관리', pillar: '위험 관리', requiredData: '모니터링 기록', value: '분기마다 점검' },
  { name: '오염물질 배출량', pillar: '지표와 목표', requiredData: '배출량 측정 자료', value: '연 3.1톤' },
  { name: '생물다양성 관련 이사회 감독', pillar: '거버넌스', requiredData: '이사회 회의록 · 위원회 규정', value: 'ESG 위원회가 분기마다 검토' },
  { name: '자연 관련 목표', pillar: '지표와 목표', requiredData: '목표 문서', value: '2030년까지 사업장 녹지 10% 늘리기' },
  { name: '공급망의 자연 영향 평가', pillar: '전략', requiredData: '협력사 목록 · 평가 자료', value: '주요 협력사 12곳 평가' },
  { name: '이해관계자 참여 절차', pillar: '거버넌스', requiredData: '참여 절차 문서', value: '지역 주민 간담회 연 1회' },
  { name: '자연 관련 기회', pillar: '전략', requiredData: '사업 계획 자료', value: '친환경 소재 전환 검토' },
  { name: '전환 계획', pillar: '전략', requiredData: '전환 계획 문서', value: '2027년 계획 수립 예정' },
];

// [가짜 API] 예시 값: 설명 완료일 때 보여 줄 이유. 차례로 돌려 쓴다
const EXPLANATIONS: ItemExplanation[] = [
  { kind: 'NOT_MATERIAL', reason: '사업장이 하천과 떨어져 있어 해당하지 않습니다.', plan: null, estimateValue: null, method: null, assumption: null },
  { kind: 'NOT_MEASURABLE', reason: '측정 장비가 없어 아직 잴 수 없습니다.', plan: '2027년 상반기에 측정 장비를 들일 계획입니다.', estimateValue: null, method: null, assumption: null },
  { kind: 'ESTIMATE', reason: null, plan: null, estimateValue: '연 9,800㎥', method: '같은 업종 평균 취수 원단위 × 연간 생산량', assumption: '2026년 생산량이 2025년과 같다고 가정' },
];

// [가짜 API] 예시 값: 영역마다 공시 항목 하나로 묶는다(실제 공시 항목 코드 · 이름은 indicator.disclosure_code · disclosure_name)
const DISCLOSURES: Record<string, { code: string; name: string }> = {
  거버넌스: { code: 'GOV-A', name: '거버넌스 · 감독 체계' },
  전략: { code: 'STR-A', name: '전략 · 의존과 영향' },
  '위험 관리': { code: 'RIM-A', name: '위험 관리 · 식별과 평가' },
  '지표와 목표': { code: 'MT-A', name: '지표와 목표' },
};
const LEAP = ['L', 'E', 'A', 'P'];
const CLASS_ORDER: EvidenceClass[] = ['SECURED', 'OBTAINABLE', 'CORP_INPUT'];
const STATUS_ORDER: ItemStatus[] = ['met', 'explained', 'unmet'];

/**
 * 공시 기준 하나의 근거항목 목록. REPORT_SUMMARY 의 숫자로 만들어서 상태별 · 3분류별 개수가 요약과 늘 같다.
 * 확보 완료(지도 · 진단) 근거항목부터 충족으로 채운다
 */
function reportItems(framework: string): ReportItem[] {
  const row = REPORT_SUMMARY[framework];
  if (!row) return [];
  const classes = CLASS_ORDER.flatMap(c => Array<EvidenceClass>(row.evidenceClass[c]).fill(c));
  const statuses = STATUS_ORDER.flatMap(st => Array<ItemStatus>(row[st]).fill(st));
  // 근거항목 id 는 처음 목록의 자리로 정한다(관리자가 정렬을 바꿔도 저장한 근거와 id 가 어긋나지 않게)
  const fwIndex = DEFAULT_FRAMEWORKS.findIndex(f => f.code === framework);
  return classes.map((evidenceClass, i): ReportItem => {
    const base = ITEM_BASE[i % ITEM_BASE.length];
    const status = statuses[i];
    const disclosure = DISCLOSURES[base.pillar];
    return {
      id: (fwIndex + 1) * 100 + i + 1,
      code: `${framework}-${String(i + 1).padStart(2, '0')}`,
      name: base.name,
      pillar: base.pillar,
      disclosureCode: disclosure.code,
      disclosureName: disclosure.name,
      leapStage: framework === 'TNFD' ? LEAP[i % LEAP.length] : null,
      evidenceClass,
      // 숫자 근거가 있는 항목은 숫자 입력으로 둔다(근거 입력 창의 숫자 · 단위 칸 확인용)
      inputType: evidenceClass === 'SECURED' ? 'auto' : base.num ? 'number' : evidenceClass === 'CORP_INPUT' ? 'text' : 'file',
      requiredData: base.requiredData,
      rule: evidenceClass === 'SECURED' ? 'map' : evidenceClass === 'OBTAINABLE' ? 'monitor' : 'corp',
      mvpScope: 'MVP',
      supplyChannel: null,
      siteScoped: false,
      // 이 합성 목록에는 사업장별 근거가 없다. 기업 전체 충족을 각 사업장에 복사하지 않는다.
      sites: [],
      status,
      evidence: status === 'met' ? {
        valueText: base.num && base.value ? null : base.value, valueNum: base.num?.value ?? null, unit: base.num?.unit ?? null,
        sourceKind: evidenceClass === 'CORP_INPUT' ? 'MANUAL' : i % 2 ? 'DIAG' : 'MAP',
        sourceLabel: evidenceClass === 'CORP_INPUT' ? '직접 입력' : '광주 하남 공장',
        // 지도 · 진단에서 나온 근거는 확인됨, 직접 입력은 검증 전으로 지어냈다
        verification: evidenceClass === 'CORP_INPUT' ? 'POTENTIAL' : 'VERIFIED',
        uploadId: null,
        fileName: null,
        updatedAt: row.updatedAt ?? '2026-10-01T09:00:00+09:00',
      } : null,
      explanation: status === 'explained' ? EXPLANATIONS[i % EXPLANATIONS.length] : null,
    };
  });
}

// [가짜 API] 보고서에 저장한 근거 · 못 채운 이유. { 근거항목 id: 저장한 것 }. 근거항목 id 는 공시 기준마다 달라서 기준으로 나누지 않는다
const REPORT_SAVED_KEY = 'terre.mock.reportSaved';
const reportSavedKey = (orgId: number) => `${REPORT_SAVED_KEY}:${orgId}`;
// 담당 계정이 아직 없어도 등록된 고객사·사업장의 보고서는 조회할 수 있다.
const knownReportOrg = (orgId: number) => Number.isSafeInteger(orgId) && orgId > 0
  && (allAccounts().some(a => a.org?.id === orgId) || MOCK_CONTRACTS.some(org => org.id === orgId)
    || loadSites().some(site => site.orgId === orgId));
/** [가짜 API] 올린 파일. { 번호: 이름 · 크기 } */
const UPLOADS_KEY = 'terre.mock.uploads';
type SavedItem = { evidence: ItemEvidence; explanation: null } | { evidence: null; explanation: ItemExplanation; savedAt: string };

function loadJson<T>(key: string, empty: T): T {
  try {
    return (JSON.parse(read(key) ?? 'null') as T | null) ?? empty;
  } catch {
    return empty;
  }
}

/** [가짜 API] 지금 공시 기준 목록. 서버처럼 sort 순(같으면 코드 순으로 고정) */
function loadFrameworks(): AdminFramework[] {
  return [...loadJson<AdminFramework[]>(FRAMEWORKS_KEY, DEFAULT_FRAMEWORKS)]
    .sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0) || a.code.localeCompare(b.code));
}

/** [가짜 API] 공용 목록 모양(FrameworkResponse: code · name · version, sort 없음) */
function publicFrameworks(): Framework[] {
  return loadFrameworks().map(({ code, name, version }) => ({ code, name, version }));
}

/** [가짜 API] 이 값이 있으면 GET /admin/frameworks 가 오류 코드 없는 405("404" 면 404). 아직 그 주소가 없는 실제 서버처럼 */
const NO_ADMIN_FRAMEWORK_LIST_KEY = 'terre.mock.noAdminFrameworkList';

/**
 * [가짜 API] 서버 Framework.normalizeCode 를 따라 적은 코드 비교 키. 화면 규칙(frameworkAdmin.ts)을 가져다 쓰지 않고 따로 둔다
 * (둘이 같은지는 검사가 본다). Java 정규식 \s 는 ASCII 공백만이고, toUpperCase(Locale.ROOT) 는 JS toUpperCase 와 같다
 */
function serverCodeKey(code: string): string {
  return code.replace(/[ \t\n\v\f\r_·]/g, '').toUpperCase();
}

/**
 * [가짜 API] 등록 · 수정 본문 검사(AdminFrameworkRequest · AdminFrameworkUpdateRequest 의 @Valid). 문제가 없으면 null.
 * 읽을 수 없는 값(정수가 아닌 sort, 문자열이 아닌 글자 칸)은 HttpMessageNotReadable 처럼 고정 문구 400.
 * @NotBlank 는 Java String.trim(U+0020 이하 글자 제거) 기준이다. 서버는 첫 필드 오류만 주며 순서는 정해져 있지 않아, 여기서는 칸 순서로 준다
 */
function frameworkBodyProblem(req: Partial<Record<keyof FrameworkRegisterRequest, unknown>>, withCode: boolean): RawResponse | null {
  const text = (v: unknown) => v == null || typeof v === 'string';
  const sortOk = req.sort == null || (typeof req.sort === 'number' && Number.isInteger(req.sort) && Math.abs(req.sort) <= 2_147_483_647);
  if (!text(req.code) || !text(req.name) || !text(req.version) || !sortOk) return fail(400, '요청 값이 올바르지 않습니다.', 'INVALID_REQUEST');
  const javaBlank = (v: unknown) => typeof v !== 'string' || [...v].every(c => c.charCodeAt(0) <= 0x20);
  const long = (v: unknown, max: number) => typeof v === 'string' && v.length > max;
  const problem =
    (withCode && javaBlank(req.code) && '공시 기준 코드를 입력해 주세요.') ||
    (withCode && long(req.code, 20) && '공시 기준 코드는 20자 이하여야 합니다.') ||
    (javaBlank(req.name) && '공시 기준 이름을 입력해 주세요.') ||
    (long(req.name, 100) && '공시 기준 이름은 100자 이하여야 합니다.') ||
    (long(req.version, 40) && '판(version)은 40자 이하여야 합니다.') ||
    (req.sort == null && '정렬 순서를 입력해 주세요.') ||
    ((req.sort as number) < 0 && '정렬 순서는 0 이상이어야 합니다.');
  return problem ? fail(400, problem, 'INVALID_REQUEST') : null;
}

/** [가짜 API] 지어낸 목록 위에 저장한 근거 · 이유를 덮는다. 판정(충족 · 설명 완료)은 여기서만 흉내 낸다 */
function savedReportItems(framework: string, orgId: number): ReportItem[] {
  const saved = loadJson<Record<string, SavedItem>>(reportSavedKey(orgId), {});
  return reportItems(framework).map(it => {
    const s = saved[it.id];
    if (!s) return it;
    return { ...it, status: s.evidence ? 'met' : 'explained', evidence: s.evidence, explanation: s.explanation };
  });
}

/** [가짜 API] 덮은 목록으로 요약 숫자를 다시 센다(목록의 상태별 개수와 늘 같게) */
function savedReportSummary(framework: Framework, orgId: number): ReportSummary {
  const row = REPORT_SUMMARY[framework.code] ?? EMPTY_REPORT_ROW;
  const items = savedReportItems(framework.code, orgId);
  const n = (st: ItemStatus) => items.filter(it => it.status === st).length;
  const saved = loadJson<Record<string, SavedItem>>(reportSavedKey(orgId), {});
  const times = [row.updatedAt, ...items.map(it => saved[it.id]).filter(Boolean).map(s => (s.evidence ? s.evidence.updatedAt : s.savedAt))]
    .filter((t): t is string => !!t);
  const latest = times.length ? times.reduce((a, b) => (Date.parse(a) >= Date.parse(b) ? a : b)) : null;
  const met = n('met');
  return {
    ...structuredClone(row),
    framework,
    met,
    explained: n('explained'),
    unmet: n('unmet'),
    responseRate: row.totalItems ? met / row.totalItems : null,
    updatedAt: latest,
  };
}

/** [가짜 API] 근거항목 id 로 항목을 찾는다 */
function findReportItem(id: number, orgId: number): ReportItem | null {
  for (const f of loadFrameworks()) {
    const item = savedReportItems(f.code, orgId).find(it => it.id === id);
    if (item) return item;
  }
  return null;
}

function saveReportItem(id: number, value: SavedItem, orgId: number) {
  const saved = loadJson<Record<string, SavedItem>>(reportSavedKey(orgId), {});
  saved[id] = value;
  write(reportSavedKey(orgId), JSON.stringify(saved));
}

// [가짜 API] 보고서 내보내기(report_snapshot). { 번호: 요청 } 만 적어 두고, 상태는 요청한 뒤 지난 시간으로 흉내 낸다
const EXPORTS_KEY = 'terre.mock.reportExports';
/** [가짜 API] 한 번만 실패시킬 요청(mockSend 의 failOnce) */
const FAIL_ONCE_KEY = 'terre.mock.failOnce';
/** [가짜 API] 느리게 응답할 요청(mockSend 의 slow) */
const SLOW_KEY = 'terre.mock.slow';
/** [가짜 API] 처리한 뒤 응답만 잃을 요청(mockSend 의 loseResponse) */
const LOSE_RESPONSE_KEY = 'terre.mock.loseResponse';
type MockExport = Pick<ReportExport, 'id' | 'format' | 'framework' | 'siteId' | 'createdAt'> & { orgId: number };
/** 대기 → 만드는 중 → 끝(ms). 진행 중 화면을 볼 수 있게 몇 초 걸리게 한다 */
const EXPORT_QUEUED_MS = 1500;
const EXPORT_DONE_MS = 4500;
// [가짜 API] 실패 확인용: CDSB 탭에서 내보내면 늘 실패한다
const EXPORT_FAIL_FRAMEWORK = 'CDSB';

// [가짜 API] ISIC5 연계 버전 이력(파일 내용은 저장하지 않는다)
const ISIC5_VERSIONS_KEY = 'terre.mock.isic5Versions';
const ISIC5_DEFAULT_LABEL = 'KSIC Rev.11–ISIC Rev.5 분류 연계';
/** 합성 원본 행 수(업종 → ISIC4 → ISIC5 경로). 같은 후보로 가는 경로가 겹쳐 후보 수보다 많다 */
const ISIC5_SYNTHETIC_ROWS = 9;
/** 서버가 버전마다 붙이는 출처 이름표(JdbcCompanyWorkbookApplyRepository.MAPPING_SOURCES 와 같은 키) */
const ISIC5_SOURCES: Record<string, string> = {
  ksic: '[가짜] KSIC Rev.11 / 시행일 2000-01-01',
  isic: '[가짜] ISIC Rev.5',
  correspondence: '[가짜] ISIC Rev.4 → Rev.5 연계표 / 2000-01-01',
  mappingMethod: '[가짜] KSIC → ISIC4 → ISIC5 연결',
  dataset: '[가짜] 개발용 합성 매핑 데이터',
};

/** [가짜 API] 합성 업종의 ISIC5 후보. 단일 후보는 자동 연결, 복수 후보는 모두 두고 mappedCode=null, 없으면 미연결 */
function isic5Previews(): IndustryMappingPreview[] {
  const rows: [string, string, [string, string][]][] = [
    ['90001', '[가짜] 합성 업종 가', [['Z001', 'Synthetic activity A']]],
    ['90002', '[가짜] 합성 업종 나', [['Z002', 'Synthetic activity B']]],
    ['90003', '[가짜] 합성 업종 다', [['Z003', 'Synthetic activity C'], ['Z004', 'Synthetic activity D']]],
    ['90004', '[가짜] 합성 업종 라', [['Z005', 'Synthetic activity E']]],
    ['90005', '[가짜] 합성 업종 마', [['Z006', 'Synthetic activity F'], ['Z007', 'Synthetic activity G'], ['Z008', 'Synthetic activity H']]],
    ['90006', '[가짜] 합성 업종 바', []],
  ];
  return rows.map(([code, name, list]) => {
    const status = list.length === 1 ? 'AUTO_MAPPED' : list.length > 1 ? 'REQUIRES_ACTIVITY_DETAIL' : 'UNMAPPED';
    return {
      code, name, edition: 'ISIC Rev.5', status, mappedCode: list.length === 1 ? list[0][0] : null,
      requiresActivityDetail: list.length > 1, candidates: list.map(([c, title]) => ({ code: c, title })),
    };
  });
}

async function sha256Hex(bytes: ArrayBuffer): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', bytes);
  return [...new Uint8Array(digest)].map(b => b.toString(16).padStart(2, '0')).join('');
}

function exportState(x: MockExport): ReportExport {
  const ms = Date.now() - Date.parse(x.createdAt);
  const status: ReportExportStatus = ms < EXPORT_QUEUED_MS ? 'QUEUED' : ms < EXPORT_DONE_MS ? 'RUNNING'
    : x.framework === EXPORT_FAIL_FRAMEWORK ? 'FAILED' : 'DONE';
  const done = status === 'DONE';
  const ext = x.format === 'PDF' ? 'pdf' : 'xlsx';
  return {
    id: x.id, format: x.format, framework: x.framework, siteId: x.siteId, status, createdAt: x.createdAt,
    message: status === 'FAILED' ? '[가짜 API] 실패 확인용: 이 공시 기준은 파일을 만들지 못했습니다.' : null,
    finishedAt: status === 'DONE' || status === 'FAILED' ? new Date(Date.parse(x.createdAt) + EXPORT_DONE_MS).toISOString() : null,
    // 가짜 파일은 내용이 PDF · Excel 이 아니어서 .txt 로 내려받게 한다(실제 서버는 .pdf · .xlsx)
    downloadUrl: done ? URL.createObjectURL(new Blob([
      `[가짜 API] 내보내기 ${x.id}번 · ${x.framework} · ${x.siteId ? `사업장 ${x.siteId}` : '기업 전체'} · 실제 형식 ${ext}\n`,
    ], { type: 'text/plain;charset=utf-8' })) : null,
    fileName: done ? `terre-${x.framework}-${x.siteId ? `site${x.siteId}` : 'all'}-${x.id}.${ext}.txt` : null,
  };
}

const blank = (v: unknown) => typeof v !== 'string' || !v.trim();
const textOrNull = (v: unknown) => (typeof v === 'string' && v.trim() ? v.trim() : null);

function read(key: string): string | null {
  try {
    return sessionStorage.getItem(key);
  } catch {
    return null;
  }
}

function write(key: string, value: string | null) {
  try {
    if (value === null) sessionStorage.removeItem(key);
    else sessionStorage.setItem(key, value);
  } catch {
    // 저장소를 못 쓰면 새로 고칠 때 로그인 · 가입한 계정이 사라질 뿐이다
  }
}

function loadSites(): SiteDetail[] {
  try {
    const rows = JSON.parse(sessionStorage.getItem(SITES_KEY) ?? '[]') as SiteDetail[];
    // 서버도 현재 업종 기준표에서 참고값을 조회한다. 옛 저장값을 진단 입력 변경으로 저장하지 않는다.
    return rows.map(site => ({ ...site, ...mockSiteIsic(site.industryCode) }));
  } catch {
    return [];
  }
}

/** 가입한 계정(내 정보만, 비밀번호 없음) */
function signedUp(): Me[] {
  try {
    const list = JSON.parse(read(ACCOUNTS_KEY) ?? '[]');
    return Array.isArray(list) ? (list as Me[]) : [];
  } catch {
    return [];
  }
}

function orgFrameworks(): Record<number, string[]> {
  try {
    return { ...DEFAULT_ORG_FRAMEWORKS, ...(JSON.parse(read(ORG_FRAMEWORKS_KEY) ?? '{}') as Record<number, string[]>) };
  } catch {
    return { ...DEFAULT_ORG_FRAMEWORKS };
  }
}

function saveOrgFrameworks(orgId: number, codes: string[]) {
  write(ORG_FRAMEWORKS_KEY, JSON.stringify({ ...orgFrameworks(), [orgId]: codes }));
}

// ── [가짜 API] 고객 프로젝트(#67) ──────────────────────────────
/** [가짜 API] 만든 고객 프로젝트. 비어 있는 목록을 보려면 개발자 도구에서 sessionStorage['terre.mock.projects'] 에 "[]" 를 넣는다 */
const PROJECTS_KEY = 'terre.mock.projects';
/**
 * [가짜 API] 프로젝트 만들기를 한 번만 거절시키기(거절 화면 확인용). sessionStorage['terre.mock.projectReject'] 에
 * CUSTOMER_NOT_ACTIVE · REGION_NOT_FOUND · INVALID_MONTH 중 하나를 넣으면 다음 만들기 요청 하나를 그 이유로 거절하고 지운다.
 * 화면이 고객사 · 읍면동 · 월을 미리 걸러서, 이 스위치 없이는 서버 거절을 볼 수 없다
 */
const PROJECT_REJECT_KEY = 'terre.mock.projectReject';
/** [가짜 API] 기업의 실행 계약 상태(organization.contract_status). 여기 없는 기업(가입한 기업 등)은 계약 중이 아니다 */
const MOCK_CONTRACTS: (ProjectCustomer & { active: boolean })[] = [
  { id: 10, name: '테르전자', active: true },
  { id: 11, name: '한빛제지', active: true },
  { id: 12, name: '푸른물산', active: false },
];
/** [가짜 API] 저장해 두는 프로젝트 값. 마지막 기록월 · 기록 수는 저장한 관측 기록에서 센다(완성본 ProjectRepository 와 같이) */
type MockProject = Omit<Project, 'lastRecordMonth' | 'records'>;
const DEFAULT_PROJECTS: MockProject[] = [
  { id: 2, orgId: 11, orgName: '한빛제지', regionCode: '5181035000', regionName: '강원특별자치도 인제군 북면', startMonth: '2026-10' },
  { id: 1, orgId: 10, orgName: '테르전자', regionCode: '4615025000', regionName: '전라남도 순천시 해룡면', startMonth: '2026-09' },
];
const MONTH_RE = /^\d{4}-(0[1-9]|1[0-2])$/;

function loadProjects(): MockProject[] {
  const raw = read(PROJECTS_KEY);
  if (raw == null) return DEFAULT_PROJECTS;
  try {
    const list = JSON.parse(raw) as unknown;
    return Array.isArray(list) ? (list as MockProject[]) : DEFAULT_PROJECTS;
  } catch {
    return DEFAULT_PROJECTS;
  }
}

function saveProjects(list: MockProject[]) {
  write(PROJECTS_KEY, JSON.stringify(list.map(({ id, orgId, orgName, regionCode, regionName, startMonth }) =>
    ({ id, orgId, orgName, regionCode, regionName, startMonth }))));
}

/**
 * [가짜 API] 올린 종 관측 기록(species_observation). createdMonth 는 올린 달(마지막 기록월은 관측일이 아니라 이 값의 최댓값).
 * 5만 행이면 sessionStorage 에 다 들어가지 않을 수 있어 메모리에도 들고 있는다(못 넣으면 새로 고칠 때 사라질 뿐이다).
 * 기록이 없는 상태를 보려면 sessionStorage['terre.mock.observations'] 에 "{}" 를 넣고 새로 고친다
 */
const OBSERVATIONS_KEY = 'terre.mock.observations';
interface MockObservation {
  uploadNo: number;
  rowNo: number;
  speciesName: string;
  grade: ObservationGrade | null;
  matched: boolean;
  /** yyyy-MM-dd(달 · 해만 적었으면 그 첫날) */
  observedOn: string;
  precision: ObservedPrecision;
  lat: number | null;
  lng: number | null;
  createdMonth: string;
}
/** [가짜 API] 처음 보이는 관측 기록(합성 값). 1번 프로젝트에만. 좌표 없는 행 · 목록에 없는 종명 · 달까지만 적은 행을 섞었다 */
const DEFAULT_OBSERVATIONS: Record<number, MockObservation[]> = {
  1: [
    ['수달', 'I', true, '2026-05-17', 'DAY', 34.9312, 127.5418],
    ['흑두루미', 'II', true, '2026-01', 'MONTH', 34.8873, 127.5096],
    ['고라니', null, true, '2026-06-02', 'DAY', 34.9105, 127.5602],
    ['왜가리', null, true, '2026-07-11', 'DAY', null, null],
    ['이름모를새', null, false, '2025', 'YEAR', 34.9021, 127.5233],
  ].map(([speciesName, grade, matched, observedOn, precision, lat, lng], i) => ({
    uploadNo: 1, rowNo: i + 2, speciesName, grade, matched, precision, lat, lng, createdMonth: '2026-10',
    observedOn: precision === 'DAY' ? observedOn : precision === 'MONTH' ? `${observedOn}-01` : `${observedOn}-01-01`,
  }) as MockObservation),
};
/** [가짜 API] 국가생물종목록에 있지만 멸종위기 등급은 없는 종(합성). 여기와 SPECIES 에 없는 종명은 '목록에 없는 종명' */
const MOCK_PLAIN_SPECIES = ['고라니', '왜가리', '청둥오리', '멧돼지', '너구리'];
/** 지도에 한 번에 찍는 점 수 · 상세에 보이는 최근 기록 수(완성본 ProjectService 와 같다) */
const MAP_POINTS = 20_000;
const RECENT_ROWS = 200;
let observations: Record<number, MockObservation[]> | null = null;

function loadObservations(): Record<number, MockObservation[]> {
  if (observations) return observations;
  try {
    const raw = read(OBSERVATIONS_KEY);
    const v = raw == null ? null : (JSON.parse(raw) as unknown);
    observations = v && typeof v === 'object' && !Array.isArray(v) ? (v as Record<number, MockObservation[]>) : DEFAULT_OBSERVATIONS;
  } catch {
    observations = DEFAULT_OBSERVATIONS;
  }
  return observations;
}

function addObservations(projectId: number, rows: MockObservation[]) {
  const all = loadObservations();
  observations = { ...all, [projectId]: [...(all[projectId] ?? []), ...rows] };
  write(OBSERVATIONS_KEY, JSON.stringify(observations));
}

/** 목록 · 상세의 한 줄: 저장한 값에 관측 기록에서 센 마지막 기록월(올린 달 최댓값) · 기록 수를 붙인다 */
function projectRow(p: MockProject): Project {
  const obs = loadObservations()[p.id] ?? [];
  const last = obs.reduce<string | null>((m, o) => (m == null || o.createdMonth > m ? o.createdMonth : m), null);
  return { ...p, lastRecordMonth: last, records: obs.length };
}

/** 정밀도에 맞춰 보여 줄 날짜: DAY 2024-05-17 · MONTH 2024-05 · YEAR 2024 */
function shortDate(o: MockObservation): string {
  return o.precision === 'YEAR' ? o.observedOn.slice(0, 4) : o.precision === 'MONTH' ? o.observedOn.slice(0, 7) : o.observedOn;
}

/** 오늘 yyyy-MM-dd(사용자 시간대) */
function today(): string {
  const now = new Date();
  return `${thisMonth()}-${String(now.getDate()).padStart(2, '0')}`;
}

/** 이번 달 yyyy-MM(사용자 시간대) */
function thisMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

/** [가짜 API] 종명 → 보호등급 · 목록에 있는지(서버의 국명 대조를 흉내 낸다. 멸종위기종 목록 국명과 정확히 같을 때만 등급) */
function matchSpecies(name: string): { grade: ObservationGrade | null; matched: boolean } {
  const hit = Object.values(SPECIES).find(s => s.koreanName === name);
  if (hit) return { grade: hit.grade as ObservationGrade, matched: true };
  return { grade: null, matched: MOCK_PLAIN_SPECIES.includes(name) };
}

/**
 * [가짜 API] 종 관측 기록 CSV 검사. 규칙은 lib/observationCsv(완성본 CsvText · ObservationCsv 와 같은 규칙):
 * 글자 코드 UTF-8 → CP949, 따옴표 안 쉼표 · 줄바꿈, 끝까지 닫히지 않은 따옴표, 관측일 구분자 . / · 한 자리 월 · 일.
 * 틀린 행이 있으면 거절 응답(아무것도 저장하지 않음), 없으면 읽은 행
 */
function checkObservationCsv(bytes: ArrayBuffer): ObservationUploadRejected | ObservationCsvRow[] {
  const parsed = parseObservationCsv(decodeCsv(bytes), today());
  if (!parsed.errorCount) return parsed.rows;
  return {
    saved: false, errors: parsed.errors, errorCount: parsed.errorCount, code: OBSERVATION_UPLOAD.invalidRowsCode,
    message: `틀린 행이 ${parsed.errorCount}개 있어 저장하지 않았습니다.`,
  };
}

/**
 * 새 사업장 번호. 실제 DB 처럼 늘기만 하고, 지운 사업장 번호를 다시 쓰지 않는다
 * (다시 쓰면 새 사업장에 지운 사업장의 진단 기록이 붙는다)
 */
function nextSiteId(sites: SiteDetail[]): number {
  let last = 0;
  try {
    last = Number(sessionStorage.getItem(SITE_SEQ_KEY)) || 0;
  } catch {
    // 저장소를 못 쓰면 지금 목록 · 진단 기록의 가장 큰 번호로 정한다
  }
  const id = Math.max(last, 0, ...sites.map(x => x.id), ...loadAssessments().map(a => a.siteId)) + 1;
  rememberSiteId(id);
  return id;
}

/** 쓴 적 있는 가장 큰 사업장 번호를 기억한다 */
function rememberSiteId(id: number) {
  try {
    const last = Number(sessionStorage.getItem(SITE_SEQ_KEY)) || 0;
    sessionStorage.setItem(SITE_SEQ_KEY, String(Math.max(last, id)));
  } catch {
    // 저장소를 못 쓰면 번호를 기억하지 못할 뿐이다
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

/** 저장된 업종 코드로 현재 mock 기준표의 읽기용 국제 업종 정보를 조회한다. */
function mockSiteIsic(industryCode: string | null | undefined) {
  const ind = INDUSTRIES.find(row => row.code === industryCode);
  return { isicCodes: ind?.isicCodes ?? null, isicNames: ind?.isicNames ?? null, multiIsic: ind?.multiIsic ?? false,
    industryMapping: ind?.industryMapping ?? null };
}

/** 사업장 등록 · 수정 요청을 저장할 모양으로 바꾼다. 잘못된 요청이면 오류 문구 */
function toSite(b: Partial<SiteBody>, base: { id: number; orgId: number; orgName: string }): SiteDetail | string {
  const name = b.name?.trim();
  if (!name) return '사업장 이름을 적어 주세요.';
  const { lat, lng } = b;
  if (typeof lat !== 'number' || typeof lng !== 'number') return '사업장 위치를 지도에서 찍어 주세요.';
  if (b.areaHa != null && !(b.areaHa >= 0)) return '면적은 0 이상의 숫자로 적어 주세요.';
  const ind = b.industryCode ? INDUSTRIES.find(i => i.code === b.industryCode) : undefined;
  if (b.industryCode && !ind) return '없는 업종입니다.';
  // 실제 서버는 좌표가 든 읍면동을 붙인다. 가짜 지역 목록에는 읍면동이 몇 개뿐이라 없으면 시군구 · 시도로 붙인다
  const region = [...REGIONS].sort((x, y) => LEVELS.indexOf(y.level) - LEVELS.indexOf(x.level))
    .find(r => inBox(r.bbox, lng, lat));
  const boundary = b.boundary ?? null;
  return {
    ...base, name, lat, lng,
    regionCode: region?.code ?? null, regionName: region?.fullName ?? null,
    industryCode: ind?.code ?? null, industryName: ind?.name ?? null, energyMode: ind?.energyMode ?? null,
    ...mockSiteIsic(ind?.code),
    energySource: ind?.energyMode === 'select' ? (b.energySource ?? null) : null,
    areaHa: b.areaHa ?? (boundary ? areaHa(boundary) : null), hasBoundary: !!boundary, boundary,
    activityNote: b.activityNote?.trim() || null, processText: b.processText ?? null,
    scaleText: b.scaleText ?? null, materialText: b.materialText ?? null,
  };
}

/** 로그인 · 가입 · 재발급하면 접속 토큰을 새로 받은 것처럼 끝나는 시각을 늦춘다 */
function issueAccess() {
  write(ACCESS_UNTIL_KEY, String(Date.now() + ACCESS_TTL_MS));
}

function accessExpired(): boolean {
  return !(Number(read(ACCESS_UNTIL_KEY)) > Date.now());
}

/** 재발급 요청 횟수. 여러 요청이 동시에 401 을 받아도 한 번만 오는지 콘솔에서 본다 */
let refreshCount = 0;

function allAccounts(): Me[] {
  return [...MOCK_ACCOUNTS, ...signedUp()];
}

function findAccount(email: string | null | undefined): Me | undefined {
  const key = email?.trim().toLowerCase();
  return key ? allAccounts().find(a => a.email === key) : undefined;
}

function saveSignedUp(account: Me) {
  const others = signedUp().filter(a => a.email !== account.email);
  write(ACCOUNTS_KEY, JSON.stringify([...others, account]));
}

const ok = (data: unknown, status = 200): RawResponse => ({ status, data });
const fail = (status: number, message: string, code?: string): RawResponse => ({ status, data: { message, code } });
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * [가짜 API] 처리한 뒤 응답만 잃기(결과 미확인 화면 확인용). sessionStorage['terre.mock.loseResponse'] 에
 * "POST /admin/isic5-mappings" 처럼 경로 앞부분을 넣으면, 처음 맞는 요청 하나는 서버 쪽 처리(저장)를 다 한 뒤
 * 연결이 끊긴 것처럼 status 0 을 돌려주고 스위치를 지운다
 */
export async function mockSend(method: string, path: string, body?: unknown): Promise<RawResponse> {
  const res = await mockRoute(method, path, body);
  const lose = read(LOSE_RESPONSE_KEY);
  if (lose && `${method} ${path.split('?')[0]}`.startsWith(lose)) {
    write(LOSE_RESPONSE_KEY, null);
    return { status: 0, data: undefined };
  }
  return res;
}

async function mockRoute(method: string, path: string, body?: unknown): Promise<RawResponse> {
  const [pathname, query = ''] = path.split('?');
  const params = new URLSearchParams(query);
  const route = `${method} ${pathname}`;
  // [가짜 API] 느리게 응답하기(저장 중 화면 확인용). sessionStorage['terre.mock.slow'] 에 "PUT /me/frameworks#5000" 처럼
  // 경로 앞부분과 # 뒤에 ms 를 넣으면, 맞는 요청은 그만큼 기다린 뒤 응답한다(# 이 없으면 3초). 지울 때까지 계속된다
  const [slowRoute, slowMs = '3000'] = (read(SLOW_KEY) ?? '').split('#');
  await new Promise(r => setTimeout(r, slowRoute && route.startsWith(slowRoute) ? Number(slowMs) || 3000 : 200));
  const me = findAccount(read(SESSION_KEY));

  // [가짜 API] POST /auth/login
  // 실제 담당: #30 이성훈 · 상태: 미협의
  // 가정: 성공하면 쿠키 + 200 Me, 이메일 · 비밀번호가 틀리면 401 { message }
  if (route === 'POST /auth/login') {
    const { email, password } = (body ?? {}) as Partial<LoginRequest>;
    const user = findAccount(email);
    if (!user || !password) return fail(401, '이메일 또는 비밀번호가 맞지 않습니다.');
    write(SESSION_KEY, user.email);
    issueAccess();
    return ok(user);
  }

  // [가짜 API] POST /auth/logout
  // 실제 담당: #30 이성훈 · 상태: 미협의
  // 가정: 쿠키를 지우고 204. 로그인하지 않았어도 204
  if (route === 'POST /auth/logout') {
    write(SESSION_KEY, null);
    write(ACCESS_UNTIL_KEY, null);
    return ok(undefined, 204);
  }

  // [가짜 API] POST /auth/signup
  // 실제 담당: #30 이성훈 · 상태: 미협의
  // 가정: 가입하면 바로 로그인 쿠키를 받고 role=CORP, orgName 으로 새 기업 생성 → 201 Me(onboarded=false)
  //       같은 이메일 409 + code EMAIL_TAKEN, 입력이 틀리면 400 { message }
  if (route === 'POST /auth/signup') {
    const req = (body ?? {}) as Partial<SignupRequest>;
    const email = req.email?.trim().toLowerCase() ?? '';
    const name = req.name?.trim() ?? '';
    const orgName = req.orgName?.trim() ?? '';
    if (!EMAIL_RE.test(email)) return fail(400, '이메일 형식이 맞지 않습니다.');
    if ((req.password ?? '').length < PASSWORD_MIN_LENGTH) return fail(400, `비밀번호는 ${PASSWORD_MIN_LENGTH}자 이상이어야 합니다.`);
    if (!name || !orgName) return fail(400, '이름과 회사 이름을 적어 주세요.');
    if (req.agreedTerms !== true) return fail(400, '이용약관과 개인정보 처리방침에 동의해 주세요.');
    // TODO(API 협의): 이미 가입한 이메일 → 409 + code 'EMAIL_TAKEN' (화면은 message 만 보여 준다)
    if (findAccount(email)) return fail(409, '이미 가입한 이메일입니다.', 'EMAIL_TAKEN');
    const accounts = allAccounts();
    const account: Me = {
      id: Math.max(...accounts.map(a => a.id)) + 1,
      email,
      name,
      role: 'CORP',
      org: { id: Math.max(...accounts.map(a => a.org?.id ?? 0)) + 1, name: orgName },
      onboarded: false,
    };
    saveSignedUp(account);
    write(SESSION_KEY, account.email);
    issueAccess();
    return ok(account, 201);
  }

  // [가짜 API] POST /auth/refresh
  // 실제 담당: #30 이성훈 · 상태: 반영(!32)
  // 실제: 재발급 쿠키(terre_refresh, 14일)로 두 쿠키를 다시 주고 204, 없거나 무효하면 401.
  //       가짜는 로그인(이메일)이 남아 있으면 재발급 토큰이 살아 있는 것으로 본다
  if (route === 'POST /auth/refresh') {
    refreshCount += 1;
    console.info(`[가짜 API] POST /auth/refresh ${refreshCount}번째`);
    if (!me) return fail(401, '로그인이 필요합니다.');
    issueAccess();
    return ok(undefined, 204);
  }

  if (!me || accessExpired()) return fail(401, '로그인이 필요합니다.');

  // [가짜 API] 몇 번만 실패시키기(오류 화면 확인용). 개발자 도구에서 sessionStorage['terre.mock.failOnce'] 에
  // "GET /sites" 나 "GET /report/exports" 처럼 경로 앞부분을 넣으면, 처음 맞는 요청 하나만 503 을 주고 스위치를 지운다.
  // "GET /sites#2" 처럼 # 뒤에 횟수를 붙이면 그만큼 실패한다(같은 요청을 지도 · 보고서가 둘 다 보낼 때)
  const [failRoute, failTimes = '1'] = (read(FAIL_ONCE_KEY) ?? '').split('#');
  if (failRoute && route.startsWith(failRoute)) {
    const left = (Number(failTimes) || 1) - 1;
    write(FAIL_ONCE_KEY, left > 0 ? `${failRoute}#${left}` : null);
    return fail(503, '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.');
  }

  // [가짜 API] GET /me
  // 실제 담당: #30 이성훈 · 상태: 미협의
  // 가정: 로그인했으면 200 Me, 아니면 401
  if (route === 'GET /me') return ok(me);

  // [가짜 API] GET /regions?q=
  // 실제 담당: #44 이성훈 · 상태: 미협의 (화면 #41 하서진)
  // 가정: 행정구역 이름이 q 를 포함하는 결과 RegionHit[], q 가 비면 []
  if (route === 'GET /regions') {
    // 낱말마다 이름에 들어 있어야 한다. level 을 주면 그 단계만
    const words = (params.get('q') ?? '').trim().split(/\s+/).filter(Boolean);
    const level = params.get('level');
    return ok(words.length ? REGIONS.filter(r => words.every(w => r.fullName.includes(w)) && (!level || r.level === level)) : []);
  }
  // [가짜 API] GET /regions/list?parent=
  // 실제 담당: #44 이성훈 · 상태: 미협의 (화면 #43 하서진)
  // 가정: 한 단계 아래 지역 RegionHit[](이름 순, bbox 포함), parent 가 없으면 시도
  if (route === 'GET /regions/list') {
    // 한 단계 아래 지역(이름 순). parent 가 없으면 시도
    const parent = REGIONS.find(r => r.code === params.get('parent'));
    const level = parent ? LEVELS[LEVELS.indexOf(parent.level) + 1] : 'SIDO';
    return ok(REGIONS.filter(r => r.level === level && (!parent || r.code.startsWith(parent.code)))
      .sort((x, y) => x.name.localeCompare(y.name, 'ko')));
  }

  // [가짜 API] GET /layers
  // 실제 담당: 미정 · 상태: 미협의 (화면 #41 하서진)
  // 가정: 공개 레이어 목록과 revision(MapLayers)
  if (route === 'GET /layers') return ok(LAYERS);

  // [가짜 API] GET /regions/{code}, GET /regions/summary?codes=a,b, GET /regions/species?codes=a,b
  // 실제 담당: 요약 #44 이성훈, 보호종 카드 미정 · 상태: 미협의 (화면 #42 하서진)
  // 가정: 요약 RegionDetail(여러 곳은 읍면동끼리 20곳까지, 아니면 400), 보호종 카드 SpeciesCard[] 멸종위기 등급 순 5종(좌표 없음)
  const codesParam = (params.get('codes') ?? '').split(',').map(c => c.trim()).filter(Boolean);
  if (route === 'GET /regions/summary') {
    const d = regionDetail([...new Set(codesParam)]);
    return Array.isArray(d) ? fail(...d) : ok(d);
  }
  if (route === 'GET /regions/species') {
    const codes = [...new Set(codesParam)];
    if (!codes.length) return fail(400, '지역을 골라 주세요.');
    if (codes.some(c => !REGIONS.find(r => r.code === c))) return fail(404, '찾는 지역이 없습니다.');
    return ok(speciesCards(codes, me.role));
  }
  const regionCode = method === 'GET' ? pathname.match(/^\/regions\/(\d+)$/)?.[1] : undefined;
  if (regionCode) {
    const d = regionDetail([regionCode]);
    return Array.isArray(d) ? fail(...d) : ok(d);
  }

  // [가짜 API] GET /reference/industries?q=, GET /reference/diagnosis
  // 실제 담당: 미정 · 상태: 미협의 (화면 #43 하서진)
  // 가정: 업종 IndustryHit[](최대 30개), 진단 선택지 중 발전원 목록 DiagnosisReference
  if (route === 'GET /reference/industries') {
    const q = (params.get('q') ?? '').trim();
    return ok(q ? INDUSTRIES.filter(i => i.code.startsWith(q) || i.name.includes(q) || i.isicNames?.includes(q)).slice(0, 30) : []);
  }
  if (route === 'GET /reference/diagnosis') return ok(REFERENCE);

  // [가짜 API] GET /sites, POST /sites, GET · PUT · DELETE /sites/{id}
  // 실제 담당: #31 이성훈 · 상태: 미협의 (화면 #43 하서진)
  // 가정: 기업 담당자는 자기 기업 것만(남의 것은 404), 등록 201, 삭제 204. 컨설턴트 · 관리자는 등록할 때 orgId 필수
  // 저장한 값을 화면이 바꾸지 못하게 복사본을 준다
  const sites = loadSites();
  const visible = sites.filter(x => me.role !== 'CORP' || x.orgId === me.org?.id);
  const hexPath = pathname.match(/^\/sites\/(\d+)\/hex$/);
  if (hexPath) {
    const site = visible.find(x => x.id === Number(hexPath[1]));
    if (!site) return fail(404, '찾는 사업장이 없습니다.');
    if (method === 'GET') return ok(mockHexParams(site));
    if (method === 'POST') {
      const result = mockHexResult(body, site);
      return result ? ok(result) : fail(400, '표시할 지도 칸을 확인해 주세요.');
    }
  }
  // #69 합성 계약: 완성본 AssessmentController.actions / InquiryService / ReportController.summary.
  const actionId = method === 'GET' ? pathname.match(/^\/assessments\/(\d+)\/actions$/)?.[1] : undefined;
  if (actionId) {
    const assessment = loadAssessments().find(a => a.id === Number(actionId));
    if (!assessment || !visible.some(s => s.id === assessment.siteId)) return fail(404, '진단 결과가 없습니다.');
    const requested = params.get('sort') ?? 'priority';
    const sort: ActionSort = requested === 'effect' || requested === 'difficulty' ? requested : 'priority';
    const plan = assessment.actionPlan ?? { sort, groups: [], source: '이전 진단은 활동 상세를 보존하지 않았습니다.', lockedGroups: null, lockedIssues: null };
    // 무료 열람 범위: 진단 결과와 같은 공개 이슈의 활동만 보내고, 가린 그룹 · 이슈 수만 알린다(완성본 AssessmentResultService.actions)
    const site = visible.find(s => s.id === assessment.siteId);
    const open = freeIssueAccess(assessment.issues, me, site?.orgId)?.open;
    if (open == null) return ok(sortMockActions(plan, sort));
    const issues = Array.isArray(assessment.issues) ? assessment.issues as { code?: unknown }[] : [];
    const openCodes = new Set(issues.filter((_, index) => open.has(index)).map(i => i?.code));
    const shown = plan.groups.filter(g => openCodes.has(g.issueCode));
    return ok(sortMockActions({ ...plan, groups: shown, lockedGroups: plan.groups.length - shown.length,
      lockedIssues: new Set(plan.groups.filter(g => !openCodes.has(g.issueCode)).map(g => g.issueCode)).size }, sort));
  }
  if (route === 'POST /inquiries') {
    if (me.role !== 'CORP') return fail(403, '기업 담당자만 문의할 수 있습니다.');
    const f = (body ?? {}) as Partial<InquiryInput>;
    if (!f.agree) return fail(400, '개인정보 수집·이용에 동의해 주세요.');
    if (!['PROJECT', 'PLAN', 'CONSULTING'].includes(f.type ?? '')) return fail(400, '문의 유형을 확인해 주세요.');
    if (!f.contactName?.trim() || f.contactName.length > 100 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(f.email ?? '')
      || (f.wishPeriod?.length ?? 0) > 60 || (f.message?.length ?? 0) > 3000) return fail(400, '입력한 연락처와 문의 내용을 확인해 주세요.');
    if (f.siteId != null && !visible.some(s => s.id === f.siteId)) return fail(404, '찾는 사업장이 없습니다.');
    // 개인정보를 브라우저 저장소에 남기지 않고 합성 접수번호만 반환한다.
    return ok({ id: 1, ticketNo: 'SYNTHETIC-0001', status: 'NEW' }, 201);
  }
  if (route === 'GET /reports/summary') {
    const framework = params.get('framework') ?? '';
    if (!loadFrameworks().some(f => f.code === framework)) return fail(404, '공시 기준이 없습니다.');
    if (me.role === 'CORP' && params.has('orgId') && Number(params.get('orgId')) !== me.org?.id) return fail(403, '다른 기업의 자료는 볼 수 없습니다.');
    const orgId = me.role === 'CORP' ? me.org!.id : Number(params.get('orgId'));
    if (!knownReportOrg(orgId)) return fail(400, '기업을 먼저 골라 주세요.');
    const siteRows = visible.filter(s => s.orgId === orgId);
    // 준비 자료와 보고서가 같은 공시 근거항목 ID를 사용한다. 활동별 근거 매핑을 만들지는 않는다.
    const savedItems = savedReportItems(framework, orgId);
    const result: ActionPreparation = { framework, indicators: framework === 'CDSB' ? [] : reportItems(framework)
      .filter(row => row.status === 'unmet').slice(0, 2).map(base => {
        const row = savedItems.find(item => item.id === base.id) ?? base;
        const status = row.status === 'met' ? 'FULFILLED' : row.status === 'explained' ? 'EXPLAINED' : 'OPEN';
        return { indicatorId: row.id, name: row.name, disclosureCode: row.disclosureCode, state: row.evidenceClass,
          rule: row.evidenceClass === 'CORP_INPUT' ? 'corp' : 'monitor', hint: row.requiredData, guide: null,
          inputType: row.inputType, supplyChannel: null, mvpScope: 'MVP', status, siteScoped: row.evidenceClass !== 'CORP_INPUT',
          sites: row.evidenceClass === 'CORP_INPUT' ? [] : siteRows.map(s => ({ siteId: s.id, siteName: s.name, status: 'OPEN' as const })) };
      }) };
    return ok(result);
  }
  if (route === 'GET /sites') return ok(visible.map(x => ({ ...x, boundary: undefined })));
  if (route === 'POST /sites') {
    const b = (body ?? {}) as Partial<SiteBody>;
    if (me.role !== 'CORP' && b.orgId == null) return fail(400, '사업장을 등록할 기업을 골라 주세요.');
    const org = me.org ?? { id: b.orgId!, name: `기업 ${b.orgId}` };
    const site = toSite(b, { id: nextSiteId(sites), orgId: org.id, orgName: org.name });
    if (typeof site === 'string') return fail(400, site);
    saveSites([...sites, site]);
    return ok(structuredClone(site), 201);
  }
  // [가짜 API] POST /sites/{id}/assessments, GET /sites/{id}/assessments/latest
  // 실제 담당: #46 이성훈 · 상태: 미협의 (화면 #57 하서진)
  // 가정: 진단은 지금 사업장 정보로 한 번 계산해 저장(201), 최근 진단이 없으면 204. 진단 뒤 업종 · 발전원 · 위치 · 영역이 바뀌면 stale
  const assessPath = pathname.match(/^\/sites\/(\d+)\/assessments(\/latest)?$/);
  if (assessPath) {
    const site = visible.find(x => x.id === Number(assessPath[1]));
    if (!site) return fail(404, '찾는 사업장이 없습니다.');
    if (method === 'POST' && !assessPath[2]) {
      const a = runAssessment(site);
      return typeof a === 'string' ? fail(400, a) : ok(toAssessment(a, site, me), 201);
    }
    if (method === 'GET' && assessPath[2]) {
      const last = loadAssessments().filter(x => x.siteId === site.id).at(-1);
      return last ? ok(toAssessment(last, site, me)) : ok(undefined, 204);
    }
  }

  // [가짜 API] GET /sites/{id}/nearby
  // 실제 담당: #45 이성훈 · 상태: 미협의 (화면 #56 하서진)
  // 가정: 반경(1 · 5 · 10 km)별 보호지역 건수 · 겹친 면적(합집합) · 보호종 수(5 km 부터), 민감지역 판정 반경 5 km, 남의 사업장은 404
  const nearbyId = method === 'GET' ? pathname.match(/^\/sites\/(\d+)\/nearby$/)?.[1] : undefined;
  if (nearbyId) {
    const site = visible.find(x => x.id === Number(nearbyId));
    return site ? ok(siteNearby(site)) : fail(404, '찾는 사업장이 없습니다.');
  }
  const siteId = pathname.match(/^\/sites\/(\d+)$/)?.[1];
  const found = siteId ? visible.find(x => x.id === Number(siteId)) : undefined;
  if (siteId && !found) return fail(404, '찾는 사업장이 없습니다.');
  if (found && method === 'GET') return ok(structuredClone(found));
  if (found && method === 'PUT') {
    const site = toSite((body ?? {}) as Partial<SiteBody>, found);
    if (typeof site === 'string') return fail(400, site);
    saveSites(sites.map(x => (x.id === found.id ? site : x)));
    // 실제 DB의 입력 버전은 되돌아가지 않는다. A→B→A로 바꿔도 과거 진단은 계속 과거다.
    if (snapshotOf(found) !== snapshotOf(site)) {
      saveAssessments(loadAssessments().map(a => a.siteId === found.id ? { ...a, invalidated: true } : a));
    }
    return ok(structuredClone(site));
  }
  if (found && method === 'DELETE') {
    saveSites(sites.filter(x => x.id !== found.id));
    // 그 사업장의 진단 기록도 지우고, 지운 번호는 다시 쓰지 않게 기억해 둔다
    saveAssessments(loadAssessments().filter(a => a.siteId !== found.id));
    rememberSiteId(found.id);
    return ok(undefined, 204);
  }

  // [가짜 API] GET /frameworks
  // 실제 담당: #79 이성훈 · 상태: 반영(FrameworkController)
  // 로그인한 사람이면 누구나, 200 [{ code, name, version }] (sort 순, sort 는 주지 않는다). 관리자 화면(#17)이 등록한 기준도 나온다
  if (route === 'GET /frameworks') return ok(publicFrameworks());

  // [가짜 API] PUT /me/onboarding
  // 실제 담당: #30 이성훈 · 상태: 미협의
  // 가정: 저장 · 건너뛰기 모두 200 Me(onboarded=true). 저장할 때는 사용자 유형과 공시 기준 하나 이상이 필요(없으면 400)
  if (route === 'PUT /me/onboarding') {
    const req = (body ?? {}) as Partial<OnboardingRequest>;
    if (!req.skipped) {
      const codes = req.frameworkCodes ?? [];
      if (!req.userType) return fail(400, '사용자 유형을 골라 주세요.');
      if (codes.length === 0) return fail(400, '공시 기준을 하나 이상 골라 주세요.');
      if (codes.some(c => !loadFrameworks().some(f => f.code === c))) return fail(400, '없는 공시 기준입니다.');
    }
    // 고른 공시 기준은 기업 단위로 저장한다(보고서 탭). 건너뛰면 그대로 둔다
    if (!req.skipped && me.org) saveOrgFrameworks(me.org.id, req.frameworkCodes ?? []);
    const updated: Me = { ...me, onboarded: true };
    if (!MOCK_ACCOUNTS.some(a => a.email === me.email)) saveSignedUp(updated);
    return ok(updated);
  }

  // [가짜 API] PUT /me/frameworks
  // 실제 담당: #101 이성훈 · 상태: 미협의
  // 가정: 보고서에서 공시 기준 바꾸기. 기업 담당자(기업 있음)만, 아니면 403. 첫 설정과 같은 검증(하나 이상, 없는 코드면 400)
  //       겹치는 코드는 한 번만 저장하고, 바뀐 목록을 framework.sort 순으로 200 [{ code, name }]
  if (route === 'PUT /me/frameworks') {
    if (me.role !== 'CORP' || !me.org) return fail(403, '기업 담당자만 공시 기준을 바꿀 수 있습니다.');
    const req = (body ?? {}) as Partial<FrameworksRequest>;
    const codes = Array.isArray(req.frameworkCodes) ? [...new Set(req.frameworkCodes)] : [];
    if (codes.length === 0) return fail(400, '공시 기준을 하나 이상 골라 주세요.');
    if (codes.some(c => !loadFrameworks().some(f => f.code === c))) return fail(400, '없는 공시 기준입니다.');
    saveOrgFrameworks(me.org.id, codes);
    return ok(publicFrameworks().filter(f => codes.includes(f.code)));
  }

  // [가짜 API] GET /projects · GET /projects/customers · POST /projects
  // 실제 담당: #103 이성훈 · 상태: 미협의
  // 가정: 컨설턴트 · 관리자만(기업 담당자 403). 목록은 최근 만든 것부터, 고객사는 실행 계약 중인 기업만 이름 순
  //       만들기는 201 Project. 계약 중이 아닌 기업 · 없는 읍면동 · 시작월 형식이 틀리면 400 { message, code }
  const projectPath = pathname.match(/^\/projects(?:\/(customers)|\/(\d+)(\/observations(\/points)?)?)?$/);
  if (projectPath && me.role !== 'CONSULTANT' && me.role !== 'ADMIN') {
    return fail(403, '컨설턴트 · 관리자만 고객 프로젝트를 쓸 수 있습니다.', 'FORBIDDEN');
  }
  if (route === 'GET /projects') return ok(loadProjects().map(projectRow));
  if (route === 'GET /projects/customers') {
    return ok(MOCK_CONTRACTS.filter(c => c.active).map(({ id, name }) => ({ id, name })).sort((a, b) => a.name.localeCompare(b.name, 'ko')));
  }
  if (route === 'POST /projects') {
    const req = (body ?? {}) as Partial<ProjectCreateRequest>;
    const forced = read(PROJECT_REJECT_KEY);
    write(PROJECT_REJECT_KEY, null);
    const org = MOCK_CONTRACTS.find(c => c.id === req.orgId);
    const region = REGIONS.find(r => r.code === req.regionCode && r.level === 'EMD');
    if (forced === 'INVALID_MONTH' || !MONTH_RE.test(req.startMonth ?? '')) {
      return fail(400, '시작월은 2026-10 처럼 적어 주세요.', 'INVALID_MONTH');
    }
    if (forced === 'CUSTOMER_NOT_ACTIVE' || !org?.active) {
      return fail(400, '실행 계약 중인 고객사만 프로젝트를 만들 수 있습니다.', 'CUSTOMER_NOT_ACTIVE');
    }
    if (forced === 'REGION_NOT_FOUND' || !region) return fail(400, '없는 읍면동입니다. 대상지를 다시 골라 주세요.', 'REGION_NOT_FOUND');
    const list = loadProjects();
    const project: MockProject = {
      id: Math.max(0, ...list.map(p => p.id)) + 1,
      orgId: org.id, orgName: org.name, regionCode: region.code, regionName: region.fullName, startMonth: req.startMonth!,
    };
    saveProjects([project, ...list]);
    return ok(projectRow(project), 201);
  }

  // [가짜 API] GET /projects/{id} · GET /projects/{id}/observations/points
  // 실제 담당: #103 이성훈 · 상태: 미협의 (완성본 ProjectService.detail · points)
  // 가정: 상세는 기록 수(전체 · 좌표 있음 · 보호등급 있음)와 최근 올린 기록 200줄(올린 차례 최근 → 행 순).
  //       지점은 좌표 있는 기록만 보호등급 있는 것 먼저 2만 개까지. 없는 프로젝트 404
  //       실패 화면은 sessionStorage['terre.mock.failOnce'] 에 "GET /projects/1" 처럼 넣어 본다
  const projectId = projectPath?.[2] ? Number(projectPath[2]) : null;
  const project = projectId == null ? undefined : loadProjects().find(p => p.id === projectId);
  if (projectId != null && method === 'GET') {
    if (!project) return fail(404, '없는 프로젝트입니다.');
    const obs = loadObservations()[project.id] ?? [];
    const order = (a: MockObservation, b: MockObservation) => b.uploadNo - a.uploadNo || a.rowNo - b.rowNo;
    if (!projectPath![3]) {
      const detail: ProjectDetail = {
        project: projectRow(project),
        records: obs.length,
        withCoordinates: obs.filter(o => o.lat != null).length,
        graded: obs.filter(o => o.grade).length,
        recent: [...obs].sort(order).slice(0, RECENT_ROWS).map(o => ({
          uploadNo: o.uploadNo, rowNo: o.rowNo, speciesName: o.speciesName, grade: o.grade, observedOn: shortDate(o),
          lat: o.lat, lng: o.lng, matched: o.matched,
        })),
      };
      return ok(detail);
    }
    if (projectPath![4]) {
      const geo = obs.filter(o => o.lat != null && o.lng != null);
      const points: ObservationPoints = {
        withCoordinates: geo.length, limit: MAP_POINTS,
        points: [...geo].sort((a, b) => Number(!a.grade) - Number(!b.grade) || order(a, b)).slice(0, MAP_POINTS)
          .map(o => ({ lat: o.lat!, lng: o.lng!, speciesName: o.speciesName, grade: o.grade, observedOn: shortDate(o) })),
      };
      return ok(points);
    }
  }

  // [가짜 API] POST /projects/{id}/observations (multipart, 필드 이름 file)
  // 실제 담당: #62 백승학 · 상태: 미협의 (가정은 api.ts 의 OBSERVATION_UPLOAD)
  // 가정: 모두 맞으면 201 ObservationUploadSaved 이고 올린 달이 그 프로젝트의 마지막 기록월이 된다. 틀린 행이 있으면 400 거절 응답(아무것도 저장하지 않음)
  //       CSV 가 아니면 400 NOT_CSV, 없는 프로젝트 404
  if (projectId != null && projectPath![3] && !projectPath![4] && method === 'POST') {
    if (!project) return fail(404, '없는 프로젝트입니다.');
    const file = body instanceof FormData ? body.get(OBSERVATION_UPLOAD.field) : null;
    if (!(file instanceof File) || !file.name.toLowerCase().endsWith('.csv')) {
      return fail(400, `CSV 파일(${OBSERVATION_UPLOAD.headers.join(', ')})만 올릴 수 있습니다.`, 'NOT_CSV');
    }
    const checked = checkObservationCsv(await file.arrayBuffer());
    if (!Array.isArray(checked)) return { status: 400, data: checked };
    const prev = loadObservations()[project.id] ?? [];
    const uploadNo = Math.max(0, ...prev.map(o => o.uploadNo)) + 1;
    const createdMonth = thisMonth();
    const rows = checked.map(r => ({ ...r, ...matchSpecies(r.speciesName), uploadNo, createdMonth }));
    addObservations(project.id, rows);
    const withCoordinates = rows.filter(r => r.lat != null).length;
    const saved: ObservationUploadSaved = {
      saved: true, uploadNo, rows: rows.length, withCoordinates, withoutCoordinates: rows.length - withCoordinates,
      graded: rows.filter(r => r.grade).length,
      unmatched: new Set(rows.filter(r => !r.matched).map(r => r.speciesName)).size,
    };
    return ok(saved, 201);
  }

  // [가짜 API] GET /report/frameworks?org=
  // 실제 담당: #59 이성훈 · 상태: 미협의
  // 가정: 기업이 첫 설정에서 고른 공시 기준(org_framework)을 framework.sort 순으로 200 [{ code, name }]. 건너뛰었으면 []
  //       기업 담당자는 자기 기업, 컨설턴트는 ?org= 의 기업
  // 컨설턴트가 기업을 고르지 않으면 다른 고객사의 예시를 대신 보여 주지 않는다.
  const reportOrg = me.org?.id ?? Number(params.get('org'));
  if (pathname.startsWith('/report/')) {
    if (!knownReportOrg(reportOrg)) return fail(400, '기업을 먼저 골라 주세요.');
    if (me.role === 'CORP' && params.has('org') && Number(params.get('org')) !== me.org?.id) return fail(403, '다른 기업의 보고서는 볼 수 없습니다.');
  }
  if (route === 'GET /report/frameworks') {
    const codes = orgFrameworks()[reportOrg] ?? [];
    return ok(publicFrameworks().filter(f => codes.includes(f.code)));
  }

  // [가짜 API] GET /report/summary?framework=&org=
  // 실제 담당: #59 이성훈 · 상태: 미협의
  // 가정: 공시 기준 하나의 근거 준비 수준(기업 전체) 200 ReportSummary. 없는 기준이면 404
  //       대응률 = 충족된 근거항목 ÷ 전체 근거항목(대조표 01 시트 B65. 설명 완료는 따로 세고 분모에는 넣는다). 0개면 null
  // TODO(API 협의): 기업마다 숫자가 달라야 하지만 가짜 API 는 모든 기업에 같은 예시 값을 준다
  //       저장한 근거 · 이유가 있으면 목록(GET /report/items)과 같은 값으로 다시 센다
  if (route === 'GET /report/summary') {
    const framework = publicFrameworks().find(f => f.code === params.get('framework'));
    const summary = framework && savedReportSummary(framework, reportOrg);
    if (!summary) return fail(404, '찾는 공시 기준이 없습니다.');
    return ok(summary);
  }

  // [가짜 API] GET /report/items?framework=&org=
  // 실제 담당: 미정 · 상태: 미협의
  // 가정: 공시 기준 하나의 근거항목 목록(indicator.sort 순) 200 ReportItem[]. 없는 기준이면 404
  //       상태(met · explained · unmet)별 개수는 GET /report/summary 와 같다. 상태 거르기는 화면이 한다
  // TODO(API 협의): 기업마다 근거가 달라야 하지만 가짜 API 는 모든 기업에 같은 예시 값을 준다
  if (route === 'GET /report/items') {
    const framework = publicFrameworks().find(f => f.code === params.get('framework'));
    if (!framework) return fail(404, '찾는 공시 기준이 없습니다.');
    return ok(savedReportItems(framework.code, reportOrg));
  }

  // [가짜 API] PDF 근거 후보 분석(#158). 주소 · 상황 고르기는 mockScreening.ts 에 둔다
  if (/^\/(uploads\/\d+\/screenings|screenings\/\d+)/.test(pathname)) {
    const res = mockScreeningRoute(method, pathname, params, body, me, {
      upload: id => loadJson<Record<string, MockUpload>>(UPLOADS_KEY, {})[id] ?? null,
      indicator: id => DEFAULT_FRAMEWORKS.flatMap(f => reportItems(f.code)).find(it => it.id === id && it.rule === 'corp') ?? null,
    });
    if (res) return res;
  }

  // [가짜 API] POST /uploads (multipart, 필드 이름 file)
  // 실제 담당: #60 이성훈 · 상태: 미협의
  // 가정: 201 UploadedFile. 파일이 없거나 형식이 틀리면 400, PDF 500 MiB·그 밖의 파일 30 MiB 초과는 413. 내용은 읽지 않는다
  if (route === 'POST /uploads') {
    if (me.role !== 'CORP') return fail(403, '기업 담당자만 근거를 올릴 수 있습니다.');
    const file = body instanceof FormData ? body.get('file') : null;
    if (!(file instanceof File)) return fail(400, '올릴 파일을 골라 주세요.');
    const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
    if (!UPLOAD_EXTENSIONS.includes(ext)) return fail(400, 'CSV · XLSX · PDF · Word 파일만 올릴 수 있습니다.');
    if (file.size > uploadMaxBytes(file.name)) return fail(413, 'PDF는 500 MiB 이하, 그 밖의 파일은 30 MiB 이하만 올릴 수 있습니다.');
    const uploads = loadJson<Record<string, MockUpload>>(UPLOADS_KEY, {});
    const id = Math.max(0, ...Object.keys(uploads).map(Number)) + 1;
    const saved: UploadedFile = { id, fileName: file.name, sizeBytes: file.size };
    // 분석 mock(#158)이 기업 · 파일을 구분하도록 기업 번호와 임의 표식만 더 적는다(내용은 저장하지 않는다)
    const token = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`;
    write(UPLOADS_KEY, JSON.stringify({ ...uploads, [id]: { ...saved, orgId: me.org?.id ?? null, token } }));
    return ok(saved, 201);
  }

  // [가짜 API] PUT /report/items/{id}/evidence?org=
  // 실제 담당: #60 이성훈 · 상태: 미협의
  // 가정: 200 ReportItem. 서버가 충족 · POTENTIAL(직접 입력)로 판정하고, 그 근거항목의 못 채운 이유는 지운다
  //       글 · 숫자 · 파일 중 하나도 없으면 400, 없는 파일 번호면 400, 없는 근거항목이면 404, 기업 담당자가 아니면 403
  // TODO(API 협의): 컨설턴트에게 입력 권한이 있는지. 지금은 기업 담당자만
  const itemSave = method === 'PUT' ? pathname.match(/^\/report\/items\/(\d+)\/(evidence|explanation)$/) : null;
  if (itemSave?.[2] === 'evidence') {
    if (me.role !== 'CORP') return fail(403, '기업 담당자만 근거를 입력할 수 있습니다.');
    const item = findReportItem(Number(itemSave[1]), reportOrg);
    if (!item) return fail(404, '찾는 근거항목이 없습니다.');
    const req = (body ?? {}) as Partial<EvidenceInput>;
    const valueText = textOrNull(req.valueText);
    const valueNum = typeof req.valueNum === 'number' && Number.isFinite(req.valueNum) ? req.valueNum : null;
    const upload = req.uploadId != null ? loadJson<Record<string, UploadedFile>>(UPLOADS_KEY, {})[req.uploadId] : null;
    if (req.uploadId != null && !upload) return fail(400, '올린 파일을 찾지 못했습니다. 파일을 다시 골라 주세요.');
    if (valueText == null && valueNum == null && !upload) return fail(400, '근거 내용을 적거나 파일을 첨부해 주세요.');
    const evidence: ItemEvidence = {
      valueText,
      valueNum,
      unit: valueNum != null ? textOrNull(req.unit) : null,
      sourceKind: 'MANUAL',
      sourceLabel: upload ? upload.fileName : '직접 입력',
      verification: 'POTENTIAL',
      uploadId: upload?.id ?? null,
      fileName: upload?.fileName ?? null,
      updatedAt: new Date().toISOString(),
    };
    saveReportItem(item.id, { evidence, explanation: null }, reportOrg);
    return ok({ ...item, status: 'met', evidence, explanation: null } satisfies ReportItem);
  }

  // [가짜 API] PUT /report/items/{id}/explanation?org=
  // 실제 담당: #60 이성훈 · 상태: 미협의
  // 가정: 200 ReportItem. 서버가 설명 완료로 판정하고(대응률 분자에서 빠지고 분모에는 남는다), 그 근거항목의 근거는 지운다
  //       종류별 필수 칸(해당 없음: 사유 / 측정 불가: 사유 · 개선 계획 / 추정값: 추정값 · 산출 방법 · 가정)이 비면 400
  if (itemSave?.[2] === 'explanation') {
    if (me.role !== 'CORP') return fail(403, '기업 담당자만 못 채운 이유를 적을 수 있습니다.');
    const item = findReportItem(Number(itemSave[1]), reportOrg);
    if (!item) return fail(404, '찾는 근거항목이 없습니다.');
    const req = (body ?? {}) as Partial<ExplanationInput>;
    const kinds: ExplanationKind[] = ['NOT_MATERIAL', 'NOT_MEASURABLE', 'ESTIMATE'];
    if (!req.kind || !kinds.includes(req.kind)) return fail(400, '못 채운 이유의 종류를 골라 주세요.');
    const est = req.kind === 'ESTIMATE';
    if (!est && blank(req.reason)) return fail(400, '사유를 적어 주세요.');
    if (req.kind === 'NOT_MEASURABLE' && blank(req.plan)) return fail(400, '개선 계획을 적어 주세요.');
    if (est && (blank(req.estimateValue) || blank(req.method) || blank(req.assumption)))
      return fail(400, '추정값 · 산출 방법 · 가정을 모두 적어 주세요.');
    const explanation: ItemExplanation = {
      kind: req.kind,
      reason: est ? null : textOrNull(req.reason),
      plan: req.kind === 'NOT_MEASURABLE' ? textOrNull(req.plan) : null,
      estimateValue: est ? textOrNull(req.estimateValue) : null,
      method: est ? textOrNull(req.method) : null,
      assumption: est ? textOrNull(req.assumption) : null,
    };
    saveReportItem(item.id, { evidence: null, explanation, savedAt: new Date().toISOString() }, reportOrg);
    return ok({ ...item, status: 'explained', evidence: null, explanation } satisfies ReportItem);
  }

  // [가짜 API] POST /report/exports?org=, GET /report/exports/{id}?org=
  // 실제 담당: #71 · #85 이성훈 · 상태: 미협의
  // 가정: 만들기 요청은 202 ReportExport(QUEUED). 상태는 QUEUED → RUNNING → DONE(downloadUrl · fileName) 또는 FAILED(message)
  //       같은 범위 · 공시 기준 · 형식이 아직 만드는 중이면 409, 없는 공시 기준 · 사업장 · 내보내기면 404
  //       기업 담당자는 자기 기업, 컨설턴트는 ?org= 의 기업. 관리자 · 모르는 기업(예: ?org=999)이면 403(접근 거절 확인용)
  // TODO(API 협의): 컨설턴트가 내보낼 수 있는지, 담당 기업을 어떻게 가리는지
  const exportPath = pathname.match(/^\/report\/exports(?:\/(\d+))?$/);
  if (exportPath && (route === 'POST /report/exports' || (method === 'GET' && exportPath[1]))) {
    if (me.role === 'ADMIN' || !knownReportOrg(reportOrg)) return fail(403, '이 기업의 보고서를 내보낼 권한이 없습니다.');
    const saved = loadJson<Record<string, MockExport>>(EXPORTS_KEY, {});
    if (method === 'GET') {
      const x = saved[exportPath[1]];
      if (!x) return fail(404, '찾는 내보내기가 없습니다.');
      if (x.orgId !== reportOrg) return fail(403, '이 기업의 보고서를 내보낼 권한이 없습니다.');
      return ok(exportState(x));
    }
    const req = (body ?? {}) as Partial<ExportInput>;
    const formats: ReportFormat[] = ['PDF', 'XLSX'];
    if (!req.format || !formats.includes(req.format)) return fail(400, '내보낼 파일 형식을 골라 주세요.');
    if (!loadFrameworks().some(f => f.code === req.framework)) return fail(404, '찾는 공시 기준이 없습니다.');
    const siteId = req.siteId ?? null;
    if (siteId != null && !loadSites().some(s => s.id === siteId && s.orgId === reportOrg)) return fail(404, '찾는 사업장이 없습니다.');
    const busy = Object.values(saved).some(x => x.orgId === reportOrg && x.format === req.format && x.framework === req.framework
      && x.siteId === siteId && ['QUEUED', 'RUNNING'].includes(exportState(x).status));
    if (busy) return fail(409, '같은 파일을 만들고 있습니다. 끝날 때까지 기다려 주세요.', 'EXPORT_IN_PROGRESS');
    const id = Math.max(0, ...Object.keys(saved).map(Number)) + 1;
    const x: MockExport = { id, orgId: reportOrg, format: req.format, framework: req.framework!, siteId, createdAt: new Date().toISOString() };
    write(EXPORTS_KEY, JSON.stringify({ ...saved, [id]: x }));
    return ok(exportState(x), 202);
  }

  // [가짜 API] POST /admin/frameworks · PUT /admin/frameworks/{code} · GET /admin/frameworks
  // 실제 담당: #16 이성훈 · 상태: 등록 · 수정은 반영(!99, AdminFrameworkController 와 같은 경로 · 필드 · 검증 문구 · 오류 코드)
  //       GET /admin/frameworks 는 아직 백엔드에 없다(#17 에서 요청). 가정: 200 AdminFramework[](sort 순)
  //       sessionStorage['terre.mock.noAdminFrameworkList'] 에 값을 넣으면 그 GET 을 오류 코드 없이 답한다. 값이 "404" 면 404
  //       (경로째 없는 서버), 그 밖의 값이면 405(지금 실제 서버: 같은 경로에 POST 만 있음). 그러면 화면은 공용 GET /frameworks 를
  //       대신 받고 sort 가 빈다
  //       서버처럼 권한 확인(SecurityConfig 의 /api/v1/admin/** → ADMIN, 보안 필터)이 입력 검증(@Valid)과 주소 · 메서드 판단보다 먼저다.
  //       값은 자르지 않고 받은 그대로 저장한다
  //       실패 화면은 failOnce · loseResponse 에 "POST /admin/frameworks" 처럼 넣어 본다
  const fwPath = pathname.match(/^\/admin\/frameworks(?:\/([^/]+))?$/);
  if (fwPath) {
    if (me.role !== 'ADMIN') return fail(403, '권한이 없습니다.', 'FORBIDDEN');
    if (route === 'GET /admin/frameworks') {
      const missing = read(NO_ADMIN_FRAMEWORK_LIST_KEY);
      if (missing) return fail(missing === '404' ? 404 : 405, '');
      return ok(loadFrameworks());
    }
    const registering = route === 'POST /admin/frameworks';
    const updating = method === 'PUT' && fwPath[1] != null;
    if (registering || updating) {
      const req = (body ?? {}) as Partial<Record<keyof FrameworkRegisterRequest, unknown>>;
      const invalid = frameworkBodyProblem(req, registering);
      if (invalid) return invalid;
      const list = loadFrameworks();
      const next: AdminFramework = {
        code: registering ? (req.code as string) : decodeURIComponent(fwPath[1] ?? ''),
        name: req.name as string,
        version: (req.version as string | null | undefined) ?? null,
        sort: req.sort as number,
      };
      if (registering) {
        const key = serverCodeKey(next.code);
        if (!key) return fail(400, '공시 기준 코드에는 공백 · 밑줄(_) · 가운뎃점(·) 말고 다른 글자가 하나 이상 있어야 합니다.', 'FRAMEWORK_CODE_INVALID');
        if (list.some(f => f.code === next.code)) return fail(409, '이미 등록된 공시 기준 코드입니다.', 'FRAMEWORK_ALREADY_EXISTS');
        if (list.some(f => serverCodeKey(f.code) === key)) {
          return fail(409, '이미 등록된 공시 기준 코드와 대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 등록할 수 없습니다.', 'FRAMEWORK_CODE_CONFLICT');
        }
        write(FRAMEWORKS_KEY, JSON.stringify([...list, next]));
        return ok(next, 201);
      }
      if (!list.some(f => f.code === next.code)) return fail(404, '공시 기준을 찾을 수 없습니다.', 'FRAMEWORK_NOT_FOUND');
      write(FRAMEWORKS_KEY, JSON.stringify(list.map(f => (f.code === next.code ? next : f))));
      return ok(next);
    }
  }

  // [가짜 API] GET · PUT /admin/service-settings
  // 실제 담당: #97 · 상태: 반영(!103, ServiceSettingsController 와 같은 경로 · 필드 · 검증 문구 · 오류 코드)
  // 다른 점: 고를 수 있는 원본 열은 합성 두 개(목 · 과)뿐이고, 설정 전체가 한 값이라 손상도 전체 단위로만 흉내 낸다
  //       sessionStorage['terre.mock.serviceSettings'] 에 JSON 이 아닌 값을 넣으면 손상된 설정(status INVALID, 카드 빈 객체)이 된다
  //       서버처럼 권한 확인(관리자 외 403)이 입력 검증보다 먼저다. 저장하면 다음 GET /regions/species 부터 바로 반영된다
  //       실패 화면은 failOnce · loseResponse 에 "PUT /admin/service-settings" 처럼 넣어 본다
  if (pathname === '/admin/service-settings') {
    if (me.role !== 'ADMIN') return fail(403, '권한이 없습니다.', 'FORBIDDEN');
    if (method === 'GET') return ok(serviceSettingsView());
    if (method === 'PUT') {
      const invalid = serviceSettingsProblem(body);
      if (invalid) return invalid;
      const req = body as StoredSettings;
      const next: StoredSettings = {
        paywallEnabled: req.paywallEnabled, freeIssueGroups: [...req.freeIssueGroups], freeIssueLimit: req.freeIssueLimit,
        speciesFieldsByRole: { CORP: [...req.speciesFieldsByRole.CORP], CONSULTANT: [...req.speciesFieldsByRole.CONSULTANT], ADMIN: [...req.speciesFieldsByRole.ADMIN] },
      };
      write(SERVICE_SETTINGS_KEY, JSON.stringify(next));
      return ok(serviceSettingsView());
    }
  }

  // [가짜 API] POST /admin/isic5-mappings · GET /admin/isic5-mappings/versions · POST /admin/isic5-mappings/{id}/activate
  // 실제 담당: #107 백승학 · 상태: 반영(!81, AdminIndustryMappingController 와 같은 경로 · 필드 · 응답 모양)
  // 다른 점: 엑셀을 읽지 않는다. 미리보기 후보는 늘 아래 합성 업종이고, 지문만 올린 파일 바이트의 실제 SHA-256 이다
  //       파일 이름에 invalid 가 있으면 검증 실패(200 valid=false), .xlsx 가 아니거나 비었거나 10MiB 를 넘으면 400
  //       같은 지문을 다시 적용하면 서버처럼 기존 버전을 다시 쓴다(활성이면 그대로, 아니면 되살린다)
  //       실패 화면은 sessionStorage['terre.mock.failOnce'] 에 "POST /admin/isic5-mappings" 처럼 넣어 본다
  const isic5Path = pathname.match(/^\/admin\/isic5-mappings(?:\/(versions)|\/(\d+)\/(activate))?$/);
  if (isic5Path) {
    if (me.role !== 'ADMIN') return fail(403, '이 기능을 쓸 권한이 없습니다.', 'FORBIDDEN');
    const versions = loadJson<IndustryMappingVersion[]>(ISIC5_VERSIONS_KEY, []);
    if (route === 'GET /admin/isic5-mappings/versions') return ok([...versions].sort((a, b) => b.id - a.id));
    if (method === 'POST' && isic5Path[3]) {
      const target = versions.find(v => v.id === Number(isic5Path[2]));
      if (!target) return fail(404, '국제 업종 연계 버전을 찾을 수 없습니다.', 'INDUSTRY_MAPPING_NOT_FOUND');
      if (!target.canActivate) return fail(409, '현재 업종 목록 또는 복원할 연계 근거를 확인해 주세요.', 'INDUSTRY_MAPPING_CONFLICT');
      const next = versions.map(v => ({ ...v, active: v.id === target.id }));
      write(ISIC5_VERSIONS_KEY, JSON.stringify(next));
      return ok(next.find(v => v.id === target.id));
    }
    if (route === 'POST /admin/isic5-mappings') {
      const form = body instanceof FormData ? body : null;
      const file = form?.get('file');
      const name = file instanceof File ? file.name : '';
      if (!(file instanceof File) || !name.toLowerCase().endsWith('.xlsx') || file.size < 1 || file.size > ISIC5_MAPPING_MAX_BYTES) {
        return fail(400, '10MiB 이하의 올바른 ISIC5 연계 엑셀(.xlsx)을 확인해 주세요.', 'INDUSTRY_MAPPING_INVALID');
      }
      const rawLabel = form?.get('label');
      let label = typeof rawLabel === 'string' && rawLabel.trim() ? rawLabel.trim() : ISIC5_DEFAULT_LABEL;
      if (label.length > 200) return fail(400, '10MiB 이하의 올바른 ISIC5 연계 엑셀(.xlsx)을 확인해 주세요.', 'INDUSTRY_MAPPING_INVALID');
      const apply = form?.get('apply') === 'true';
      const fileSha256 = await sha256Hex(await file.arrayBuffer());
      const errors = name.toLowerCase().includes('invalid') ? ['행=3 열=C 종류=MISSING_ISIC5', '행=5 열=A 종류=UNKNOWN_KSIC'] : [];
      const mappings = isic5Previews();
      const counts = {
        rowCount: ISIC5_SYNTHETIC_ROWS,
        industryCount: mappings.length,
        candidateCount: mappings.reduce((n, m) => n + m.candidates.length, 0),
        autoMappedCount: mappings.filter(m => m.status === 'AUTO_MAPPED').length,
        requiresActivityDetailCount: mappings.filter(m => m.status === 'REQUIRES_ACTIVITY_DETAIL').length,
      };
      let versionId: number | null = null;
      if (apply && !errors.length) {
        const known = versions.find(v => v.fileSha256 === fileSha256 && v.canActivate);
        let next = versions;
        if (known) {
          versionId = known.id;
          label = known.label;
          if (!known.active) next = versions.map(v => ({ ...v, active: v.id === known.id }));
        } else {
          versionId = Math.max(0, ...versions.map(v => v.id)) + 1;
          next = [...versions.map(v => ({ ...v, active: false })), {
            id: versionId, label, fileName: name, fileSha256, uploadedAt: new Date().toISOString(), active: true,
            sources: { ...ISIC5_SOURCES }, ...counts, canActivate: true,
          }];
        }
        write(ISIC5_VERSIONS_KEY, JSON.stringify(next));
      }
      const res: IndustryMappingUpload = {
        valid: !errors.length, applied: versionId != null, versionId, label, fileSha256, ...counts, errors, warnings: [], mappings,
      };
      return ok(res);
    }
  }

  return fail(404, `가짜 API 에 없는 주소입니다: ${route}`);
}
