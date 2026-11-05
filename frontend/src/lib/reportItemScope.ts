import type { ReportItem, ReportScope } from './api';

/** 사업장별 직접 입력만 사업장 번호를 보낸다. 자동 근거의 사유는 기업 공통이다. */
export function needsEvidenceSite(item: ReportItem): boolean {
  return item.rule === 'corp' && item.siteScoped === true;
}

export function reportInputTarget(item: ReportItem, scope: ReportScope, siteId: number | null) {
  const common: ReportScope = { org: scope.org };
  if (!needsEvidenceSite(item)) return { item, scope: common };
  const site = item.sites?.find(row => row.siteId === siteId);
  if (!site) return null;
  return {
    item: { ...item, status: site.status, evidence: site.evidence ?? null, explanation: site.explanation ?? null },
    scope: { ...common, site: site.siteId },
  };
}
