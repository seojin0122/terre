/**
 * 완성본 91e082f의 IssueGroups/IssueCard 동작에 맞춘 #83 표시 어댑터.
 * 우선 확인·확인·참고·산정 불가만 묶고 해당 없음은 표시하지 않는다.
 * 신뢰도 누락은 완성본처럼 Potential, 그룹 없는 과거 응답은 이름만 표시한다.
 * 출처·자체 검증과 후속 실제 연결 QA는 docs/진단-이슈-응답-연결.md에 기록한다.
 */
export const ISSUE_GROUPS = ['FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE'] as const;
export type IssueGroup = typeof ISSUE_GROUPS[number];

export interface IssueView {
  key: string;
  name: string | null;
  locked: boolean;
  group: IssueGroup | 'UNKNOWN';
  pressureLevel: string | null;
  pressureLevelLabel: string | null;
  noLocation: boolean | null;
  locationNote: string | null;
  verification: 'PREDICTED' | 'VERIFIED' | 'UNKNOWN';
  evidence: string[];
}

export interface DiagnosisIssuesView {
  state: 'unavailable' | 'empty' | 'legacy' | 'ready';
  groups: { code: IssueGroup; items: IssueView[] }[];
  legacyItems?: IssueView[];
  invalidCount: number;
}

function text(value: unknown): string | null {
  return typeof value === 'string' && value.trim().length > 0 ? value : null;
}

function groupOf(value: unknown): IssueView['group'] {
  return ISSUE_GROUPS.find(group => group === value) ?? 'UNKNOWN';
}

/** 점수·rank를 재계산하지 않고 완성본의 그룹·기본값·과거 응답 표시를 적용한다. */
export function readDiagnosisIssues(value: unknown): DiagnosisIssuesView {
  if (!Array.isArray(value)) return { state: 'unavailable', groups: [], invalidCount: 0 };
  if (value.length === 0) return { state: 'empty', groups: [], invalidCount: 0 };

  const groups = ISSUE_GROUPS.map(code => ({ code, items: [] as IssueView[] }));
  const legacy = value.every(raw => raw !== null && typeof raw === 'object' && !Array.isArray(raw)
    && (raw as Record<string, unknown>).group == null);
  const legacyItems: IssueView[] = [];
  let invalidCount = 0;
  for (let index = 0; index < value.length; index++) {
    const raw: unknown = value[index];
    if (raw === null || typeof raw !== 'object' || Array.isArray(raw)) {
      invalidCount++;
      continue;
    }
    const row = raw as Record<string, unknown>;
    // 해당 없음은 완성본처럼 그룹 건수·잠금 안내에서도 제외한다.
    if (row.group === 'NOT_RELEVANT') continue;
    if (row.locked !== undefined && typeof row.locked !== 'boolean') {
      invalidCount++;
      continue;
    }
    const group = groupOf(row.group);
    if (group === 'UNKNOWN' && !legacy) {
      invalidCount++;
      continue;
    }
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
      base.verification = row.verification == null ? 'PREDICTED'
        : row.verification === 'PREDICTED' || row.verification === 'VERIFIED' ? row.verification : 'UNKNOWN';
      base.evidence = Array.isArray(row.evidence)
        ? row.evidence.filter((line): line is string => text(line) !== null)
        : [];
    }
    // 잠금 항목은 서버가 세부 내용을 잘못 포함했더라도 표시 모델에 전달하지 않는다.
    if (legacy) {
      if (!base.locked) legacyItems.push(base);
    } else groups.find(item => item.code === group)!.items.push(base);
  }
  if (legacy) return { state: 'legacy', groups: [], legacyItems, invalidCount };
  const shown = groups.filter(group => group.items.length > 0);
  return { state: shown.length === 0 && invalidCount === 0 ? 'empty' : 'ready', groups: shown, invalidCount };
}
