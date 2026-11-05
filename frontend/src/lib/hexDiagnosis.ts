import { canUseActions, openActionIssues, type ActionAssessment } from './actionPanel';
import type { HexParams } from './hexView';

/** 거리 지도와 같은 사업장·같은 최신 진단일 때만 저장된 이슈와 활동을 연결한다. */
export function hexDiagnosisContext(params: Pick<HexParams, 'siteId' | 'assessmentId'> | null,
  assessment: (ActionAssessment & { summary?: { coreRadiusM?: number | null } }) | null | undefined) {
  if (!params || !assessment?.site || params.assessmentId !== assessment.id
    || !canUseActions(assessment, params.siteId, assessment.site.orgId)) return null;
  return { site: assessment.site, assessmentId: assessment.id, createdAt: assessment.createdAt,
    coreRadiusM: assessment.summary?.coreRadiusM ?? null, issues: openActionIssues(assessment) };
}
