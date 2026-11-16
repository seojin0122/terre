import type { AssessmentHistoryRow } from './api';

/** 진단 진입 의도만 전달한다. 결과와 입력은 권한 적용된 API에서 다시 조회한다. */
export interface DiagnosisEntryIntent {
  siteId: number;
  mode: 'past' | 'new';
  assessmentId?: number;
}

export function readDiagnosisEntry(state: unknown, siteId: number): DiagnosisEntryIntent | null {
  if (!state || typeof state !== 'object' || !('diagnosisEntry' in state)) return null;
  const entry = state.diagnosisEntry;
  if (!entry || typeof entry !== 'object' || !('siteId' in entry) || entry.siteId !== siteId || !('mode' in entry)) return null;
  if (entry.mode === 'new') return { siteId, mode: 'new' };
  if (entry.mode !== 'past' || !('assessmentId' in entry) || !Number.isSafeInteger(entry.assessmentId) || Number(entry.assessmentId) <= 0) return null;
  return { siteId, mode: 'past', assessmentId: Number(entry.assessmentId) };
}

/** API 응답 순서와 관계없이 가장 최근 진단을 고른다. 같은 시각에는 나중에 발급한 번호를 쓴다. */
export function latestHistory(rows: AssessmentHistoryRow[]): AssessmentHistoryRow | null {
  return rows.filter(row => Number.isSafeInteger(row.id) && row.id > 0).reduce<AssessmentHistoryRow | null>((latest, row) => {
    if (!latest) return row;
    const time = Date.parse(row.createdAt), previous = Date.parse(latest.createdAt);
    if (Number.isFinite(time) && (!Number.isFinite(previous) || time > previous)) return row;
    return time === previous && row.id > latest.id ? row : latest;
  }, null);
}
