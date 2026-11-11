/** 여러 읍면동 고르기의 선택 목록 계산. 서버 응답과 상관없이 누른 순서대로 쌓고, 같은 곳을 다시 누르면 뺀다 */

export const REGION_SELECT_LIMIT = 20;

export type RegionPick =
  | { kind: 'ok'; codes: string[]; add: boolean }
  | { kind: 'needEmd' }
  | { kind: 'limit' };

const isEmd = (code: string) => code.length >= 10;

/** 사업장 자연 현황은 그 사업장의 단독 읍면동일 때만 재사용한다. 합산 결과의 첫 코드 일치로 판단하지 않는다. */
export function isSingleSiteRegion(codes: readonly string[] | null | undefined, siteRegionCode: string | null | undefined): boolean {
  return !!siteRegionCode && codes?.length === 1 && codes[0] === siteRegionCode;
}

/**
 * @param current  지금 고른 지역 코드(아직 응답이 오지 않은 것까지)
 * @param additive 여러 곳 고르기를 켰거나 Shift 를 누른 채 골랐는지. 여러 곳은 읍면동끼리만 함께 고를 수 있다
 */
export function nextRegionPick(current: readonly string[], code: string, additive: boolean): RegionPick {
  if (additive && !isEmd(code)) return { kind: 'needEmd' };
  const cur = current.filter(isEmd);
  const add = additive && cur.length > 0;
  const codes = !add ? [code] : cur.includes(code) ? cur.filter(c => c !== code) : [...cur, code];
  if (codes.length > REGION_SELECT_LIMIT) return { kind: 'limit' };
  return { kind: 'ok', codes, add };
}
