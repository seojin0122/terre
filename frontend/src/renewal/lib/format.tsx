// 화면 표기 규칙: 숫자 옆 출처·신뢰도, 0과 "데이터 없음" 구분, Potential/Verified 구분, 확인 우선 그룹·수준 색

import type { Confidence, EvState, EvStatus } from './api';
import { infoHint, Term } from './term';

/** 진단 기준 반경(km). 반경을 설정값으로 바꾸기 전 진단은 5 km */
export const coreKm = (a: { summary: { coreRadiusM?: number } } | null | undefined) => +(((a?.summary.coreRadiusM ?? 5000) / 1000).toFixed(1));
export const km = (m: number | null | undefined) => (m == null ? '데이터 없음' : `${(m / 1000).toFixed(1)} km`);
/** 개수 + 단위. 값이 없으면 0 이 아니라 "데이터 없음" */
export const count = (v: number | null | undefined, unit: string) => (v == null ? '데이터 없음' : `${v.toLocaleString()}${unit}`);
export const ha = (m2: number) => (m2 >= 1e6 ? `${(m2 / 1e6).toFixed(2)} km²` : `${Math.round(m2 / 1e4).toLocaleString()} ha`);
/** 출처 이름에서 데이터 레이어 코드(예: "(LT_C_UM221)")는 빼고 보여 준다 */
export const sourceName = (s: string | null | undefined) => (s ?? '').replace(/\s*\(LT_[A-Z0-9_]+\)/g, '');
/** 대조표 종류 이름. 진단 근거에 "업종-압력 대조표 기본 v1" 처럼 함께 보여 준다 */
export const TABLE_NAME: Record<string, string> = { INDUSTRY_PRESSURE: '업종-압력 대조표', ISSUE_ACTIVITY: '이슈-활동 대조표', FRAMEWORK_INDICATOR: '공시 지표' };
export const tableLabels = (vs: { kind: string; label: string }[]) => vs.map(v => `${TABLE_NAME[v.kind] ?? v.kind} ${v.label}`).join(' · ');
export const gradeLabel = (g: string | null) => (g === 'I' ? 'Ⅰ급' : g === 'II' ? 'Ⅱ급' : '');
export const CONF: Record<Confidence, string> = { HIGH: '신뢰도 높음', MEDIUM: '신뢰도 보통', LOW: '신뢰도 낮음' };
/** 신뢰도 등급(대조표 01!B64): Potential = 업종 · 위치 기반 값 · 추정값 · 미검증 자기보고, Verified = 현장조사 · 공식 문서 · 제3자 검증 */
export const VERIF: Record<string, string> = { PREDICTED: 'Potential', VERIFIED: 'Verified' };
export const EV_NAME: Record<EvState, string> = { SECURED: '확보완료', OBTAINABLE: '확보가능', CORP_INPUT: '기업입력' };
export const EV_CSS: Record<EvState, string> = { SECURED: 'done', OBTAINABLE: 'can', CORP_INPUT: 'corp' };
/** 근거 분류가 뜻하는 것(근거를 어디서 얻나요) */
export const EV_SOURCE: Record<EvState, string> = { SECURED: 'Terre 데이터 · 분석', OBTAINABLE: '실행 프로젝트 · 모니터링', CORP_INPUT: '기업이 직접 입력' };
/** 근거항목 충족 여부 */
export const STATUS_NAME: Record<EvStatus, string> = { FULFILLED: '충족', EXPLAINED: '설명 완료', OPEN: '미충족' };
export const STATUS_CSS: Record<EvStatus, string> = { FULFILLED: 'ok', EXPLAINED: 'ex', OPEN: 'open' };
export const EXPLAIN_NAME: Record<string, string> = { NOT_MATERIAL: '해당 없음(중요하지 않음)', NOT_MEASURABLE: '측정 불가', ESTIMATE: '추정값(Potential)' };
export const ROLE_NAME: Record<string, string> = { CORP: '기업 담당자', CONSULTANT: '컨설턴트', ADMIN: '시스템 관리자' };
export const FW_SHORT: Record<string, string> = { TNFD: 'TNFD', GRI101: 'GRI 101', ESRS_E4: 'ESRS E4', CDSB: 'CDSB' };
export const fwShort = (code: string) => FW_SHORT[code] ?? code;
export const FW_ORDER = ['TNFD', 'GRI101', 'ESRS_E4', 'CDSB'];
export const byFw = (a: string, b: string) => (FW_ORDER.indexOf(a) + 99) % 99 - (FW_ORDER.indexOf(b) + 99) % 99;
export const stamp = (d = new Date()) => {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}.${p(d.getMonth() + 1)}.${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
};

/** 출처·신뢰도 작은 표시: 숫자마다 어디서 왔고 얼마나 믿을 만한지 함께 보여 준다 */
/** 고객 화면의 출처에서 대조표 개발 버전 표기(dev-v0.6 등)를 뺀다. 버전은 진단 결과에 저장되어 있다 */
export const withoutDevVersion = (s: string) => s.replace(/\s*·?\s*dev-v[\d.]+/g, '');

export function Src({ source: raw, confidence, verification }: { source?: string | null; confidence?: Confidence; verification?: string }) {
  if (!raw && !confidence) return null;
  const source = raw ? withoutDevVersion(raw) : raw;
  return (
    <span className="src">
      {verification && <em className={verification === 'VERIFIED' ? 'v' : 'p'} {...infoHint(verification === 'VERIFIED' ? '현장조사 · 공식 문서 · 제3자 검증으로 확인된 값입니다.' : '업종 · 위치 기반 값, 추정값, 미검증 자기보고입니다.', VERIF[verification] ?? verification)}>{VERIF[verification] ?? verification}</em>}
      {confidence && <em className={`c-${confidence.toLowerCase()}`}>{CONF[confidence]}</em>}
      {source && <span className="s">{source}</span>}
    </span>
  );
}

export function Gauge({ pct, w = 116 }: { pct: number; w?: number }) {
  const L = Math.PI * 46, d = (L * pct) / 100;
  return (
    <svg width={w} height={Math.round((w * 72) / 116)} viewBox="0 0 116 72" aria-label={`${pct}%`}>
      <path d="M12 62a46 46 0 0 1 92 0" fill="none" stroke="#e8ecf2" strokeWidth="13" strokeLinecap="round" />
      <path d="M12 62a46 46 0 0 1 92 0" fill="none" stroke="#1a73e8" strokeWidth="13" strokeLinecap="round" strokeDasharray={`${d.toFixed(1)} ${L.toFixed(1)}`} />
      <text x="58" y="61" textAnchor="middle" fontSize="19" fontWeight="800" fill="#1a73e8" fontFamily="Pretendard,Noto Sans KR,sans-serif">{pct}%</text>
    </svg>
  );
}

export const LockIcon = () => (
  <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true"><rect x="2" y="5.2" width="8" height="5.8" rx="1.4" fill="currentColor" /><path d="M3.8 5.2V3.9a2.2 2.2 0 0 1 4.4 0v1.3" fill="none" stroke="currentColor" strokeWidth="1.3" /></svg>
);
export const DownloadIcon = () => (
  <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true"><path d="M8 2v8M4.5 7L8 10.5 11.5 7M2.5 13.5h11" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" /></svg>
);
export const Logo = ({ size = 26, inverse = false }: { size?: number; inverse?: boolean }) => (
  <svg width={size} height={size} viewBox="0 0 26 26" aria-hidden="true">
    <circle cx="13" cy="13" r="13" fill={inverse ? '#fff' : '#1f2329'} />
    <ellipse cx="13" cy="13" rx="5" ry="8.5" fill="none" stroke={inverse ? '#1f2329' : '#fff'} strokeWidth="1.6" />
    <path d="M4.5 13h17M6 8.5h14M6 17.5h14" stroke={inverse ? '#1f2329' : '#fff'} strokeWidth="1.6" fill="none" />
  </svg>
);

// ── 확인 우선 그룹 · 압력 수준 · 위치 민감도 ─────────────────────────
// 색은 한 벌만 쓴다: 높음은 붉은 주황 → 보통은 호박색 → 낮음은 초록. 연관 없음은 흐린 회색, 데이터 없음은 점선 테두리.
// 데이터 없음 · 연관 없음은 낮음이나 0 으로 바꾸지 않고 따로 보여 준다. 서로 다른 압력·이슈에 순위 숫자를 붙이지 않는다.

/** 확인 우선 그룹 이름. 해당 없음(NOT_RELEVANT)은 화면에 보이지 않는다 */
export const GROUP_NAME: Record<string, string> = { FIRST: '우선 확인', CHECK: '확인', REFERENCE: '참고', INCALCULABLE: '산정 불가', NOT_RELEVANT: '해당 없음' };
/** 화면에 보여 주는 그룹(차례대로) */
export const SHOWN_GROUPS = ['FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE'] as const;
export const LOC_NAME: Record<string, string> = { HIGH: '높음', MID: '보통', LOW: '낮음', ND: '데이터 없음' };
export const LOC_SCORE: Record<string, number> = { HIGH: 3, MID: 2, LOW: 1, ND: 0 };
export const PLV_NAME: Record<string, string> = { VH: '매우 높음', H: '높음', M: '보통', L: '낮음', VL: '매우 낮음', NA: '연관 없음', ND: '데이터 없음' };

/** 색 톤(CSS 클래스 .lvb.vh · .hi · .mid · .lo · .vl · .na · .nd · .none) */
const PLV_TONE: Record<string, string> = { VH: 'vh', H: 'hi', M: 'mid', L: 'lo', VL: 'vl', NA: 'na', ND: 'nd' };
const LOC_TONE: Record<string, string> = { HIGH: 'hi', MID: 'mid', LOW: 'lo', ND: 'nd' };
const GROUP_TONE: Record<string, string> = { FIRST: 'hi', CHECK: 'mid', REFERENCE: 'lo', INCALCULABLE: 'nd', NOT_RELEVANT: 'na' };

/** 지도 점·SVG 처럼 CSS 변수를 못 읽는 곳에 쓰는 같은 색(base.css 토큰과 같은 값) */
export const GROUP_COLOR: Record<string, string> = { FIRST: '#d93025', CHECK: '#f29900', REFERENCE: '#6b7684', old: '#7f8894', none: '#aeb6c2' };
export const EV_COLOR = { SECURED: '#1a73e8', OBTAINABLE: '#7fb0f2', CORP_INPUT: '#aeb6c2', FULFILLED: '#1a73e8', EXPLAINED: '#a9c9f5', OPEN: '#d3d9e2' };

/**
 * 사업장 하나의 표시 톤: 우선 확인 이슈가 있으면 FIRST, 확인만 있으면 CHECK, 나머지는 REFERENCE.
 * 진단 전이면 none, 예전 기준으로만 진단했으면 old(다시 진단 필요).
 */
export type SiteTone = 'FIRST' | 'CHECK' | 'REFERENCE' | 'old' | 'none';
export function siteTone(s: { priorityFirst: number | null; priorityCheck: number | null; lastAssessedAt: string | null }): SiteTone {
  if (s.priorityFirst == null) return s.lastAssessedAt ? 'old' : 'none';
  if (s.priorityFirst > 0) return 'FIRST';
  if ((s.priorityCheck ?? 0) > 0) return 'CHECK';
  return 'REFERENCE';
}
export const TONE_NAME: Record<SiteTone, string> = { FIRST: '우선 확인 있음', CHECK: '확인 있음', REFERENCE: '참고만', old: '다시 진단 필요', none: '진단 전' };

/** 압력 수준 칩. label 은 서버가 준 이름(없으면 기본 이름) */
export function PLevel({ code, label }: { code: string | null | undefined; label?: string | null }) {
  if (!code) return <span className="lvb nd">데이터 없음</span>;
  return <span className={`lvb ${PLV_TONE[code] ?? 'na'}`}>{label ?? PLV_NAME[code] ?? code}</span>;
}

/** 위치 민감도 배지. full 이면 "위치 민감도 높음" 처럼 앞말을 붙인다 */
export function LocBadge({ level, full = false }: { level: string | null | undefined; full?: boolean }) {
  if (!level) return <span className="lvb none">진단 전</span>;
  return <span className={`lvb ${LOC_TONE[level] ?? 'nd'}`}>{full ? '위치 민감도 ' : ''}{LOC_NAME[level] ?? level}</span>;
}

/** 확인 우선 그룹 배지. 잠긴 이슈도 그룹은 보여 준다 */
export function GroupBadge({ g, locked = false }: { g: string | null | undefined; locked?: boolean }) {
  if (!g) return <span className="lvb none">예전 기준</span>;
  return <span className={`lvb ${GROUP_TONE[g] ?? 'na'}`}>{locked && <LockIcon />}{GROUP_NAME[g] ?? g}</span>;
}

/** 그룹별 이슈 수: "우선 확인 2 · 확인 1 · 참고 3". 0 도 실제로 센 값이라 그대로 보여 준다 */
export function GroupCountsText({ first, check, reference }: { first: number | null; check: number | null; reference?: number | null }) {
  if (first == null) return <span className="muted">-</span>;
  return (
    <span className="gcounts">
      <span className="gc first"><i />우선 확인 <b className="num">{first}</b></span>
      <span className="gc check"><i />확인 <b className="num">{check ?? 0}</b></span>
      {reference != null && <span className="gc ref"><i />참고 <b className="num">{reference}</b></span>}
    </span>
  );
}

type SiteStatusInput = { locationLevel: string | null; priorityFirst: number | null; priorityCheck: number | null; lastAssessedAt: string | null };

/** 사업장 색(siteTone)이 뜻하는 말: 그룹별 이슈 수. 진단 전 · 예전 기준이면 그 안내 */
export function siteIssueText(s: SiteStatusInput) {
  const t = siteTone(s);
  if (t === 'none') return '진단 전';
  if (t === 'old') return '다시 진단 필요';
  return `우선 확인 ${s.priorityFirst}건 · 확인 ${s.priorityCheck ?? 0}건`;
}

/** 위치 민감도 한 마디. 색과 상관없는 정보라 따로 둔다. 진단 결과가 없으면 null */
export function siteLocText(s: SiteStatusInput) {
  const t = siteTone(s);
  if (t === 'none' || t === 'old') return null;
  return `위치 민감도 ${LOC_NAME[s.locationLevel ?? 'ND'] ?? '-'}`;
}

/** 사업장 상태 한 줄(지도 고르기 · 선택칸): 색의 뜻인 이슈 수를 앞에, 위치 민감도를 뒤에 */
export function siteStatusText(s: SiteStatusInput) {
  return [siteIssueText(s), siteLocText(s)].filter(Boolean).join(' · ');
}

export { Term };
