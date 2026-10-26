/**
 * #81 응답 계약이 확정되기 전, 참고 형태로 구성한 #83 표시 전용 어댑터.
 * HTTP DTO를 확정하거나 그룹·점수·신뢰도를 계산하지 않는다.
 * #81 MR 리뷰에서 실제 응답과 정책을 대조한 뒤 이 경계에서 화면 형식으로 옮긴다.
 * 참고 출처와 검토 기준은 docs/진단-이슈-응답-연결.md에 기록한다.
 */
export const ISSUE_GROUPS = ['FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE', 'NOT_RELEVANT', 'UNKNOWN'] as const;
export type IssueGroup = typeof ISSUE_GROUPS[number];

export interface IssueView {
  key: string;
  name: string | null;
  locked: boolean;
  group: IssueGroup;
  pressureLevel: string | null;
  pressureLevelLabel: string | null;
  noLocation: boolean | null;
  locationNote: string | null;
  verification: 'PREDICTED' | 'VERIFIED' | 'UNKNOWN';
  evidence: string[];
}

export interface DiagnosisIssuesView {
  state: 'unavailable' | 'empty' | 'ready';
  groups: { code: IssueGroup; items: IssueView[] }[];
  invalidCount: number;
}

function text(value: unknown): string | null {
  return typeof value === 'string' && value.trim().length > 0 ? value : null;
}

function groupOf(value: unknown): IssueGroup {
  return ISSUE_GROUPS.find(group => group === value) ?? 'UNKNOWN';
}

/** 누락된 결과와 빈 결과를 구분하며, 응답 순서와 알려지지 않은 그룹도 보존한다. */
export function readDiagnosisIssues(value: unknown): DiagnosisIssuesView {
  if (!Array.isArray(value)) return { state: 'unavailable', groups: [], invalidCount: 0 };
  if (value.length === 0) return { state: 'empty', groups: [], invalidCount: 0 };

  const groups = ISSUE_GROUPS.map(code => ({ code, items: [] as IssueView[] }));
  let invalidCount = 0;
  for (let index = 0; index < value.length; index++) {
    const raw: unknown = value[index];
    if (raw === null || typeof raw !== 'object' || Array.isArray(raw)) {
      invalidCount++;
      continue;
    }
    const row = raw as Record<string, unknown>;
    if (row.locked !== undefined && typeof row.locked !== 'boolean') {
      invalidCount++;
      continue;
    }
    const group = groupOf(row.group);
    const base: IssueView = {
      key: `issue-${index}`,
      name: null,
      locked: row.locked === true,
      group,
      pressureLevel: null,
      pressureLevelLabel: null,
      noLocation: null,
      locationNote: null,
      verification: 'UNKNOWN',
      evidence: [],
    };
    if (!base.locked) {
      const name = text(row.name);
      if (name === null) {
        invalidCount++;
        continue;
      }
      base.name = name;
      base.pressureLevel = text(row.pressureLevel);
      base.pressureLevelLabel = text(row.pressureLevelLabel);
      base.noLocation = typeof row.noLocation === 'boolean' ? row.noLocation : null;
      base.locationNote = text(row.locationNote);
      base.verification = row.verification === 'PREDICTED' || row.verification === 'VERIFIED'
        ? row.verification : 'UNKNOWN';
      base.evidence = Array.isArray(row.evidence)
        ? row.evidence.filter((line): line is string => text(line) !== null)
        : [];
    }
    // 잠금 항목은 서버가 세부 내용을 잘못 포함했더라도 표시 모델에 전달하지 않는다.
    groups.find(item => item.code === group)!.items.push(base);
  }
  return { state: 'ready', groups: groups.filter(group => group.items.length > 0), invalidCount };
}
