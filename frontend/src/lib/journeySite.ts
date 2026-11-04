import type { Site } from './api';
import { changeJourneySite, positiveId } from './journey';

/** URL에 명시한 사업장만 반환한다. 잘못된 번호·소속을 다른 사업장으로 바꾸지 않는다. */
export function selectedJourneySite<T extends Pick<Site, 'id' | 'orgId'>>(params: URLSearchParams, sites: readonly T[]) {
  if (params.getAll('site').length !== 1 || params.getAll('org').length > 1) return null;
  const id = positiveId(params.get('site'));
  const org = params.has('org') ? positiveId(params.get('org')) : null;
  if (id == null || (params.has('org') && org == null)) return null;
  return sites.find(site => site.id === id && (org == null || site.orgId === org)) ?? null;
}

/** 진단 이후의 미선택 주소만 내 기업의 첫 사업장으로 채운다. 서버 목록 순서를 유지한다. */
export function defaultJourneySite<T extends Pick<Site, 'id' | 'orgId'>>(
  params: URLSearchParams, sites: readonly T[], orgId: number | null | undefined,
) {
  if (params.has('site') || !Number.isSafeInteger(orgId) || orgId == null || orgId <= 0) return null;
  if (params.getAll('org').length > 1 || (params.has('org') && positiveId(params.get('org')) !== orgId)) return null;
  const first = sites.find(site => site.orgId === orgId);
  return first ? changeJourneySite(new URLSearchParams(params), first) : null;
}
