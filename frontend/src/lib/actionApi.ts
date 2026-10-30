import { api, ApiError } from './api';
import type { ActionAssessment, ActionPlan, ActionPreparation, ActionSort, InquiryCreated, InquiryInput } from './actionPanel';

/** 완성본 c893701의 Controller 경로. 실제 팀 서버 연결 여부와 별개로 이 계약을 기준으로 자체 검사한다. */
export const actionApi = {
  latest: (siteId: number) => api.get<ActionAssessment | undefined>(`/sites/${siteId}/assessments/latest`),
  plan: async (assessmentId: number, sort: ActionSort) => {
    const plan = await api.get<ActionPlan>(`/assessments/${assessmentId}/actions?sort=${sort}`);
    if (!plan || !Array.isArray(plan.groups) || plan.groups.some(g => !g || typeof g.code !== 'string'
      || typeof g.issueCode !== 'string' || !Array.isArray(g.steps) || !Array.isArray(g.activities)
      || g.activities.some(a => !a || typeof a.code !== 'string' || typeof a.name !== 'string'))) {
      throw new ApiError(200, '활동 후보 응답을 확인할 수 없습니다. 다시 불러와 주세요.');
    }
    return plan;
  },
  preparation: async (framework: string, orgId?: number) => {
    const result = await api.get<ActionPreparation>(
      `/reports/summary?framework=${encodeURIComponent(framework)}${orgId == null ? '' : `&orgId=${orgId}`}`);
    if (!result || result.framework !== framework || !Array.isArray(result.indicators)
      || result.indicators.some(row => !row || !Array.isArray(row.sites) || typeof row.indicatorId !== 'number'
        || !['FULFILLED', 'EXPLAINED', 'OPEN'].includes(row.status))) {
      throw new ApiError(200, '공시 준비 항목 응답을 확인할 수 없습니다. 다시 불러와 주세요.');
    }
    return result;
  },
  inquire: async (body: InquiryInput) => {
    const receipt = await api.post<InquiryCreated>('/inquiries', body);
    if (!receipt || typeof receipt.ticketNo !== 'string' || !receipt.ticketNo.trim()) {
      throw new ApiError(200, '문의 접수번호를 확인하지 못했습니다. 담당자에게 접수 여부를 확인해 주세요.');
    }
    return receipt;
  },
};
