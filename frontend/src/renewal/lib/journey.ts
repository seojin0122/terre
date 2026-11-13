import type { ActionGroup, Assessment, OpenIssue } from './api';

/** 입력 비교를 마친 진단만 현재 사업장에 연결한다. 판정 정보가 없는 예전 응답도 재진단 대상으로 둔다. */
/** 이력에서 고른 진단의 조회 상태. 응답이 그 진단과 일치하기 전에는 다른 진단으로 대신 보여 주지 않는다 */
export type PastView = 'none' | 'ready' | 'loading' | 'failed';
export function pastViewState(viewId: number | null, past: { data: { id: number } | null; error: string | null; loading: boolean }): PastView {
  if (viewId == null) return 'none';
  if (past.data?.id === viewId) return 'ready';
  if (past.loading) return 'loading';
  return past.error ? 'failed' : 'loading';
}

export function isAssessmentCurrent(assessment: Pick<Assessment, 'stale'> | null | undefined) {
  return assessment?.stale === false;
}

/** 대응 활동과 공시 준비로 이어갈 때는 진단 당시의 활동 추천도 남아 있어야 한다. */
export function canContinueJourney(assessment: Pick<Assessment, 'stale' | 'actionSnapshotAvailable'> | null | undefined) {
  return isAssessmentCurrent(assessment) && assessment?.actionSnapshotAvailable === true;
}

/** URL에는 식별자만 둔다. 표시할 이름과 연결 관계는 권한 적용된 서버 응답으로 확인한다. */
export const JOURNEY_KEYS = ['assessment', 'issue', 'activity', 'evidence'] as const;
export function clearJourney(params: URLSearchParams) {
  JOURNEY_KEYS.forEach(key => params.delete(key));
  return params;
}

/** 같은 사업장의 단계 이동에는 선택을 보존한다. 도착 화면에서 서버 자료로 다시 검증한다. */
export function journeySearch(params: URLSearchParams, path: string) {
  const keep = new URLSearchParams();
  // 사업장 문서는 사업장 · 고객사만 넘긴다(진단 · 이슈 같은 단계 값은 그 화면에서 쓰지 않는다)
  // 프로젝트 · 모니터링 · 종 후보 검토는 고객사(관리자의 조회 고객사)만 넘긴다
  (path === '/materials' ? ['site', 'org'] : ['/projects', '/monitoring', '/review'].includes(path) ? ['org']
    : ['site', 'org', 'scopeSite', 'assessment', 'issue', 'activity', 'fw', ...(path === '/report' ? ['evidence'] : [])])
    .forEach(key => { const value = params.get(key); if (value) keep.set(key, value); });
  return keep.size ? `?${keep}` : '';
}

export function journeyUrl(path: string, context: {
  siteId: number; orgId: number; assessmentId?: number; issueCode?: string;
  activityCode?: string; framework?: string; evidenceId?: number;
}) {
  const p = new URLSearchParams({ site: String(context.siteId), org: String(context.orgId) });
  if (context.assessmentId != null) p.set('assessment', String(context.assessmentId));
  if (context.issueCode) p.set('issue', context.issueCode);
  if (context.activityCode) p.set('activity', context.activityCode);
  if (context.framework) p.set('fw', context.framework);
  if (context.evidenceId != null) p.set('evidence', String(context.evidenceId));
  return `${path}?${p}`;
}

export function resolveJourney(assessment: Assessment, groups: ActionGroup[], params: URLSearchParams) {
  const issueCode = params.get('issue');
  const activityCode = params.get('activity');
  const requested = JOURNEY_KEYS.some(k => params.has(k));
  const invalid = { issue: null, activity: null, group: null, invalid: requested };
  if (!requested) return invalid;
  if (!canContinueJourney(assessment)) return invalid;
  if (params.get('assessment') !== String(assessment.id)
    || params.get('site') !== String(assessment.site.id)
    || (params.has('org') && params.get('org') !== String(assessment.site.orgId))) return invalid;
  const issue = assessment.issues.find((i): i is OpenIssue => !i.locked && i.code === issueCode && i.group !== 'NOT_RELEVANT');
  if (!issue) return invalid;
  const group = activityCode ? groups.find(g => g.issueCode === issue.code && g.activities.some(x => x.code === activityCode)) : null;
  const activity = group?.activities.find(x => x.code === activityCode) ?? null;
  if (activityCode && !activity) return invalid;
  return { issue, group, activity, invalid: false };
}
