import type { Framework, ReportScope, ReportSummary } from './api';

/** 한 기준의 조회 실패가 나머지 공시 기준의 준비 수준을 숨기지 않게 따로 보관한다. */
export interface CoverageRow {
  framework: Framework;
  summary: ReportSummary | null;
  error: string | null;
}

export type CoverageLoader = (framework: string, scope: ReportScope) => Promise<ReportSummary>;

export async function loadCoverageRows(frameworks: Framework[], scope: ReportScope, load: CoverageLoader): Promise<CoverageRow[]> {
  return Promise.all(frameworks.map(async framework => {
    try {
      const summary = await load(framework.code, scope);
      if (!isCoverageSummary(summary, framework.code)) throw new Error('공시 준비 수준 응답을 확인할 수 없습니다.');
      return { framework, summary, error: null };
    } catch (error) {
      return { framework, summary: null, error: error instanceof Error ? error.message : '불러오지 못했습니다.' };
    }
  }));
}

/** 손상·다른 기준 응답을 0%로 그리거나, 음수·분모 초과 막대를 표시하지 않는다. */
export function isCoverageSummary(value: ReportSummary | null | undefined, framework: string): value is ReportSummary {
  if (!value || value.framework?.code !== framework) return false;
  const { totalItems, met, explained, unmet, responseRate } = value;
  return [totalItems, met, explained, unmet].every(n => Number.isSafeInteger(n) && n >= 0)
    && met + explained + unmet === totalItems
    && (responseRate === null || (Number.isFinite(responseRate) && responseRate >= 0 && responseRate <= 1))
    && (totalItems !== 0 || responseRate === null);
}

/** 서버의 대응률을 표시할 뿐, 설명 완료를 충족에 더하거나 새 판정식을 만들지 않는다. */
export function coveragePercent(summary: ReportSummary): number | null {
  return summary.responseRate === null ? null : Math.round(summary.responseRate * 100);
}
