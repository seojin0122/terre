import type { Assessment } from './api';

/** 완성본 ActionPlan/AssessmentView 계약. 팀 API 연결 검사는 QA120에서 별도로 수행한다. */
export type ActionSort = 'priority' | 'effect' | 'difficulty';
export interface ActionActivity {
  code: string; name: string; mitigationStep: string | null; difficulty: string | null;
  effect: string | null; ecosystem: string | null; description: string | null; execAvailable: string | null;
}
export interface ActionGroup {
  code: string; name: string; issueCode: string; issueName: string;
  issueGroup: string | null; issueGroupName: string | null;
  effect: string | null; difficulty: string | null; steps: string[]; activities: ActionActivity[];
}
export interface ActionPlan {
  sort: ActionSort; groups: ActionGroup[]; source: string;
  lockedGroups: number | null; lockedIssues: number | null;
}
export type ActionAssessment = Pick<Assessment, 'id' | 'createdAt' | 'stale' | 'staleReason' | 'issues'> & {
  actionSnapshotAvailable?: boolean;
  site?: { id: number; orgId: number; name: string };
};
export interface ActionIssue { code: string; name: string; group: string; evidence: string[] }
export type PreparationStatus = 'FULFILLED' | 'EXPLAINED' | 'OPEN';
export interface PreparationRow {
  indicatorId: number; name: string; disclosureCode: string | null; state: 'SECURED' | 'OBTAINABLE' | 'CORP_INPUT';
  rule: string; hint: string | null; guide: string | null; inputType: string | null;
  supplyChannel: string | null; mvpScope: string | null; status: PreparationStatus;
  siteScoped: boolean; sites: { siteId: number; siteName: string; status: PreparationStatus }[];
}
export interface ActionPreparation { framework: string; indicators: PreparationRow[] }
export interface InquiryInput {
  type: 'PROJECT' | 'PLAN' | 'CONSULTING'; activityGroup: string | null; siteId: number | null;
  contactName: string; email: string; wishPeriod: string; message: string; agree: boolean;
  assessmentId?: number; issueCode?: string; activityCode?: string;
}
export interface InquiryCreated { id: number; ticketNo: string; status: string }

export const ACTION_SORTS: { code: ActionSort; name: string }[] = [
  { code: 'priority', name: '확인 우선 그룹순' }, { code: 'effect', name: '기대효과 큰 순' },
  { code: 'difficulty', name: '난이도 낮은 순' },
];
export const ACTION_GROUP_NAME: Record<string, string> = { FIRST: '우선 확인', CHECK: '확인', REFERENCE: '참고', INCALCULABLE: '산정 불가' };

export function canUseActions(a: ActionAssessment | null | undefined, siteId: number, orgId: number) {
  return a?.stale === false && a.actionSnapshotAvailable === true
    && a.site?.id === siteId && a.site.orgId === orgId && Array.isArray(a.issues);
}
export function openActionIssues(a: ActionAssessment): ActionIssue[] {
  if (!Array.isArray(a.issues)) return [];
  return a.issues.flatMap(raw => {
    if (!raw || typeof raw !== 'object' || (raw.locked !== undefined && raw.locked !== false) || !Object.hasOwn(ACTION_GROUP_NAME, raw.group)
      || typeof raw.code !== 'string' || typeof raw.name !== 'string') return [];
    return [{ code: raw.code, name: raw.name, group: raw.group,
      evidence: Array.isArray(raw.evidence) ? raw.evidence.filter((x: unknown): x is string => typeof x === 'string') : [] }];
  });
}
/** 열린 이슈 이외에는 응답에 잘못 포함된 활동도 표시하지 않는다. */
export function visibleActionGroups(a: ActionAssessment, plan: ActionPlan): ActionGroup[] {
  const open = new Set(openActionIssues(a).map(i => i.code));
  return plan.groups.filter(g => open.has(g.issueCode));
}
export function clearActionSelection(params: URLSearchParams) {
  ['assessment', 'issue', 'activity', 'evidence'].forEach(key => params.delete(key));
  return params;
}
export function resolveActionSelection(a: ActionAssessment, groups: ActionGroup[], params: URLSearchParams, siteId: number, orgId: number) {
  const requested = ['assessment', 'issue', 'activity', 'evidence'].some(key => params.has(key));
  const invalid = { issue: null, group: null, activity: null, invalid: requested };
  if (!requested || !canUseActions(a, siteId, orgId)) return invalid;
  if (params.get('assessment') !== String(a.id) || params.get('site') !== String(siteId)
    || (params.has('org') && params.get('org') !== String(orgId))) return invalid;
  const issue = openActionIssues(a).find(i => i.code === params.get('issue'));
  if (!issue) return invalid;
  const code = params.get('activity');
  const group = code ? groups.find(g => g.issueCode === issue.code && g.activities.some(x => x.code === code)) : null;
  const activity = group?.activities.find(x => x.code === code) ?? null;
  if (code && !activity) return invalid;
  return { issue, group, activity, invalid: false };
}
export function inquiryMessage(siteName: string, a?: ActionAssessment, issue?: ActionIssue | null, activity?: ActionActivity | null) {
  return `사업장: ${siteName}${a && issue ? `\n진단: ${a.createdAt.slice(0, 16)} / #${a.id}\n이슈: ${issue.name}${activity ? `\n활동 후보: ${activity.name}` : ''}` : ''}\n\n프로젝트 적용 가능 여부와 필요한 자료를 상담하고 싶습니다.`;
}
/** 사업장별 상태가 없으면 기업 전체의 충족 상태로 대신하지 않는다. */
export function preparationStatus(row: PreparationRow, siteId: number): PreparationStatus | null {
  return row.siteScoped ? row.sites.find(s => s.siteId === siteId)?.status ?? null : row.status;
}
