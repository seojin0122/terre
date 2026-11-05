import type { ReportItem } from './api';

const STAGES = new Set(['L', 'E', 'A', 'P']);

/** 원본·서버와 같이 E·A 등의 복수 단계는 각 단계에 한 번씩 포함한다. */
export function includesLeapStage(value: string | null | undefined, stage: string): boolean {
  return STAGES.has(stage) && value != null && value.split(/[·,\s]+/).includes(stage);
}

/** 기업 전체 항목은 임의의 대표 사업장을 고르지 않고 응답의 각 사업장 근거를 이름과 함께 펼친다. */
export function leapEvidenceRows(items: ReportItem[]) {
  return items.filter(item => item.status === 'met').flatMap(item => {
    if (item.evidence) return [{ name: item.name, evidence: item.evidence }];
    return (item.sites ?? []).flatMap(site => site.status === 'met' && site.evidence
      ? [{ name: `${item.name} (${site.siteName})`, evidence: site.evidence }] : []);
  });
}
