// AI 문서 분석(사업장 문서에서 공시 근거 후보 찾기) 화면 공통: 응답 모양 · 부르기 · 쉬운 말 · 초안 만들기.
// 후보는 확인 전 제안이다. 사람이 저장·승인한 뒤에도 근거의 신뢰도는 별도로 관리한다.
// 원문 · 측정값은 화면 상태에만 두고 주소 · 브라우저 저장소에 남기지 않는다.

import { api } from './api';

export type RunStatus = 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'NO_EVIDENCE' | 'PARTIAL' | 'FAILED' | 'INVALID_FILE';
export type CheckState = 'TEXT_MATCHED' | 'IMAGE_ONLY' | 'OCR_MATCHED' | 'OCR_NUMBERS' | 'OCR_MISMATCH' | 'OCR_FAILED';
export type StatementKind = 'DOCUMENTED' | 'NEGATIVE' | 'PLANNED' | 'NOT_MEASURED' | 'UNCLEAR';
export type MeasureKind = 'ACTUAL' | 'BASELINE' | 'TARGET' | 'PLANNED' | 'NOT_MEASURED' | 'UNKNOWN';
export type Box = [number, number, number, number];
export interface ImageBlock { text: string; region: Box; confidence: number | null }

export interface Brief {
  id: number; materialId: number; fileId: number; siteId: number; siteName: string; fileName: string; framework: string; status: RunStatus;
  phase: 'INSPECT' | 'AI' | 'DONE'; pageCount: number | null; pagesScan: number | null; pagesDone: number; pagesFailed: number;
  candidates: number; needCheck: number; imageOnly: number; ocrPending: number; createdAt: string; startedAt: string | null;
  finishedAt: string | null; seen: boolean; errorCode: string | null;
  /** 화면에 보일 문서 이름(일반 문서 제목, 없으면 파일 이름) */
  title: string;
}
export interface PageView { page: number; kind: 'TEXT' | 'SCAN'; ai: 'WAIT' | 'DONE' | 'FAILED'; ocr: 'NONE' | 'QUEUED' | 'DONE' | 'FAILED'; errorCode: string | null }
export interface UnitView { seq: number; firstPage: number; lastPage: number; status: string; errorCode: string | null; attempts: number; ms: number | null; finishedAt: string | null }
export interface Measurement { sourceQuote: string; metric: string; value: string | null; unit: string | null; period: string | null; scope: string | null; kind: MeasureKind; aggregation: string | null }
export interface RangeView { metric: string; lowerBound: string | number; upperBound: string | number; unit: string; period: string | null; page: number; region: Box | null; status: 'OCR_MATCHED' | 'REVIEW_REQUIRED' }
export interface CandidateView {
  ordinal: number; indicatorId: number; page: number; quote: string; reason: string | null; valueText: string | null;
  statementKind: StatementKind; period: string | null; scope: string | null; measurements: Measurement[]; ranges: RangeView[];
  source: 'TEXT' | 'IMAGE'; checkState: CheckState; regions: Box[]; ocrReading: string | null; reviewNotes: string[]; dismissed: boolean; approvedAt?: string | null;
}
export interface IndicatorDef {
  id: number; framework: string; code: string; name: string; requirements: string; disclosure: string | null; inputType: string | null; siteScoped: boolean;
  /** 사후환경영향조사 분석에서 이 항목에는 근거로 저장할 수 없는 이유(기업 공통 · 배출량). 서버 저장 규칙과 같다 */
  saveBlocked?: string;
}
export interface Detail {
  brief: Brief; indicators: IndicatorDef[]; pages: PageView[]; units: UnitView[]; candidates: CandidateView[];
  usage: { calls: number; inputTokens: number; outputTokens: number }; attempts: number; analyzerVersion: string; imageBlocks?: ImageBlock[] | null;
}
export interface DocSource { materialId: number; siteId: number; siteName: string; kind: 'DOCUMENT' | 'POST_EIA'; reportYear: number | null; fileId: number; fileName: string; sizeBytes: number; createdAt: string; lastAnalysisId: number | null; lastStatus: RunStatus | null; title: string; mime?: string }
export interface PagesInfo { pageCount: number; textPages: number; scanPages: number; errorCode: string | null }

export const docai = {
  sources: (siteId?: number | null, includeImages = false) => {
    const params = new URLSearchParams();
    if (siteId) params.set('siteId', String(siteId));
    if (includeImages) params.set('includeImages', 'true');
    return api.get<DocSource[]>(`/doc-sources${params.size ? `?${params}` : ''}`);
  },
  // 파일이 여러 개인 자료(사후조사 여러 권)는 고른 파일 번호를 함께 보낸다(빠지면 서버가 첫 파일을 고른다)
  pagesInfo: (materialId: number, fileId?: number) => api.get<PagesInfo>(`/materials/${materialId}/pages-info${fileId ? `?fileId=${fileId}` : ''}`),
  request: (materialId: number, framework: string | null, indicatorIds?: number[], fileId?: number, client = api) =>
    client.post<Detail>(`/materials/${materialId}/analyses`, { framework, indicatorIds: indicatorIds ?? null, fileId: fileId ?? null }),
  detail: (id: number) => api.get<Detail>(`/analyses/${id}`),
  active: () => api.get<Brief[]>('/analyses/active'),
  retry: (id: number, client = api) => client.post<Detail>(`/analyses/${id}/retry`),
  seen: (id: number) => api.post(`/analyses/${id}/seen`),
  clearNotifications: () => api.post<{ cleared: number }>('/analyses/notifications/clear'),
  dismiss: (id: number, ordinal: number, on: boolean) => api.post(`/analyses/${id}/candidates/${ordinal}/${on ? 'dismiss' : 'restore'}`),
  pageUrl: (id: number, page: number) => `/api/v1/renewal/analyses/${id}/pages/${page}`,
};

export const isOcrImage = (mime?: string) => mime === 'image/jpeg' || mime === 'image/png';

export const working = (s: RunStatus) => s === 'QUEUED' || s === 'RUNNING';

/** 서버 시각("2026-11-09 17:20:01.12+09")을 밀리초로. 읽지 못하면 NaN */
export const parseTs = (s: string | null | undefined) =>
  s ? Date.parse(s.replace(' ', 'T').replace(/(\.\d{3})\d+/, '$1').replace(/([+-]\d{2})$/, '$1:00')) : NaN;

/** PDF 줄바꿈을 이어 붙인 보여 주기용 글(저장된 인용 원문은 그대로 둔다) */
export const oneLine = (s: string) => s.replace(/\s+/g, ' ').trim();

/** 후보 목록 이름. 표 원문은 첫머리가 기간 줄처럼 서로 같을 때가 많아(사후조사) 구별되는 말을 앞에 둔다:
 *  ▣ 소제목 · 측정 항목 이름(셋까지) · 공사시/운영시 단계. 아무것도 없으면 글머리 기호를 뺀 원문 첫머리 */
export function candidateLabel(c: Pick<CandidateView, 'quote' | 'measurements'>): string {
  const flat = oneLine(c.quote);
  const head = /▣\s*([^○●□■▣◦]+?)(?=\s*[○●□■▣◦]|$)/.exec(flat)?.[1]?.replace(/[\s\-–]+$/, '').trim();
  const metrics = [...new Set(c.measurements.map(m => m.metric.trim()).filter(Boolean))];
  const m = metrics.length ? metrics.slice(0, 3).join(' · ') + (metrics.length > 3 ? ` 외 ${metrics.length - 3}` : '') : '';
  const stage = /(공사시|운영시)\s*\d\s*단계/.exec(flat)?.[0]?.replace(/\s+/g, ' ');
  // 소제목 · 측정 항목 없이 단계만 있으면 마지막 글머리 내용(대개 실제 결과 문장)을 덧붙인다
  const last = !head && !m ? flat.split(/[○●□■▣◦]/).map(x => x.trim()).filter(Boolean).pop() : undefined;
  const parts = [head, m, stage, last && last !== stage ? last : undefined].filter(Boolean);
  return parts.length ? parts.join(' · ') : flat.replace(/^[\s○●□■▣◦·\-–]+/, '');
}

/** 내 공시 기준 중 먼저 볼 것(TNFD 가 있으면 TNFD) */
export const leadFramework = (mine: string[] | undefined) => (mine?.includes('TNFD') ? 'TNFD' : mine?.[0] ?? 'TNFD');

/** 실행 상태를 사용자 말로(후보 없음과 실패, 일부와 전체를 섞지 않는다) */
export const STATUS_TEXT: Record<RunStatus, string> = {
  QUEUED: '분석 차례를 기다리는 중', RUNNING: '분석 중', SUCCEEDED: '분석이 끝났어요', NO_EVIDENCE: '끝났지만 이 문서에서 근거를 찾지 못했어요',
  PARTIAL: '끝났지만 일부 쪽을 읽지 못했어요', FAILED: '분석하지 못했어요', INVALID_FILE: '이 파일은 분석할 수 없어요',
};

export const IMAGE_STATUS_TEXT: Record<RunStatus, string> = {
  QUEUED: '글자 읽기 대기 중', RUNNING: '이미지의 글자를 읽는 중', SUCCEEDED: '글자 읽기 완료',
  NO_EVIDENCE: '읽을 수 있는 글자가 없어요', FAILED: '이미지의 글자를 읽지 못했어요',
  INVALID_FILE: '이 이미지를 읽을 수 없어요', PARTIAL: STATUS_TEXT.PARTIAL,
};

/** 서버 오류 코드 → 다음에 할 일 위주의 안내 */
export function errorText(code: string | null | undefined): string {
  switch (code) {
    case 'UNAPPLIED_REDACTION': return '가림 처리가 적용되지 않은 부분이 있어요. PDF 편집기에서 가림을 적용한 뒤 다시 올려 주세요.';
    case 'ENCRYPTED_PDF': return '암호가 걸린 PDF 예요. 암호를 푼 파일을 올려 주세요.';
    case 'DOCUMENT_LIMIT': return '문서가 분석 한도(500MB · 500쪽)를 넘어요. 필요한 쪽만 나눈 파일을 올려 주세요.';
    case 'IMAGE_LIMIT': return '이미지는 30MiB · 2,500만 픽셀까지 읽을 수 있어요.';
    case 'INVALID_IMAGE': return '이미지가 손상됐거나 파일 형식이 달라요. 원본을 확인해 주세요.';
    case 'OCR_BUSY': return '글자 인식 작업자가 다른 파일을 읽는 중이에요. 다시 시도해 주세요.';
    case 'OCR_UNAVAILABLE': case 'OCR_LEASE_EXPIRED': return '글자 인식 작업자와 연결하지 못했어요. 다시 시도해 주세요.';
    case 'OCR_FAILED': return '원본의 글자를 읽지 못했어요. 파일을 확인한 뒤 다시 시도해 주세요.';
    case 'SOURCE_CHANGED': return '분석한 뒤 원본 파일이 바뀌었어요. 다시 분석해 주세요.';
    case 'DOCUMENT_ACCESS_REVOKED': return '문서 공유 또는 프로젝트 담당이 변경되어 분석을 멈췄어요.';
    case 'INVALID_PDF': case 'EMPTY_FILE': case 'UNSUPPORTED_FILE': return '파일을 읽을 수 없어요. 올바른 PDF 인지 확인해 주세요.';
    case 'ANALYZER_NOT_CONFIGURED': case 'UPSTREAM_REJECTED': return 'AI 분석 연결이 준비되지 않았어요. 관리자에게 알려 주세요.';
    case 'ANALYSIS_TIMEOUT': case 'ANALYZER_UNAVAILABLE': case 'UPSTREAM_BUSY': return 'AI 응답이 늦거나 끊겼어요. 그 쪽만 다시 분석할 수 있어요.';
    case 'UNIT_FAILED': return '일부 쪽을 읽지 못했어요. 그 쪽만 다시 분석할 수 있어요.';
    default: return code ? '분석 중 문제가 생겼어요. 다시 시도해 주세요.' : '';
  }
}

export const KIND_TEXT: Record<StatementKind, string> = {
  DOCUMENTED: '원문에 기록된 내용', PLANNED: '계획 · 목표', NEGATIVE: '하지 않았다는 서술', NOT_MEASURED: '측정하지 않았다는 서술', UNCLEAR: '성격이 불명확함',
};
export const MEASURE_TEXT: Record<MeasureKind, string> = {
  ACTUAL: '실측', BASELINE: '기준연도 값', TARGET: '목표값', PLANNED: '계획값', NOT_MEASURED: '미측정', UNKNOWN: '불명확',
};
export const CHECK_TEXT: Record<CheckState, string> = {
  TEXT_MATCHED: 'PDF 글자와 대조됨', OCR_MATCHED: '글자 인식과 대조됨', OCR_NUMBERS: '숫자는 글자 인식과 대조됨', IMAGE_ONLY: '원문 글자 대조 전',
  OCR_MISMATCH: 'AI 와 글자 인식이 다르게 읽음', OCR_FAILED: '글자 인식으로 대조하지 못함',
};

/** 남은 시간: 끝난 쪽이 쌓인 뒤 실제 처리 속도로만. 처음에는 보여 주지 않는다 */
export function etaText(b: Brief, now = Date.now()): string | null {
  if (!working(b.status) || !b.startedAt || !b.pageCount) return null;
  if (b.pagesDone < Math.min(6, b.pageCount)) return null;
  const start = parseTs(b.startedAt);
  if (Number.isNaN(start)) return null;
  const elapsed = (now - start) / 1000;
  const rest = (b.pageCount - b.pagesDone) * (elapsed / Math.max(1, b.pagesDone));
  if (rest < 60) return '1분 안쪽 남음';
  return `약 ${Math.round(rest / 60)}분 남음`;
}

/** 근거 입력 초안(팀 규칙: 숫자 항목은 측정값이 정확히 하나이고 보통 숫자일 때만, 범위 · 여러 값은 글로) */
export interface Draft { kind: 'text' | 'number'; text: string; number: string; unit: string; source: string; caution: string | null }
export function draftFor(c: CandidateView, def: IndicatorDef | undefined, fileName: string): Draft | null {
  if (!c.quote.trim()) return null;
  const flat = oneLine(c.quote);
  const source = `${fileName} ${c.page}쪽 원문: “${flat.length > 160 ? flat.slice(0, 160) + '…' : flat}”`;
  const cautions: string[] = [];
  if (c.statementKind !== 'DOCUMENTED') cautions.push(`원문 성격이 '${KIND_TEXT[c.statementKind]}'입니다. 실제 실적인지 확인하고 저장하세요.`);
  if (c.measurements.some(m => m.kind !== 'ACTUAL')) cautions.push('측정값에 실측이 아닌 값(기준 · 목표 · 계획)이 있습니다. 실측값인지 확인하세요.');
  if (c.checkState === 'IMAGE_ONLY' || c.checkState === 'OCR_MISMATCH' || c.checkState === 'OCR_FAILED') cautions.push('이미지에서 읽은 글자입니다. 원본과 맞는지 꼭 확인하세요.');
  if (c.checkState === 'OCR_NUMBERS') cautions.push('숫자는 글자 인식과 대조했지만 기호 · 단위 같은 글자 일부는 대조하지 못했습니다. 원문 쪽과 함께 확인하세요.');
  const caution = cautions.length ? cautions.join(' ') : null;
  if (def?.inputType === 'number') {
    const ms = c.measurements.filter(m => m.value != null);
    const plain = ms.length === 1 && /^-?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?$/.test((ms[0].value ?? '').trim());
    if (plain && c.ranges.length === 0) return { kind: 'number', text: '', number: ms[0].value!.replace(/,/g, ''), unit: ms[0].unit ?? '', source, caution };
    return { kind: 'text', text: '', number: '', unit: '', source, caution: (caution ? caution + ' ' : '') + '값이 하나로 정해지지 않아 숫자 칸은 직접 입력해 주세요.' };
  }
  return { kind: 'text', text: flat.slice(0, 4000), number: '', unit: '', source, caution };
}

/** 그 실행에서 사람이 볼 후보만(뺀 후보 제외) 항목별로 묶는다. 분석 당시 항목 순서, 항목 안에서는 쪽 순서 */
export function byIndicator(d: Detail) {
  const live = d.candidates.filter(c => !c.dismissed);
  return d.indicators.map(def => ({ def, items: live.filter(c => c.indicatorId === def.id).sort((a, b) => a.page - b.page || a.ordinal - b.ordinal) }));
}
