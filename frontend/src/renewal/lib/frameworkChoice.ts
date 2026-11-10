// 공시 기준 고르기: 보이는 목록 · 처음 선택 · 저장할 수 있는 조건을 한곳에서 맞춘다.
// 근거항목이 없는 기준은 고를 목록에 넣지 않는다. 다만 이미 고른 기준은 보여 줘야 해제할 수 있다.

interface Choice { code: string; indicator_count: number }

export function frameworkChoices<T extends Choice>(all: T[], selected: string[]) {
  const usable = all.filter(f => f.indicator_count > 0);
  return {
    shown: all.filter(f => f.indicator_count > 0 || selected.includes(f.code)),
    /** 고른 적이 없으면 근거항목이 있는 기준 전체 */
    initial: selected.length ? selected.filter(code => all.some(f => f.code === code)) : usable.map(f => f.code),
  };
}

/** 근거항목이 있는 기준이 하나는 골라져 있어야 저장한다. 숨은 기준이나 빈 기준만 남은 저장을 막는다 */
export const canSaveFrameworks = (all: Choice[], pick: ReadonlySet<string>) => all.some(f => f.indicator_count > 0 && pick.has(f.code));
