import type { ActionAssessment, ActionPlan, ActionSort } from './actionPanel';
import { openActionIssues } from './actionPanel';

/** 자체 검사용 합성 활동. 실제 대조표·금액·기관 원본을 사용하지 않는다. 진단 생성 때 스냅샷으로 저장한다. */
export function mockActionPlan(a: ActionAssessment): ActionPlan {
  return { sort: 'priority', source: '합성 진단에 저장한 활동 후보', lockedGroups: null, lockedIssues: null,
    groups: openActionIssues(a).map((issue, index) => ({
      code: 'SYNTHETIC_GROUP', name: '합성 보전 활동', issueCode: issue.code, issueName: issue.name,
      issueGroup: issue.group, issueGroupName: null, effect: index % 2 ? '보통' : '높음', difficulty: index % 2 ? '낮음' : '높음',
      steps: ['저감', '복원'], activities: [
        { code: `${issue.code}_A`, name: '합성 서식환경 개선', mitigationStep: '저감', difficulty: index % 2 ? '낮음' : '높음', effect: index % 2 ? '보통' : '높음',
          ecosystem: '합성 생태계', description: '선택한 이슈에 대한 활동을 검토하고 필요한 현장 자료를 확인합니다.', execAvailable: '상담 후 확인' },
        { code: `${issue.code}_B`, name: '합성 복원 모니터링', mitigationStep: '복원', difficulty: '보통', effect: '보통',
          ecosystem: null, description: '실행 후 모니터링에 필요한 자료를 상담합니다.', execAvailable: null },
      ],
    })) };
}

/** 완성본 ActionGrouping.sorted와 같은 정렬. 동률은 진단에 저장된 순서를 유지한다. */
export function sortMockActions(plan: ActionPlan, sort: ActionSort): ActionPlan {
  const scale: Record<string, number> = { 낮음: 1, 보통: 2, 높음: 3 };
  const order: Record<string, number> = { FIRST: 0, CHECK: 1, REFERENCE: 2, INCALCULABLE: 3 };
  const value = (g: ActionPlan['groups'][number]) => sort === 'effect' ? -(scale[g.effect ?? ''] ?? 0)
    : sort === 'difficulty' ? scale[g.difficulty ?? ''] ?? 9 : order[g.issueGroup ?? ''] ?? 4;
  return { ...structuredClone(plan), sort, groups: structuredClone(plan.groups).sort((a, b) => value(a) - value(b)) };
}
