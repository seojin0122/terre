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
