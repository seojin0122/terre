import type { ActionAssessment, ActionGroup } from './actionPanel';
import { resolveActionSelection } from './actionPanel';

/** 판정 정보가 없는 예전 응답을 현재 결과로 취급하지 않는다. */
export function isAssessmentCurrent(a: Pick<ActionAssessment, 'stale'> | null | undefined) {
  return a?.stale === false;
}

export function canContinueJourney(a: Pick<ActionAssessment, 'stale' | 'actionSnapshotAvailable'> | null | undefined) {
  return isAssessmentCurrent(a) && a?.actionSnapshotAvailable === true;
}

export const JOURNEY_KEYS = ['assessment', 'issue', 'activity', 'evidence'] as const;
export function clearJourney(params: URLSearchParams) {
  JOURNEY_KEYS.forEach(key => params.delete(key));
  return params;
}

/** 주소에는 식별자만 전달하고 표시·권한·연결 관계는 도착 화면에서 다시 확인한다. */
export function journeySearch(params: URLSearchParams, path: string) {
  const keep = new URLSearchParams();
  ['site', 'org', 'assessment', 'issue', 'activity', 'framework', ...(path === '/report' ? ['evidence'] : [])]
    .forEach(key => { const value = params.get(key); if (value) keep.set(key, value); });
  return keep.size ? `?${keep}` : '';
}

export function journeyUrl(path: string, context: {
  siteId: number; orgId: number; assessmentId?: number; issueCode?: string;
  activityCode?: string; framework?: string; evidenceId?: number;
}) {
  const params = new URLSearchParams({ site: String(context.siteId), org: String(context.orgId) });
  if (context.assessmentId != null) params.set('assessment', String(context.assessmentId));
  if (context.issueCode) params.set('issue', context.issueCode);
  if (context.activityCode) params.set('activity', context.activityCode);
  if (context.framework) params.set('framework', context.framework);
  if (context.evidenceId != null) params.set('evidence', String(context.evidenceId));
  return `${path}${journeySearch(params, path)}`;
}

export function positiveId(value: string | null) {
  if (!value || !/^[1-9]\d*$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

/** 같은 사업장을 다시 고르면 유지하고, 변경·해제 시에는 이전 진단 선택을 제거한다. */
export function changeJourneySite(params: URLSearchParams, site: { id: number; orgId: number } | null) {
  const same = site && params.get('site') === String(site.id)
    && (!params.has('org') || params.get('org') === String(site.orgId));
  if (!same) clearJourney(params);
  if (site) { params.set('site', String(site.id)); params.set('org', String(site.orgId)); }
  else { params.delete('site'); params.delete('org'); }
  return params;
}

export function resolveJourney(a: ActionAssessment, groups: ActionGroup[], params: URLSearchParams) {
  if (!a.site) return { issue: null, group: null, activity: null, invalid: JOURNEY_KEYS.some(k => params.has(k)) };
  return resolveActionSelection(a, groups, params, a.site.id, a.site.orgId);
}
