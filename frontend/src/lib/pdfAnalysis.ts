// PDF 근거 후보 분석(#158) 화면의 판단 규칙. 화면 컴포넌트와 테스트가 같이 쓴다.
// 서버 판정(상태 · 검증 · 권한)을 화면이 고치지 않는다. 여기서는 보여 줄 말과 "보내도 되는지"만 정한다.
// 측정값은 원문 문자열 그대로 다룬다(Number 변환 · 반올림 · 중간값을 만들지 않는다).

import {
  ApiError,
  PDF_ANALYSIS_LIMITS,
  type PdfAnalysis,
  type PdfAnalysisStatus,
  type PdfCandidate,
  type PdfEvidenceType,
  type PdfMeasurement,
  type PdfMeasurementKind,
  type PdfRangeStatus,
  type PdfStatementKind,
  type PdfUnitStatus,
  type PdfVisualRange,
  type ReportItem,
  type Role,
} from './api';

export type Tone = 'done' | 'warn' | 'bad' | 'muted' | 'busy';

/** 실행 상태 8가지. 후보 없음과 실패, 일부 처리와 전체 성공을 다른 말로 보인다 */
export const ANALYSIS_STATUS: Record<PdfAnalysisStatus, { label: string; desc: string; tone: Tone }> = {
  PROCESSING: { label: '분석 중', desc: '이 실행을 서버가 처리하고 있습니다. 화면을 닫아도 서버 분석은 취소되지 않습니다.', tone: 'busy' },
  SUCCEEDED: { label: '분석 완료', desc: '모든 처리 단위를 마쳤고 근거 후보가 있습니다.', tone: 'done' },
  PARTIAL: { label: '일부만 처리됨', desc: '일부 처리 단위가 실패했습니다. 남은 후보는 볼 수 있고, 실패한 단위만 다시 분석할 수 있습니다.', tone: 'warn' },
  NO_EVIDENCE: { label: '후보 없음', desc: '분석은 끝났지만 고른 지표와 관련된 근거 후보를 찾지 못했습니다. 실패가 아닙니다.', tone: 'muted' },
  NO_TEXT: { label: '읽을 내용 없음', desc: '분석할 텍스트나 페이지 이미지가 없습니다.', tone: 'bad' },
  UNSUPPORTED: { label: '지원하지 않는 형식', desc: 'PDF 파일만 분석할 수 있습니다.', tone: 'bad' },
  INVALID_FILE: { label: '파일 오류', desc: '손상 · 잠김 · 가림 처리 · 문서 한도 등 파일 전체 문제로 분석하지 못했습니다.', tone: 'bad' },
  FAILED: { label: '분석 실패', desc: '완료한 후보나 처리 단위 없이 분석에 실패했습니다. 다시 분석할 수 있습니다.', tone: 'bad' },
};

export const UNIT_STATUS: Record<PdfUnitStatus, { label: string; tone: Tone }> = {
  SUCCEEDED: { label: '완료', tone: 'done' },
  NO_EVIDENCE: { label: '후보 없음', tone: 'muted' },
  FAILED: { label: '실패', tone: 'bad' },
};

export const STATEMENT_KIND: Record<PdfStatementKind, string> = {
  DOCUMENTED: '문서에 기록됨',
  NEGATIVE: '부정 서술(하지 않음 · 없음)',
  PLANNED: '계획(아직 실행 전)',
  NOT_MEASURED: '측정하지 않음',
  UNCLEAR: '불명확',
};

export const MEASUREMENT_KIND: Record<PdfMeasurementKind, string> = {
  ACTUAL: '실측',
  BASELINE: '기준값',
  TARGET: '목표값',
  PLANNED: '계획값',
  NOT_MEASURED: '미측정',
  UNKNOWN: '알 수 없음',
};

export const EVIDENCE_TYPE: Record<PdfEvidenceType, string> = {
  TEXT: '본문 텍스트',
  OCR: 'OCR 판독',
  IMAGE: '이미지 관찰(미검증)',
  MIXED: '본문 + 이미지',
};

export const RANGE_STATUS: Record<PdfRangeStatus, string> = {
  OCR_MATCHED: 'OCR 위치 대조됨',
  REVIEW_REQUIRED: '검토 필요(등록 불가)',
};

/** 모든 후보는 서버 예측이다. 사람이 확인하기 전에는 확정 · 검증으로 쓰지 않는다 */
export const PREDICTED_NOTE = 'AI 분석 후보입니다. 원문을 확인하기 전에는 확정된 근거가 아닙니다.';

/** 끝나서 다시 확인할 필요가 없는 상태 */
export function isSettled(status: PdfAnalysisStatus): boolean {
  return status !== 'PROCESSING';
}

/** retry=true 로 실패 · 미처리 단위를 다시 실행할 수 있는 상태(서버 계약: PARTIAL · FAILED) */
export function canRetry(status: PdfAnalysisStatus): boolean {
  return status === 'PARTIAL' || status === 'FAILED';
}

/** 범위 신규 등록을 시도할 수 있는 실행 상태. 나머지 조건은 서버가 다시 검사한다 */
export function canRegisterIn(status: PdfAnalysisStatus): boolean {
  return status === 'SUCCEEDED' || status === 'PARTIAL';
}

/** 순서와 상관없이 같은 지표 묶음인지 */
export function sameIndicatorSet(a: readonly number[], b: readonly number[]): boolean {
  if (a.length !== b.length) return false;
  const set = new Set(a);
  return set.size === a.length && b.every(id => set.has(id));
}

/** 이력(최신순)에서 같은 지표 묶음의 가장 최근 실행. 응답이 끊겼을 때 이것으로 복구한다 */
export function findRun(history: readonly PdfAnalysis[], indicatorIds: readonly number[]): PdfAnalysis | null {
  return history.find(run => sameIndicatorSet(run.indicators.map(d => d.id), indicatorIds)) ?? null;
}

/** 고른 지표 묶음이 요청 가능한지. 괜찮으면 null */
export function indicatorSelectionProblem(ids: readonly number[]): string | null {
  if (ids.length === 0) return '분석할 지표를 하나 이상 골라 주세요.';
  if (ids.length > PDF_ANALYSIS_LIMITS.maxIndicators) return `지표는 한 번에 ${PDF_ANALYSIS_LIMITS.maxIndicators}개까지 고를 수 있습니다.`;
  if (new Set(ids).size !== ids.length) return '같은 지표를 두 번 고를 수 없습니다.';
  return null;
}

/** PDF 파일 이름인지(분석 진입 버튼을 보일지). 최종 판정은 서버(UNSUPPORTED)가 한다 */
export function isPdfName(name: string | null | undefined): boolean {
  return !!name && name.toLowerCase().endsWith('.pdf');
}

/** 측정값 한 줄. 원문 문자열을 그대로 쓰고 null 은 '값 없음' 으로, "0" 은 0 으로 둔다 */
export function measurementValue(m: Pick<PdfMeasurement, 'value' | 'unit'>): string {
  if (m.value == null || m.value === '') return '값 없음';
  return m.unit ? `${m.value} ${m.unit}` : m.value;
}

/** 범위 끝값. 서버 숫자를 그대로 문자열로 쓴다(반올림 · 고정 소수점 변환을 하지 않는다) */
export function boundText(v: number | string | null): string {
  return v == null || v === '' ? '?' : String(v);
}

export function rangeText(r: Pick<PdfVisualRange, 'lowerBound' | 'upperBound' | 'unit'>): string {
  return `${boundText(r.lowerBound)} ~ ${boundText(r.upperBound)}${r.unit ? ` ${r.unit}` : ''}`;
}

/** 범위 등록에서 고를 수 있는 범위 순번(OCR 로 위치를 대조한 것만) */
export function selectableRanges(c: Pick<PdfCandidate, 'visualRanges'>): number[] {
  return c.visualRanges.flatMap((r, i) => (r.status === 'OCR_MATCHED' ? [i] : []));
}

/** 범위 선택이 보낼 수 있는지. 괜찮으면 null */
export function rangeSelectionProblem(c: Pick<PdfCandidate, 'visualRanges'>, picked: readonly number[]): string | null {
  if (picked.length === 0) return '등록할 범위를 하나 이상 골라 주세요.';
  if (picked.length > PDF_ANALYSIS_LIMITS.maxRangeOrdinals) return `범위는 한 번에 ${PDF_ANALYSIS_LIMITS.maxRangeOrdinals}개까지 등록할 수 있습니다.`;
  if (new Set(picked).size !== picked.length) return '같은 범위를 두 번 고를 수 없습니다.';
  const allowed = new Set(selectableRanges(c));
  if (picked.some(i => !allowed.has(i))) return 'OCR 위치가 대조된 범위만 등록할 수 있습니다.';
  return null;
}

/** 범위 등록 · 조회에 쓸 사업장. 사업장별 지표는 사업장이 꼭 있어야 하고, 아니면 보내지 않는다 */
export function rangeSite(siteScoped: boolean, siteId: number | null | undefined): { siteId: number | null } | { problem: string } {
  if (!siteScoped) return { siteId: null };
  return siteId != null ? { siteId } : { problem: '사업장별 지표입니다. 사업장을 고른 화면에서 등록해 주세요.' };
}

/** 역할별로 할 수 있는 일(서버 권한과 같게 보이기만 한다. 실제 판정은 서버) */
export function analysisPermissions(role: Role | undefined) {
  return {
    /** 분석 요청 · 열람: 파일을 볼 수 있는 사용자. 다른 기업 파일은 서버가 404 */
    analyze: role === 'CORP' || role === 'CONSULTANT' || role === 'ADMIN',
    /** 범위 검토 · 등록: 컨설턴트 · 관리자 */
    registerRange: role === 'CONSULTANT' || role === 'ADMIN',
    /** 수동 근거 저장으로 가져오기: 기업 담당자 · 관리자(컨설턴트는 저장 권한이 없다) */
    useForInput: role === 'CORP' || role === 'ADMIN',
  };
}

/** 근거 입력 폼에 가져올 초안. 사람이 확인하고 기존 저장 버튼으로만 저장한다 */
export type EvidenceDraft =
  | { kind: 'text'; text: string; source: string }
  | { kind: 'number'; number: string; unit: string; source: string };

const PLAIN_NUMBER = /^[-+]?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?$/;

/**
 * 후보를 근거 입력 초안으로. 이미지 관찰만 있는 후보는 원문 인용이 없어 쓰지 않는다(null).
 * 숫자 지표는 측정값이 정확히 하나이고 원문 값이 보통 숫자일 때만 숫자 칸을 채운다(범위 · 여러 값은 글로 보지 않는다 → null).
 */
export function evidenceDraft(c: PdfCandidate, inputType: string | null | undefined): EvidenceDraft | null {
  if (c.evidenceType === 'IMAGE' || !c.quote.trim()) return null;
  const source = `PDF ${c.page}쪽 원문: “${c.quote}”`;
  if (inputType === 'number') {
    if (c.measurements.length !== 1) return null;
    const m = c.measurements[0];
    const value = m.value?.trim() ?? '';
    if (!PLAIN_NUMBER.test(value)) return null;
    return { kind: 'number', number: value.replaceAll(',', ''), unit: m.unit?.trim() ?? '', source };
  }
  return { kind: 'text', text: (c.valueText?.trim() || c.quote).slice(0, 4000), source };
}

/** 이 후보를 근거 입력에 쓰면 주의할 의미(계획 · 미측정 · 목표값 등). 없으면 null */
export function draftCaution(c: PdfCandidate): string | null {
  const kinds = new Set(c.measurements.map(m => m.kind));
  if (c.statementKind !== 'DOCUMENTED') return `원문 성격: ${STATEMENT_KIND[c.statementKind]}. 실제 실적인지 확인해 주세요.`;
  const notActual = [...kinds].filter(k => k !== 'ACTUAL');
  if (notActual.length) return `측정값 성격: ${notActual.map(k => MEASUREMENT_KIND[k]).join(' · ')}. 실측값인지 확인해 주세요.`;
  return null;
}

/** 분석에서 고를 지표 하나 */
export interface AnalysisIndicator { id: number; code: string; name: string; siteScoped?: boolean }

/** 보고서 근거항목 중 기업이 입력하는 항목만 분석 대상 후보로(지도 · 자동 계산 항목은 뺀다) */
export function analysisChoices(items: readonly ReportItem[]): AnalysisIndicator[] {
  return items
    .filter(it => (it.rule != null ? it.rule === 'corp' : !['auto', 'map'].includes(it.inputType ?? '')))
    .map(it => ({ id: it.id, code: it.code, name: it.name, siteScoped: !!it.siteScoped }));
}

/** 고를 수 있는 지표 = 화면이 준 목록 + 이력에 있던 분석 당시 지표(관리자 화면처럼 목록이 없을 때 재분석용) */
export function mergeChoices(given: readonly AnalysisIndicator[], history: readonly PdfAnalysis[]): AnalysisIndicator[] {
  const seen = new Set(given.map(d => d.id));
  const extra: AnalysisIndicator[] = [];
  for (const run of history) for (const d of run.indicators) {
    if (seen.has(d.id)) continue;
    seen.add(d.id);
    extra.push({ id: d.id, code: d.code, name: d.name, siteScoped: d.siteScoped });
  }
  return [...given, ...extra];
}

/** 첨부 파일이 PDF 인 근거(사업장별 항목이면 그 사업장의 근거) */
export function pdfEvidenceOf(item: ReportItem, siteId?: number | null): { uploadId: number; fileName: string } | null {
  const ev = siteId != null ? item.sites?.find(s => s.siteId === siteId)?.evidence : item.evidence;
  return ev?.uploadId != null && isPdfName(ev.fileName) ? { uploadId: ev.uploadId, fileName: ev.fileName! } : null;
}

/** 지표별 · 쪽별로 묶은 후보 */
export function groupCandidates(a: Pick<PdfAnalysis, 'candidates' | 'indicators'>) {
  return a.indicators.map(def => {
    const own = a.candidates.filter(c => c.indicatorId === def.id);
    const pages = [...new Set(own.map(c => c.page))].sort((x, y) => x - y);
    return { def, pages: pages.map(page => ({ page, candidates: own.filter(c => c.page === page) })), count: own.length };
  });
}

/** 서버 오류를 사용자에게 보일 말로. 서버 코드별로 구분한다 */
export function analysisErrorMessage(err: unknown, action: 'analyze' | 'read' | 'page' | 'range' | 'rangeRead' = 'read'): string {
  if (!(err instanceof ApiError)) return '처리하지 못했습니다. 잠시 뒤에 다시 시도해 주세요.';
  switch (err.code) {
    case 'MATERIAL_ANALYSIS_NOT_ALLOWED': return '이 자료는 원본 열람용(IBAT · WWF BRF 등)이라 문서 분석을 요청할 수 없습니다.';
    case 'PDF_ANALYSIS_DEFINITION_CHANGED': return '분석한 뒤 지표 정의가 바뀌었습니다. 현재 정의로 다시 분석한 뒤 등록해 주세요.';
    case 'PDF_ANALYSIS_VERSION_CHANGED': return '분석기 버전이 바뀌었습니다. 현재 버전으로 다시 분석한 뒤 등록해 주세요.';
    case 'PDF_RANGE_ALREADY_REGISTERED': return '이 후보에는 이미 다른 범위가 등록되어 있습니다. 등록된 내용을 다시 불러옵니다.';
    case 'UPLOAD_PAGE_NOT_FOUND': return action === 'page' || action === 'range'
      ? '분석 당시 원본이 바뀌었거나 삭제되어 이 쪽을 확인할 수 없습니다. 이 결과로는 새 등록을 진행하지 않습니다.'
      : 'PDF 페이지를 찾을 수 없습니다.';
    case 'INDICATOR_NOT_FOUND': return '고른 지표 중 사용하지 않는 지표가 있습니다. 목록을 새로 고친 뒤 다시 골라 주세요.';
    case 'UPLOAD_NOT_FOUND': return '파일을 찾을 수 없거나 볼 권한이 없습니다.';
    case 'PDF_ANALYSIS_NOT_FOUND': return action === 'range'
      ? '이 실행으로는 지금 등록할 수 없습니다(다른 재분석이 먼저 시작됐을 수 있습니다). 결과를 다시 불러와 주세요.'
      : '분석 결과를 찾을 수 없거나 볼 권한이 없습니다.';
    case 'SITE_NOT_FOUND': return '사업장을 찾을 수 없거나 이 기업의 사업장이 아닙니다.';
  }
  if (err.status === 0) return action === 'analyze'
    ? '응답을 받지 못했습니다. 서버 분석은 계속될 수 있어 실행 이력을 다시 확인합니다.'
    : '서버에 연결하지 못했습니다. 잠시 뒤에 다시 시도해 주세요.';
  if (err.status === 403) return '이 작업을 할 권한이 없습니다.';
  if (err.status === 409) return '다른 변경과 겹쳤습니다. 다시 불러온 뒤 확인해 주세요.';
  return err.message;
}

/** 응답이 끊겼거나 게이트웨이 시간 초과처럼, 서버 분석이 계속됐을 수 있는 오류인지(이력으로 복구한다) */
export function mayStillRun(err: unknown): boolean {
  return err instanceof ApiError && (err.status === 0 || err.status === 502 || err.status === 503 || err.status === 504);
}

/** 범위 GET 의 404 는 '아직 등록 없음' */
export function isNotRegistered(err: unknown): boolean {
  return err instanceof ApiError && err.status === 404 && err.code === 'PDF_ANALYSIS_NOT_FOUND';
}

/**
 * 늦게 온 응답이 새 화면을 덮지 않게 하는 순번표. 파일 · 실행 · 사업장이 바뀌면 next() 로 새 순번을 받고,
 * 응답을 쓰기 전에 isCurrent(받은 순번) 를 확인한다.
 */
export function createGate() {
  let seq = 0;
  return {
    next: () => ++seq,
    isCurrent: (token: number) => token === seq,
  };
}

/** OCR 영역 [left,top,right,bottom](0~1) → CSS 위치(%). 잘못된 영역은 null */
export function regionStyle(region: readonly number[] | null | undefined) {
  if (!region || region.length !== 4) return null;
  const [l, t, r, b] = region;
  if (![l, t, r, b].every(v => Number.isFinite(v) && v >= 0 && v <= 1) || r <= l || b <= t) return null;
  return { left: `${l * 100}%`, top: `${t * 100}%`, width: `${(r - l) * 100}%`, height: `${(b - t) * 100}%` };
}
