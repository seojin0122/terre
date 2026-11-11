// 백엔드 API 호출. 로그인 토큰은 HttpOnly 쿠키라 스크립트가 만지지 않는다.

import { createHttpClient } from './httpClient';
export { ApiError } from './httpClient';
const client = createHttpClient();
const call = client.request;
export const setUnauthorizedHandler = client.setUnauthorizedHandler;
export const setSessionChangeHandler = client.setSessionChangeHandler;
/** 보고서 조회 범위에 이 계정이 볼 수 없는 비공개 문서 근거가 있을 때 서버가 주는 오류 코드(권한은 그대로, 이유만 구분) */
export const PRIVATE_EVIDENCE = 'REPORT_PRIVATE_EVIDENCE';

let metaCache: Promise<Meta> | null = null;
/** 서비스 정보(출처 · 그룹 기준 · 분석 반경 · 첫 설정 선택지). 한 번 받아 두고 같이 쓴다 */
export const getMeta = () => (metaCache ??= call<Meta>('GET', '/meta').catch(e => { metaCache = null; throw e; }));

let refCache: Promise<DiagReference> | null = null;
/** 진단 입력 선택지(압력 · 발전원). 업종 고르기 같은 작은 부품이 같이 쓴다 */
export const getReference = () => (refCache ??= call<DiagReference>('GET', '/reference/diagnosis').catch(e => { refCache = null; throw e; }));

export const api = {
  get: <T>(p: string) => call<T>('GET', p),
  post: <T>(p: string, b?: unknown) => call<T>('POST', p, b ?? {}),
  put: <T>(p: string, b?: unknown) => call<T>('PUT', p, b ?? {}),
  del: <T>(p: string) => call<T>('DELETE', p),
  /** 파일 올리기. 서버가 틀린 행을 알려 주는 경우가 있어 응답 본문(data)도 오류에 담는다 */
  upload: <T>(p: string, form: FormData) => call<T>('POST', p, form),
  /** 파일 조각 보내기(큰 파일을 나눠 올린다) */
  putBytes: <T>(p: string, bytes: Blob) => call<T>('PUT', p, bytes),
  patch: <T>(p: string, b?: unknown) => call<T>('PATCH', p, b ?? {}),
  /** 파일 내용을 메모리로 받는다(저장 창을 띄우지 않는다) */
  fileBytes: async (p: string) => (await client.file(p)).blob.arrayBuffer(),
  download: async (p: string, fallbackName = 'download') => {
    const { blob, disposition } = await client.file(p);
    const encodedName = /filename\*=UTF-8''([^;]+)/i.exec(disposition ?? '')?.[1];
    const plainName = /filename="?([^";]+)"?/i.exec(disposition ?? '')?.[1];
    let name = plainName ?? fallbackName;
    if (encodedName) { try { name = decodeURIComponent(encodedName); } catch { /* 서버의 일반 파일명으로 저장한다 */ } }
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url; link.download = name; link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },
};

/** 양식이 열린 계정에 쓰기를 고정한다. 계정이 바뀐 뒤 남은 비동기 콜백도 재사용하지 않는다. */
export function bindApiToCurrentSession() {
  const context = client.captureWriteContext();
  return {
    ...api,
    post: <T>(p: string, b?: unknown) => call<T>('POST', p, b ?? {}, context),
    put: <T>(p: string, b?: unknown) => call<T>('PUT', p, b ?? {}, context),
    del: <T>(p: string) => call<T>('DELETE', p, undefined, context),
    patch: <T>(p: string, b?: unknown) => call<T>('PATCH', p, b ?? {}, context),
    upload: <T>(p: string, form: FormData) => call<T>('POST', p, form, context),
    putBytes: <T>(p: string, bytes: Blob) => call<T>('PUT', p, bytes, context),
    assertCurrent: () => client.assertWriteContext(context),
  };
}

// ── 응답 모양 ───────────────────────────────────────────────
export type Role = 'CORP' | 'CONSULTANT' | 'ADMIN';
export interface Me {
  status: 'PENDING' | 'ACTIVE' | 'DISABLED';
  id: number; email: string; name: string; role: Role;
  org: { id?: number; name?: string; plan?: string };
  frameworks: string[]; onboarded: boolean; userType: string | null;
  /** 유료 잠금 사용 여부(설정 plan.paywall_enabled). 꺼져 있으면 무료 · 유료 표시를 하지 않는다 */
  paywall: boolean;
}
export interface Framework { code: string; name: string; version: string; indicator_count: number }
export type Confidence = 'HIGH' | 'MEDIUM' | 'LOW';

export interface RegionHit { code: string; name: string; fullName: string; level: 'SIDO' | 'SGG' | 'EMD'; bbox: number[] }
/** 지역 요약. 여러 읍면동을 함께 고르면 codes 에 모두 들어 있고 면적 · 고도 · 보호지역은 합친 영역 기준 */
export interface RegionDetail {
  code: string; name: string; fullName: string; level: 'SIDO' | 'SGG' | 'EMD'; parentCode: string | null; codes: string[];
  bbox: number[]; center: number[]; areaKm2: number; boundarySource: string;
  geometry: GeoJSON.MultiPolygon;
  elevation: { minM: number | null; maxM: number | null; meanM: number | null; source: string } | null;
  /** 보호지역 자료가 있는지. 없으면 겹치는 보호지역은 0건이 아니라 '데이터 없음' */
  protectedLayer: boolean;
  /** 지정 한 건씩(이름이 같아도 제도가 다르면 따로). overlapKm2 는 반올림한 표시값이라 아주 작게 겹치면 0 */
  protectedAreas: { id: number; kind: string; kindName: string; name: string; overlapKm2: number; shareOfRegion: number; source: string; asOf?: string | null; confidence: Confidence }[];
  /** 국립공원 주변 3km 를 뺀 합계: 지정 건수, 겹친 부분을 합친(두 번 세지 않은) 면적 */
  protectedTotal: { designations: number; overlapKm2: number; shareOfRegion: number };
  species: { endangeredCount: number; grade1: number; grade2: number; lastObservedYear: number | null; source: string | null; confidence: Confidence; note: string; dataAvailable: boolean };
}
/** 프레임워크 간 지표 대응표(기능명세 23행): 대조표 07 의 공식 대응을 근거항목끼리 이은 것 */
export interface CrosswalkLink { indicatorId: number; framework: string; code: string; name: string; disclosureCode: string | null; rule: string; inputType: string | null; siteScoped: boolean; status: EvStatus | null }
export interface CrosswalkRow extends Omit<CrosswalkLink, 'status'> {
  status: EvStatus | null; crosswalk: string | null; links: CrosswalkLink[]; unresolved: string[]; hasInput: boolean;
}
/** 근거 검토(기능명세 31행): 종 · 지역 후보와 근거 상태 */
export type CandidateStatus = 'UNREVIEWED' | 'KEEP' | 'NEED_MORE' | 'EXCLUDED';
export interface SpeciesCandidate {
  id: number; regionCode: string; regionName: string; projectId: number | null; project: string | null; ktsn: string | null;
  speciesName: string; grade: string | null; sourceKind: 'DOCUMENT' | 'PUBLIC_RECORD' | 'MANUAL'; sourceLabel: string; sourceRef: string;
  quote: string | null; mentionCount: number | null; observedYear: number | null; license: string | null; extractor: string | null;
  hasFile: boolean; status: CandidateStatus; statusComment: string | null; reviewedBy: string | null; reviewedAt: string | null; createdAt: string;
}
export interface CandidateLog { fromStatus: CandidateStatus; toStatus: CandidateStatus; comment: string | null; reviewedBy: string | null; reviewedAt: string }
export interface ExtractResult { fileName: string; fileKind: string; units: number; extractor: string; mentions: number; created: number; duplicates: number; warnings: string[] }
/** 모니터링(기능명세 28~30행): 고객 프로젝트의 KPI · 월별 측정값 · 성과(기간 안 마지막 측정값 기준) */
export interface MonitoringValue { month: string; value: number; source: 'DIRECT' | 'CSV'; note: string | null }
export interface MonitoringKpi {
  id: number; name: string; unit: string; activityCode: string | null; activityName: string | null;
  baseline: number; baselineMonth: string; target: number; targetMonth: string | null; indicatorCodes: string[]; note: string | null;
  values: MonitoringValue[]; latest: MonitoringValue | null;
  /** 기준선 대비 변화율(0.12 = 12%) · 목표 대비 달성률(1 = 달성). 계산할 수 없으면 null */
  changeRate: number | null; achievement: number | null;
}
export interface MonitoringView {
  projectId: number; orgName: string; regionName: string | null; startMonth: string; contractStatus: 'NONE' | 'ACTIVE' | 'ENDED';
  from: string | null; to: string | null; kpis: MonitoringKpi[];
  indicatorOptions: { code: string; framework: string; name: string }[];
  activities: { code: string; name: string; groupName: string }[];
}
export interface KpiBody {
  name: string; unit: string; activityCode: string | null; baseline: number; baselineMonth: string; target: number;
  targetMonth: string | null; indicatorCodes: string[]; note: string | null;
}
export interface MonitoringCsvResult { saved: boolean; rows: number; kpis: number; errors: { row: number; reason: string }[]; errorCount: number }
/** 지도 레이어(관리자 레이어 설정의 공개 레이어, 등록 순서). revision 은 레이어가 바뀌면 달라져 타일 주소에 붙인다 */
export interface MapLayer {
  code: string; name: string; color: string; defaultOn: boolean; sensitiveArea: boolean; sensitiveType: string | null;
  source: string | null; refDate: string | null; dashed: boolean;
}
export interface MapLayers { revision: string; layers: MapLayer[] }
/** 보호종 사진 카드: 역할별 표시 항목과 사진 정보. 관측 위치는 보내지 않는다. */
export interface SpeciesCard {
  ktsn: string; koreanName: string | null; grade: string | null; photoUrl: string | null; photoCredit: string | null; photoPage: string | null;
  displayFields?: { key: string; label: string; value: string | null }[];
}
/** 위치 민감도: 높음 · 보통 · 낮음 · 데이터 없음 */
export type LocationLevel = 'HIGH' | 'MID' | 'LOW' | 'ND';
/** 확인 우선 그룹. 해당 없음(NOT_RELEVANT)은 화면에 보이지 않는다 */
export type GroupCode = 'FIRST' | 'CHECK' | 'REFERENCE' | 'INCALCULABLE' | 'NOT_RELEVANT';
/** 발전업: auto(업종이 발전원을 정함) · select(사업장이 발전원을 고름) · none */
export type EnergyMode = 'auto' | 'select' | 'none';

/** 국제 업종 연결은 압력 대조표의 기존 ISIC 연결·점수와 별도로 관리한다. */
export interface IndustryMapping {
  edition: string;
  status: 'AUTO_MAPPED' | 'REQUIRES_ACTIVITY_DETAIL' | 'UNMAPPED';
  mappedCode: string | null;
  requiresActivityDetail: boolean;
  candidates: { code: string; title: string }[];
  provenance: { versionId: number; label: string; fileSha256: string; sources: Record<string, string> };
}

export interface Site {
  id: number; name: string; activityNote: string | null; processText: string | null; scaleText: string | null; materialText: string | null;
  scaleM2: number | null;
  lat: number; lng: number; regionCode: string | null; regionName: string | null; industryCode: string | null; industryName: string | null;
  industryScheme: string | null; multiIsic: boolean;
  energyMode: EnergyMode | null; energySource: string | null; energySourceName: string | null;
  areaHa: number | null; hasBoundary: boolean;
  /** 최근 진단의 위치 민감도와 그룹별 이슈 수. 진단 전이면 null */
  locationLevel: LocationLevel | null; priorityFirst: number | null; priorityCheck: number | null; priorityRef: number | null;
  orgId: number; orgName: string; lastAssessmentId: number | null; lastAssessedAt: string | null; topIssue: string | null;
}
/** 사업장 상세: 영역(폴리곤)까지 */
export interface SiteDetail extends Site { boundary: GeoJSON.MultiPolygon | GeoJSON.Polygon | null }
/** 사업장 등록 · 수정 요청 */
export interface SiteBody {
  name: string; lat: number; lng: number; industryCode: string | null; areaHa: number | null;
  orgId?: number; boundary: GeoJSON.Polygon | GeoJSON.MultiPolygon | null; energySource: string | null;
  activityNote: string | null; processText: string | null; scaleText: string | null; materialText: string | null;
  scaleM2: number | null;
}
/** 저장된 사업장 값으로 수정 요청을 만든다(patch 만 바꾼다). 영역은 그대로 다시 보낸다(null 이면 지워진다) */
export const siteBody = (s: SiteDetail, patch: Partial<SiteBody> = {}): SiteBody => ({
  name: s.name, lat: s.lat, lng: s.lng, industryCode: s.industryScheme === 'KSIC11' ? s.industryCode : null, areaHa: s.areaHa,
  boundary: s.boundary ?? null, energySource: s.energySource, activityNote: s.activityNote, processText: s.processText,
  scaleText: s.scaleText, scaleM2: s.scaleM2, materialText: s.materialText, ...patch,
});
/** 사업장 좌표 기준 반경 안 집계 · 민감지역 내 · 근접 판정(진단 없이) */
export interface SiteNearby {
  siteId: number; coreRadiusM: number; radiiM: number[];
  protectedAreas: { id: number; kind: string; kindName: string; name: string; distanceM: number; inside: boolean; overlapM2: Record<string, number>; source: string }[];
  /** 민감지역 판정에 사용하도록 설정한 자료. 일반 보호지역 집계와 구분한다. */
  sensitiveAreas: SiteNearby['protectedAreas'];
  /** 반경(m) → 그 원과 겹친 보호지역 면적(m², 합집합) */
  protectedUnionM2: Record<string, number>;
  /** speciesMinRadiusM 보다 작은 반경은 빠져 있다(위치를 짐작하게 할 수 있어 종 수를 내지 않음) */
  species: { radiusM: number; total: number; grade1: number; grade2: number }[];
  speciesMinRadiusM: number;
  sources: string[];
  /** 일반 보호지역 자료 · 민감지역 판정용 자료 · 좌표가 있는 종 관측 기록이 있는지 */
  protectedLayer: boolean; sensitiveLayer: boolean; speciesLayer: boolean;
}
/** KSIC 검색 결과. isicCodes/isicNames/multiIsic는 기존 압력 근거(Rev.4), industryMapping은 별도 Rev.5 연결이다. */
export interface IndustryHit {
  code: string; name: string; isicCodes: string | null; isicNames: string | null; multiIsic: boolean; encoreRows: number | null; energyMode: EnergyMode | null;
  industryMapping?: IndustryMapping | null;
}
export interface DiagReference {
  pressures: { code: string; name: string; short_name: string; driver: string | null }[];
  energySources: { code: string; name: string }[];
  tableVersions: { id: number; kind: string; label: string; uploaded_at: string | null; data_version: string | null; ref_date: string | null }[];
}
/** 압력 하나(대조표 값 그대로). driver 는 IPBES 동인 이름 */
export interface Pressure { code: string; name: string; driver: string | null; level: string; levelLabel: string | null; score: number | null; source: string; verification: string }
export interface OpenIssue {
  rank: number; locked: false; code: string; name: string; shortName: string;
  group: GroupCode | null; groupName: string | null;
  pressureLevel: string | null; pressureLevelLabel: string | null; locationLevel: string | null;
  /** 압력 점수 × 위치 점수(위치 미반영 · 산정 불가면 null) */
  product: number | null; noLocation: boolean; locationNote: string | null; evidence: string[] | null;
  verification?: string | null;
}
/** 무료 상태에서 잠긴 이슈: 그룹만 온다 */
export interface LockedIssue { rank: number; locked: true; group: GroupCode | null }
export type Issue = OpenIssue | LockedIssue;
export interface PriorityRuleNums { firstMin: number; checkMin: number; noLocationFirstMin: number; noLocationCheckMin: number }
export interface Legend {
  pressureLevels: { code: string; name: string; score: number }[];
  locationLevels: { code: string; name: string; score: number; rule: string }[];
  groups: { code: string; name: string; shown: boolean }[];
  rule: PriorityRuleNums;
}
export type GroupCounts = Record<'FIRST' | 'CHECK' | 'REFERENCE' | 'INCALCULABLE', number>;
export interface DiagSummary {
  locationLevel?: LocationLevel; locationReasons?: string[]; insideSensitive?: boolean;
  coreRadiusM?: number; radiiM?: number[];
  protectedWithinCore?: number; speciesWithinCore?: number; endangeredWithinCore?: number;
  /** 진단 때 보호지역 자료가 있었는지. false 면 보호지역 수 · 안 여부 · 가장 가까운 곳은 '데이터 없음' */
  protectedLayerAvailable?: boolean;
  /** 그중 근거 검토에서 승인된 후보가 사업장 읍면동에 있는 종 수(Verified) */
  endangeredVerified?: number;
  /** 기준 반경 안 멸종위기 야생생물 종명(endangeredWithinCore 와 같은 집계). 없으면 이 진단에 종명이 남아 있지 않은 것이고, 적으면 일부만 제공된 것이다 */
  endangeredSpecies?: string[];
  /** 진단 때 종 관측 자료가 있었는지. 비어 있으면 알 수 없다(이때 종 수 0 은 '기록 없음'으로 보이지 않는다) */
  speciesLayerAvailable?: boolean;
  /** 기준 반경을 덮는 확인된 조사 범위가 있었는지 */
  speciesSurveyed?: boolean;
  groupCounts?: GroupCounts; topIssue: string | null;
  industry?: { code: string; name: string; isicCodes: string | null; multiActivity: boolean; multiIsic: boolean; energySource: string | null; industryMapping?: IndustryMapping | null };
  table?: { label?: string | null; dataVersion?: string | null; refDate?: string | null };
}
/** 진단 이력 한 줄(GET /sites/{id}/assessments) */
export interface AssessmentHistoryRow {
  id: number; createdAt: string; locationLevel: string | null; groupCounts: GroupCounts | null;
  tableLabels: string[]; inputCurrent: boolean; referenceCurrent: boolean;
}
export interface Assessment {
  id: number; site: Site; createdAt: string;
  /** 저장 당시 입력이 현재 사업장과 맞는지 서버가 확인한다. 과거 결과는 stale이어도 열람할 수 있다. */
  stale: boolean; staleReason: string | null; actionSnapshotAvailable: boolean;
  /** 이 진단에 고정한 보호등급의 기준과, 고정한 등급과 지금 공식 등급이 다른 종이 있는지 */
  speciesGradeBasis: string; speciesGradeChanged: boolean;
  /** 이 진단에 쓴 대조표와 지금 적용 중인 대조표가 다른 종류. 진단 결과는 바뀌지 않는다 */
  referenceChanges?: { kind: string; usedLabel: string; activeLabel: string }[];
  tableVersions: { id: number; kind: string; label: string; dataVersion: string | null; refDate: string | null }[];
  input: { industryCode: string; industryName: string; areaHa: number | null; processText: string | null; scaleText: string | null; scaleM2?: number | null; materialText: string | null };
  summary: DiagSummary;
  legend: Legend;
  settingsId?: string | null;
  spatial: { lat: number; lng: number; region: { code: string; fullName: string } | null; coastDistanceM: number | null;
    /** null: 이 진단을 저장할 때 가까운 민감지역 목록을 남기지 않았다(2026-11-05 이전 진단). '없음'이 아니다 */
    nearest: { kind: string; kindName: string; name: string; distanceM: number }[] | null };
  pressures: Pressure[]; issues: Issue[];
  /** 무료 이용에서 내용을 여는 이슈 수 · 그룹(빈 목록이면 그룹을 가리지 않음). 잠금이 없으면 null */
  issueLimit: number | null; issueGroups: GroupCode[] | null;
}
export interface Meta {
  tableVersions: { kind: string; label: string }[];
  sources: { code: string; name: string; provider: string; license: string; asOf: string | null; usedFor: string; url: string | null }[];
  thresholds: { priority: PriorityRuleNums };
  analysis: { radiiKm: number[]; coreKm: number };
  userTypes: string[];
}
/** 활동 추천 묶음(이슈 하나 · 활동 그룹 하나). code 는 활동 그룹 이름이라 이슈가 다르면 같은 code 가 또 나올 수 있다 */
export interface ActionGroup {
  code: string; name: string; issueCode: string; issueName: string; issueGroup: GroupCode | null; issueGroupName: string | null;
  effect: string | null; difficulty: string | null; steps: string[];
  activities: { code: string; name: string; mitigationStep: string | null; difficulty: string | null; effect: string | null; ecosystem: string | null; description: string | null; execAvailable: string | null }[];
}
export type ActionSort = 'priority' | 'effect' | 'difficulty';
export type EvState = 'SECURED' | 'OBTAINABLE' | 'CORP_INPUT';
export interface Evidence {
  id: number; siteId: number | null; siteName: string | null; valueText: string | null; sourceKind: string; sourceLabel: string | null;
  confidence: Confidence; verification: string; fileName: string | null; uploadId: number | null; origin: string; updatedAt: string;
  valueNum: number | null; unit: string | null;
  materialId?: number | null; materialFileId?: number | null; materialRevisionNo?: number | null; pageRef?: string | null;
}
/** 근거항목의 충족 여부: 충족 · 설명 완료(해당 없음 · 측정 불가) · 미충족 */
export type EvStatus = 'FULFILLED' | 'EXPLAINED' | 'OPEN';
/** 설명 완료 사유. 추정값(ESTIMATE)이면 reason 이 산출 방법 · 가정, estimateValue 가 값(Potential) */
export interface Explanation { kind: 'NOT_MATERIAL' | 'NOT_MEASURABLE' | 'ESTIMATE'; reason: string; plan: string | null; estimateValue?: string | null; method?: string | null; assumption?: string | null; updatedAt: string }
/**
 * 공시 근거항목 하나. 공시 항목(disclosureCode) 하나에 근거항목이 여러 개 붙는다.
 * state 는 근거 분류(근거를 어디서 얻는지, 대조표 값), fulfilled · status 는 실제로 채워졌는지.
 * rule: map(위치 분석) · diag(진단) · site(사업장 등록 값) · corp(기업 입력) · monitor(실행 프로젝트 · 모니터링)
 * inputType: 기업 입력 방식(text 글 · number 숫자 · file 근거 파일)
 */
export interface IndicatorRow {
  indicatorId: number; code: string; name: string; pillar: string | null; rule: string; state: EvState; hint: string; guide: string | null;
  evidence: Evidence[]; disclosureCode: string; disclosureName: string | null; disclosureNameOrig: string | null; leapStage: string | null;
  inputType: string | null; supplyChannel: string | null; mvpScope: string | null;
  fulfilled: boolean; status: EvStatus; explanation: Explanation | null;
  /** 사업장별로 받는 기업 입력 근거항목(대조표 07 의 이름이나 요약에 '사업장별'). sites 에 사업장마다 상태 */
  siteScoped: boolean; sites: { siteId: number; siteName: string; fulfilled: boolean; status: EvStatus; explanation: Explanation | null }[];
}
/** 숫자 입력으로 받는 글자(서버 EvidenceStatus.isNumber 와 같은 규칙): 숫자 뒤에 단위를 붙이거나 띄어 쓸 수 있다 */
export const isNumberInput = (v: string) => /^[-+]?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?\s*([^\d\s.,].*)?$/.test(v.trim());
/** 대응률 = 충족 ÷ 전체 근거항목. counts 는 근거 분류별 근거항목 수, explained 는 설명 완료 수(대응률에 넣지 않음) */
export interface Coverage { framework: string; name?: string; total: number; counts: Record<EvState, number>; pct: number; fulfilled: number; explained: number }
/** LEAP 표: 'TNFD 권고안 기준 요약'. 값은 위치 · 면적처럼 확인되는 것만 */
export interface Leap { basis: string; stages: { code: 'L' | 'E' | 'A' | 'P'; name: string; disclosures: string[]; total: number; fulfilled: number; value: string | null }[] }
export interface ReportScope { type: 'ORGANIZATION' | 'SITE'; siteId?: number; siteName?: string; siteCount: number; currentAssessment?: boolean }
export interface ReportSummary extends Coverage { version: string; indicators: IndicatorRow[]; leap: Leap; formula: string; scope: ReportScope }
export interface ExportRow { id: number; framework: string; format: string; status: string; message: string | null; createdAt: string; scopeType: ReportScope['type'] | null; scopeSiteName: string | null }

// ── 컨설턴트: 고객 프로젝트 · 종 관측 기록 ─────────────────────────
export interface Customer { id: number; name: string }
export interface InquiryRow {
  id: number; ticketNo: string; orgName: string; siteName: string | null; type: string; activityGroup: string | null;
  contactName: string | null; email: string | null; wishPeriod: string | null; message: string | null; status: string; createdAt: string;
}
export interface Project {
  id: number; orgId: number; orgName: string; regionCode: string; regionName: string; startMonth: string;
  lastRecordMonth: string | null; records: number;
}
export interface ObservationRow { uploadNo: number; rowNo: number; speciesName: string; grade: string | null; observedOn: string; lat: number | null; lng: number | null; matched: boolean }
export interface ObservationPoints { withCoordinates: number; limit: number; points: { lat: number; lng: number; speciesName: string; grade: string | null; observedOn: string }[] }
export interface ProjectDetail { project: Project; records: number; withCoordinates: number; graded: number; recent: ObservationRow[] }
export interface ObservationUpload {
  saved: boolean; uploadNo: number; rows: number; withCoordinates: number; withoutCoordinates: number; graded: number; unmatched: number;
  errors: { row: number; reason: string }[]; errorCount: number;
}
