/** 조회 고객사는 로그인 계정과 별개다. 역할·소속을 바꾸지 않고 URL의 기업 범위만 바꾼다. */
export function customerId(value: string | null): number | null {
  if (!value || !/^[1-9]\d*$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

/** 기업을 바꾸면 앞 기업의 사업장·진단·보고서 범위를 모두 내려놓는다. */
export function selectCustomer(params: URLSearchParams, id: number | null): URLSearchParams {
  const next = new URLSearchParams(params);
  ['site', 'scopeSite', 'assessment', 'issue', 'activity', 'evidence', 'project'].forEach(key => next.delete(key));
  if (id == null) next.delete('org'); else next.set('org', String(id));
  return next;
}

/** 관리자는 기업을 먼저 고른다. 고른 기업의 사업장만 목록·지도·다음 단계에 사용한다. */
export function customerSites<T extends { orgId: number }>(sites: T[], role: string | undefined, org: string | null): T[] {
  if (role !== 'ADMIN') return sites;
  const id = customerId(org);
  return id == null ? [] : sites.filter(site => site.orgId === id);
}

/** 관리자는 선택 기업을 엄격히 따르고, 다른 역할의 기존 고객사별 첫 사업장 선택은 유지한다. */
export function selectedCustomerSite<T extends { id: number; orgId: number }>(sites: T[], role: string | undefined, wanted: number, org: string | null = null): T | null {
  const selected = sites.find(site => site.id === wanted);
  if (role === 'ADMIN') return selected ?? (wanted ? null : sites[0]) ?? null;
  return selected ?? (org ? sites.find(site => String(site.orgId) === org) : sites[0]) ?? null;
}

/** 관리자 메뉴의 두 가지 일. 운영 관리 화면(/admin/*)이 아니면 고객 업무다(고객사 조회 포함). */
export function adminMode(path: string): 'customer' | 'ops' {
  return path.startsWith('/admin/') && path !== '/admin/customers' ? 'ops' : 'customer';
}

const CONTRACT_ORDER: Record<string, number> = { ACTIVE: 0, NONE: 1, ENDED: 2 };
/**
 * 고객사 조회 목록: 실행 계약 상태 · 이름으로 거르고, 실행 계약 중인 기업(지금 지원하는 고객)을 먼저,
 * 같은 상태끼리는 이름 순으로 둔다.
 */
export function customerRows<T extends { name: string; contractStatus: string }>(list: T[], contract: string, query: string): T[] {
  const q = query.trim().toLocaleLowerCase();
  return list
    .filter(c => (!contract || c.contractStatus === contract) && (!q || c.name.toLocaleLowerCase().includes(q)))
    .sort((a, b) => (CONTRACT_ORDER[a.contractStatus] ?? 9) - (CONTRACT_ORDER[b.contractStatus] ?? 9) || a.name.localeCompare(b.name, 'ko'));
}

/**
 * 관리자 · 컨설턴트만 소속된 기업(운영사 쪽 소속)은 고객사가 아니다. 기업 담당자가 한 명이라도 있으면 고객사로 본다.
 * 계정이 없는 기업은 판단할 근거가 없어 고객사로 남긴다.
 */
export function staffOrgIds(users: { orgId: number | null; role: string }[]): Set<number> {
  const roles = new Map<number, Set<string>>();
  for (const u of users) {
    if (u.orgId == null) continue;
    if (!roles.has(u.orgId)) roles.set(u.orgId, new Set());
    roles.get(u.orgId)!.add(u.role);
  }
  return new Set([...roles].filter(([, r]) => !r.has('CORP')).map(([id]) => id));
}
