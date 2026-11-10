// 문서 근거 검토의 판단 규칙. AI 제안 · 원문 사실 · 사용자 승인을 섞지 않는다.

import type { AnalysisCandidate, AnalysisIndicator, AnalysisMeasurement, AnalysisStatus, AnalysisUnit, DocumentAnalysis, MeasurementKind, RangeStatus, StatementKind, UnitStatus } from './documentAnalysis';

export const STATUS_TEXT: Record<AnalysisStatus, string> = {
  PROCESSING: '분석 중', SUCCEEDED: '분석 완료', PARTIAL: '일부 완료', NO_EVIDENCE: '찾은 후보 없음',
  NO_TEXT: '읽을 수 있는 내용 없음', UNSUPPORTED: 'PDF가 아닌 파일', INVALID_FILE: '파일을 읽지 못함', FAILED: '분석 실패',
};
export const UNIT_TEXT: Record<UnitStatus, string> = { SUCCEEDED: '완료', NO_EVIDENCE: '후보 없음', FAILED: '실패' };

export const STATEMENT_TEXT: Record<StatementKind, string> = {
  DOCUMENTED: '문서에 기록된 사실', NEGATIVE: '하지 않았다는 서술', PLANNED: '계획', NOT_MEASURED: '측정하지 않음', UNCLEAR: '성격 불명확',
};
export const MEASUREMENT_TEXT: Record<MeasurementKind, string> = {
  ACTUAL: '실적', BASELINE: '기준값', TARGET: '목표값', PLANNED: '계획값', NOT_MEASURED: '미측정', UNKNOWN: '구분 불명확',
};
export const RANGE_TEXT: Record<RangeStatus, string> = { OCR_MATCHED: 'OCR 대조됨', REVIEW_REQUIRED: '확인 필요' };

/** 고정 오류 코드를 사람이 읽는 말로. 모르는 코드는 숨기지 않고 그대로 보인다 */
const ERROR_TEXT: Record<string, string> = {
  ANALYZER_NOT_CONFIGURED: '분석 모델이 설정되지 않았습니다. 운영 설정이 필요합니다.',
  ANALYZER_UNAVAILABLE: '분석 모델에 연결하지 못했습니다.',
  UPSTREAM_REJECTED: '분석 모델이 요청을 거절했습니다.',
  ANALYSIS_TIMEOUT: '시간 안에 처리하지 못했습니다.',
  INVALID_ANALYZER_OUTPUT: '분석 결과의 형식이 맞지 않습니다.',
  UNGROUNDED_CANDIDATE: '원문에서 확인되지 않아 뺀 후보가 있습니다.',
  UNGROUNDED_MEASUREMENT: '원문에서 확인되지 않아 뺀 수치가 있습니다.',
  UNGROUNDED_VISUAL: '원문에서 확인되지 않아 뺀 이미지 관찰이 있습니다.',
  INDICATOR_QUANTITY_MISMATCH: '지표가 요구하는 수량과 맞지 않아 뺀 후보가 있습니다.',
  OCR_BUSY: '문자 인식 서버가 사용 중입니다.',
  OCR_UNAVAILABLE: '문자 인식 서버를 사용할 수 없습니다.',
  OCR_FAILED: '문자 인식에 실패했습니다.',
  UNAPPLIED_REDACTION: '적용되지 않은 가림 주석이 있어 분석을 중단했습니다.',
  CANDIDATE_LIMIT: '후보 수 한도를 넘었습니다. 항목을 나눠 다시 분석하세요.',
  RESPONSE_LIMIT: '응답 크기 한도를 넘었습니다. 항목을 나눠 다시 분석하세요.',
  NO_EVIDENCE: '관련 내용을 찾지 못했습니다.',
};
export const errorText = (code: string | null | undefined) => (code ? ERROR_TEXT[code] ?? `처리하지 못했습니다(${code})` : null);

/**
 * 서버 경고를 사람이 읽는 말로. 처리 단위 경고는 "PDF 1-3 / 1,2 / ANALYZER_NOT_CONFIGURED" 모양으로 온다.
 * 처리 단위 목록과 같은 내용이면 빈 값을 돌려 두 번 보이지 않게 한다
 */
export function warningText(warning: string, indicatorName: (id: number) => string, shownInUnits = false): string | null {
  const unit = /^PDF (\d+)(?:-(\d+))? \/ ([\d,]*) \/ (\w+)$/.exec(warning.trim());
  if (!unit) return warning;
  if (shownInUnits) return null;
  const [, first, last, ids, code] = unit;
  const pages = !last || first === last ? `${first}쪽` : `${first}~${last}쪽`;
  const names = ids.split(',').filter(Boolean).map(id => indicatorName(Number(id))).join(', ');
  return `${pages}${names ? ` · ${names}` : ''}: ${errorText(code)}`;
}

/** 실패하거나 처리하지 못한 부분을 다시 분석할 수 있는 상태 */
export const canRetry = (a: Pick<DocumentAnalysis, 'status'>) => a.status === 'PARTIAL' || a.status === 'FAILED';
export const isFinished = (a: Pick<DocumentAnalysis, 'status'>) => a.status !== 'PROCESSING';

/** 처리 단위 요약: 끝난 단위와 실패한 단위 */
export function unitSummary(units: AnalysisUnit[]) {
  const failed = units.filter(u => u.status === 'FAILED');
  return { total: units.length, done: units.length - failed.length, failed };
}

/** 사용자가 근거로 승인할 수 있는 원문 성격: 계획 · 미측정 · 부정 서술을 실적으로 올리지 않는다 */
export function approvalBlock(kind: StatementKind): string | null {
  if (kind === 'PLANNED') return '계획을 적은 내용이라 실적 근거로 승인할 수 없습니다. 미측정 · 계획 사유로 기록할 수 있습니다.';
  if (kind === 'NOT_MEASURED') return '측정하지 않았다는 내용이라 실적 근거로 승인할 수 없습니다. 미측정 사유로 기록할 수 있습니다.';
  if (kind === 'NEGATIVE') return '하지 않았다는 내용이라 실적 근거로 승인할 수 없습니다. 미해당 사유로 기록할 수 있습니다.';
  return null;
}

/** 숫자 입력 항목의 근거로 쓸 수 있는 측정치: 실적만. 기준값 · 목표값을 실적으로 넣지 않는다 */
export const actualMeasurements = (c: Pick<AnalysisCandidate, 'measurements'>): AnalysisMeasurement[] => c.measurements.filter(m => m.kind === 'ACTUAL');

const NUMBER = /^[-+]?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?$/;
/** 측정치 값을 숫자 칸에 넣을 값으로. 범위 · 단위가 섞인 값은 빈칸으로 두어 사용자가 판단하게 한다 */
export const numericValue = (value: string) => (NUMBER.test(value.trim()) ? value.trim().replace(/,/g, '') : '');

export interface ApprovalDraft { valueText: string; valueNum: string; unit: string }

/** 승인 칸의 초기값. 사용자가 원문을 보고 고칠 수 있고, 저장하기 전에는 아무것도 근거가 되지 않는다 */
export function draftFrom(c: AnalysisCandidate, inputType: string | null, fileName: string): ApprovalDraft {
  const m = actualMeasurements(c)[0];
  if (inputType === 'number') return { valueText: '', valueNum: m ? numericValue(m.value) : '', unit: m?.unit ?? '' };
  const where = `(${fileName} ${c.page}쪽${c.period ? `, ${c.period}` : ''})`;
  const body = c.quote || c.valueText || c.visualEvidence[0]?.observation || '';
  return { valueText: body ? `${body} ${where}` : '', valueNum: '', unit: '' };
}

export type CandidateState = 'open' | 'approved' | 'excluded';
export const STATE_TEXT: Record<CandidateState, string> = { open: '검토 전', approved: '근거 등록됨', excluded: '제외' };

/** 후보를 지표별로 묶는다. 지표 정의는 분석 당시 값을 쓴다 */
export function byIndicator(a: Pick<DocumentAnalysis, 'candidates' | 'indicators'>) {
  const groups = new Map<number, { indicatorId: number; code: string; name: string; candidates: AnalysisCandidate[] }>();
  for (const c of a.candidates) {
    const d = a.indicators.find(i => i.id === c.indicatorId);
    const g = groups.get(c.indicatorId) ?? { indicatorId: c.indicatorId, code: d?.code ?? '', name: d?.name ?? `항목 ${c.indicatorId}`, candidates: [] };
    g.candidates.push(c);
    groups.set(c.indicatorId, g);
  }
  return [...groups.values()];
}

/** 고른 문서의 실행만 화면에 올린다. 문서를 바꾼 뒤 늦게 온 응답이 다른 문서의 이름을 달고 보이지 않게 한다 */
export const runOfDocument = <T extends { uploadId: number }>(run: T | null | undefined, uploadId: number | null): T | null => (run && run.uploadId === uploadId ? run : null);

/** 실행 목록에 넣거나 같은 실행을 새 값으로 바꾼다(최신순) */
export function mergeRun<T extends { id: number }>(runs: T[], next: T): T[] {
  return [next, ...runs.filter(r => r.id !== next.id)].sort((a, b) => b.id - a.id);
}

/** 먼저 보여 줄 실행: 지금 공시 기준으로 분석한 최신 실행, 없으면 가장 최근 실행 */
export function pickRun<T extends { indicators: Pick<AnalysisIndicator, 'framework'>[] }>(runs: T[], framework: string): T | null {
  return runs.find(r => r.indicators.some(i => i.framework === framework)) ?? runs[0] ?? null;
}

/**
 * 분석 당시 정의와 지금 정의가 같은가. 요구 자료(requirements)는 비교하지 않는다:
 * 팀 서버는 요구 자료와 요약을 합친 값을 쓰고 보고서 화면의 guide 는 그중 하나라, 바뀌지 않아도 다르게 보인다.
 * 요구 자료까지 포함한 비교는 서버가 새 실행을 만들 때 한다(다시 요청하면 새 실행으로 돌아온다)
 */
export const sameDefinition = (a: AnalysisIndicator, b: AnalysisIndicator) =>
  a.framework === b.framework && a.code === b.code && a.name === b.name && (a.inputType ?? null) === (b.inputType ?? null) && a.siteScoped === b.siteScoped;

export type NextAnalysisKind = 'FIRST' | 'NEW_ITEMS' | 'CHANGED' | 'SAME';
export interface NextAnalysis { kind: NextAnalysisKind; definitions: AnalysisIndicator[]; missing: number; changed: number }

/**
 * 이 문서에 새로 요청할 분석. 팀 서버는 파일 · 항목 정의 · 분석 방식이 같으면 저장된 실행을 돌려주고, 하나라도 다르면 새 실행을 만든다.
 * 지금 미충족 항목이 빠져 있으면 지금 항목으로, 아니면 그 실행의 항목으로 요청한다(근거를 채워 줄어든 항목 때문에 새 실행을 만들지 않는다)
 */
export function nextAnalysis(run: Pick<DocumentAnalysis, 'indicators'> | null, targets: AnalysisIndicator[], current: AnalysisIndicator[]): NextAnalysis | null {
  if (!run) return targets.length ? { kind: 'FIRST', definitions: targets, missing: targets.length, changed: 0 } : null;
  const missing = targets.filter(t => !run.indicators.some(i => i.id === t.id)).length;
  if (missing) return { kind: 'NEW_ITEMS', definitions: targets, missing, changed: 0 };
  const stillThere = run.indicators.flatMap(i => current.filter(c => c.id === i.id));
  if (!stillThere.length) return null;
  const changed = run.indicators.filter(i => { const now = current.find(c => c.id === i.id); return !!now && !sameDefinition(i, now); }).length;
  return { kind: changed ? 'CHANGED' : 'SAME', definitions: stillThere, missing: 0, changed };
}

/** 실행을 고르는 목록의 글: 언제 · 어느 공시 기준 · 몇 항목 · 상태 */
export function runLabel(run: Pick<DocumentAnalysis, 'createdAt' | 'indicators' | 'status'>) {
  const when = new Date(run.createdAt);
  const pad = (n: number) => String(n).padStart(2, '0');
  const at = Number.isNaN(when.getTime()) ? run.createdAt.slice(0, 16) : `${when.getFullYear()}-${pad(when.getMonth() + 1)}-${pad(when.getDate())} ${pad(when.getHours())}:${pad(when.getMinutes())}`;
  const frameworks = [...new Set(run.indicators.map(i => i.framework))].join(', ');
  return `${at} · ${frameworks} ${run.indicators.length}개 항목 · ${STATUS_TEXT[run.status]}`;
}

/** 승인 뒤 안내. 승인으로 검증 상태가 올라가지 않으며, 저장된 상태를 그대로 말한다 */
export function verificationNote(verification: string | null | undefined) {
  return verification === 'VERIFIED'
    ? '이 근거의 검증 상태는 Verified입니다. 이번 승인으로 바뀐 것이 아니라 전부터 있던 상태입니다.'
    : '검증 상태는 Potential입니다. 원문 확인만으로 Verified가 되지 않습니다.';
}

/** 분석에 보낼 항목: 아직 충족하지 못한 기업 입력 항목(계약 한도 100개) */
export function indicatorsToAnalyze<T extends { rule: string; fulfilled: boolean }>(rows: T[]) {
  return rows.filter(r => r.rule === 'corp' && !r.fulfilled).slice(0, 100);
}

/** 제외 표시: 계약에 저장 API 가 없어 이 브라우저에만 남긴다 */
const excludedKey = (analysisId: number) => `terre.documentReview.excluded.${analysisId}`;
export function readExcluded(analysisId: number): Set<number> {
  try { return new Set<number>(JSON.parse(localStorage.getItem(excludedKey(analysisId)) ?? '[]')); } catch { return new Set(); }
}
export function writeExcluded(analysisId: number, ordinals: Set<number>) {
  try { localStorage.setItem(excludedKey(analysisId), JSON.stringify([...ordinals])); } catch { /* 저장소를 못 쓰면 이 화면에서만 유지한다 */ }
}

/** 올린 문서 목록: 계약에 목록 API 가 없어 이 브라우저에 번호만 기억하고, 근거에 첨부된 PDF 와 합친다 */
export interface KnownDocument { uploadId: number; fileName: string }
const documentsKey = (scope: string) => `terre.documentReview.documents.${scope}`;
export function readDocuments(scope: string): KnownDocument[] {
  try {
    const value = JSON.parse(localStorage.getItem(documentsKey(scope)) ?? '[]');
    return Array.isArray(value) ? value.filter(d => Number.isInteger(d?.uploadId) && typeof d?.fileName === 'string') : [];
  } catch { return []; }
}
export function rememberDocument(scope: string, doc: KnownDocument) {
  const next = [doc, ...readDocuments(scope).filter(d => d.uploadId !== doc.uploadId)].slice(0, 20);
  try { localStorage.setItem(documentsKey(scope), JSON.stringify(next)); } catch { /* 저장소를 못 쓰면 이번 화면에서만 쓴다 */ }
  return next;
}
export function forgetDocument(scope: string, uploadId: number) {
  const next = readDocuments(scope).filter(d => d.uploadId !== uploadId);
  try { localStorage.setItem(documentsKey(scope), JSON.stringify(next)); } catch { /* 저장소를 못 쓰면 이번 화면에서만 뺀다 */ }
  return next;
}
export function mergeDocuments(known: KnownDocument[], attached: { uploadId: number | null; fileName: string | null }[]) {
  const merged = new Map<number, KnownDocument>();
  for (const d of known) merged.set(d.uploadId, d);
  for (const e of attached) if (e.uploadId != null && e.fileName && /\.pdf$/i.test(e.fileName) && !merged.has(e.uploadId)) merged.set(e.uploadId, { uploadId: e.uploadId, fileName: e.fileName });
  return [...merged.values()];
}
