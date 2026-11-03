// 관리자 서비스 설정 화면(#98)의 판단 규칙. 화면 없이 검사할 수 있게 여기에 둔다(frameworkAdmin.ts 와 같은 방식).
// 화면 검사는 미리 알려 주는 것뿐이고 최종 판단은 서버(FreeIssuePolicy · SpeciesDisplaySettings)가 한다.

import {
  FREE_ISSUE_LIMIT_MAX,
  SPECIES_FIELD_ROLES,
  type FreeIssueGroup,
  type ServiceSettings,
  type ServiceSettingsRequest,
} from './api';

export type SpeciesRole = (typeof SPECIES_FIELD_ROLES)[number];

/** 'ALL' 을 뺀 이슈 그룹(해당 없음은 고를 수 없어 없다). 화면은 이 순서로 보인다 */
export const FREE_GROUPS = ['FIRST', 'CHECK', 'REFERENCE', 'INCALCULABLE'] as const satisfies readonly FreeIssueGroup[];

/** 입력 중인 값. 건수는 입력칸 문자열 그대로 둔다 */
export interface SettingsForm {
  paywallEnabled: boolean;
  groups: FreeIssueGroup[];
  limit: string;
  fields: Record<SpeciesRole, string[]>;
}

export type SettingsProblems = Partial<Record<'groups' | 'limit', 'groupsRequired' | 'limitInvalid'>>;

export function formOf(s: ServiceSettings): SettingsForm {
  const fields = {} as Record<SpeciesRole, string[]>;
  for (const role of SPECIES_FIELD_ROLES) fields[role] = [...(s.speciesFieldsByRole[role] ?? [])];
  return { paywallEnabled: s.paywallEnabled, groups: [...s.freeIssueGroups], limit: String(s.freeIssueLimit), fields };
}

/** 'ALL' 을 고르면 다른 그룹을 모두 풀고, 다른 그룹을 고르면 'ALL' 을 푼다(서버: ALL 은 혼자만) */
export function toggleGroup(groups: FreeIssueGroup[], g: FreeIssueGroup): FreeIssueGroup[] {
  if (groups.includes(g)) return groups.filter(x => x !== g);
  if (g === 'ALL') return ['ALL'];
  const next = [...groups.filter(x => x !== 'ALL'), g];
  return FREE_GROUPS.filter(x => next.includes(x));
}

/**
 * 표시 항목을 켜고 끈다. 순서는 고를 수 있는 목록(availableSpeciesFields) 순서로 맞춘다(서버는 보낸 순서대로 카드에 보인다).
 * 목록에 없는 키는 남기지 않는다(서버가 400 으로 거절한다)
 */
export function toggleField(selected: string[], key: string, available: { key: string }[]): string[] {
  const next = selected.includes(key) ? selected.filter(k => k !== key) : [...selected, key];
  return available.map(f => f.key).filter(k => next.includes(k));
}

/** 0 ~ 1,000 정수 문자열인지. 소수 · 음수 · 지수 표기 · 빈칸은 아니다 */
function limitValue(text: string): number | null {
  const t = text.trim();
  if (!/^\d+$/.test(t)) return null;
  const n = Number(t);
  return n <= FREE_ISSUE_LIMIT_MAX ? n : null;
}

/** 보내기 전에 화면이 막는 것. 무료 제한을 꺼도 그룹 · 건수를 함께 저장하므로 늘 본다 */
export function formProblems(form: SettingsForm): SettingsProblems {
  const p: SettingsProblems = {};
  if (!form.groups.length) p.groups = 'groupsRequired';
  if (limitValue(form.limit) == null) p.limit = 'limitInvalid';
  return p;
}

export const hasProblems = (p: SettingsProblems) => Object.keys(p).length > 0;

/** 요청 본문. formProblems 가 비었을 때만 부른다 */
export function requestBody(form: SettingsForm): ServiceSettingsRequest {
  const speciesFieldsByRole = {} as ServiceSettingsRequest['speciesFieldsByRole'];
  for (const role of SPECIES_FIELD_ROLES) speciesFieldsByRole[role] = [...form.fields[role]];
  return {
    paywallEnabled: form.paywallEnabled,
    freeIssueGroups: [...form.groups],
    freeIssueLimit: limitValue(form.limit) ?? 0,
    speciesFieldsByRole,
  };
}

const sameList = <T,>(a: T[], b: T[]) => a.length === b.length && a.every((x, i) => x === b[i]);

/** 서버에 저장된 값과 입력이 다른지(저장 · 변경 취소 버튼을 켤지) */
export function isChanged(form: SettingsForm, saved: ServiceSettings): boolean {
  const base = formOf(saved);
  return form.paywallEnabled !== base.paywallEnabled
    || !sameList(form.groups, base.groups)
    || form.limit.trim() !== base.limit
    || SPECIES_FIELD_ROLES.some(role => !sameList(form.fields[role], base.fields[role]));
}
