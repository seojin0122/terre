import type { Site } from './api';
import { actionApi } from './actionApi';
import { canUseActions, openActionIssues, type ActionAssessment, type ActionPlan } from './actionPanel';
import { positiveId as positiveJourneyId } from './journey';
export { positiveJourneyId };

export interface ReportJourney {
  site: Site; assessmentId: number; issueCode: string; issueName: string;
  activityCode?: string; activityName?: string;
}
export interface ReportJourneyResult { context: ReportJourney | null; assessment: ActionAssessment | null }

export const hasReportJourney = (params: URLSearchParams) => ['assessment', 'issue', 'activity'].some(key => params.has(key));

/** 근거 선택·상태/분류 필터 변경은 이미 확인한 이슈·활동을 다시 불러오지 않는다. */
export function reportJourneyQuery(params: URLSearchParams) {
  const flow = new URLSearchParams();
  ['org', 'site', 'assessment', 'issue', 'activity', 'framework'].forEach(key => {
    const value = params.get(key); if (value != null) flow.set(key, value);
  });
  return flow.toString();
}

/** URL은 찾을 대상만 지정한다. 표시할 연결 관계는 권한 적용된 응답으로 다시 확인한다. */
export async function loadReportJourney(params: URLSearchParams, sites: Site[], orgId: number | null,
  frameworkAllowed: boolean, api: Pick<typeof actionApi, 'latest' | 'plan'> = actionApi): Promise<ReportJourneyResult> {
  const none = { context: null, assessment: null };
  const siteId = positiveJourneyId(params.get('site'));
  const assessmentId = positiveJourneyId(params.get('assessment'));
  const issueCode = params.get('issue');
  if (!hasReportJourney(params) || !frameworkAllowed || orgId == null || !siteId || !assessmentId || !issueCode
    || (params.has('org') && positiveJourneyId(params.get('org')) !== orgId)) return none;
  const site = sites.find(row => row.id === siteId && row.orgId === orgId);
  if (!site) return none;
  const assessment = await api.latest(site.id);
  if (!assessment || assessment.site?.id !== site.id || assessment.site.orgId !== orgId) return none;
  const invalid = { context: null, assessment };
  if (assessment.id !== assessmentId || !canUseActions(assessment, site.id, orgId)) return invalid;
  const issue = openActionIssues(assessment).find(row => row.code === issueCode);
  if (!issue) return invalid;
  const context: ReportJourney = { site, assessmentId: assessment.id, issueCode: issue.code, issueName: issue.name };
  const activityCode = params.get('activity');
  if (!activityCode) return { assessment, context };
  const plan: ActionPlan = await api.plan(assessment.id, 'priority');
  const activity = plan.groups.filter(group => group.issueCode === issue.code)
    .flatMap(group => group.activities).find(row => row.code === activityCode);
  return { assessment, context: activity ? { ...context, activityCode: activity.code, activityName: activity.name } : null };
}

/** evidence는 파일 번호가 아니라 이 공시 기준에서 준비할 근거항목의 ID다. */
export function reportEvidenceSelection(params: URLSearchParams, frameworkAllowed: boolean,
  context: ReportJourney | null) {
  return frameworkAllowed && (!hasReportJourney(params) || context) ? positiveJourneyId(params.get('evidence')) : null;
}
