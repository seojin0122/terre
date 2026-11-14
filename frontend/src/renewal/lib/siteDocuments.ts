import type { Site } from './api';

/** 삭제되거나 다른 기업의 사업장 주소를 첫 사업장으로 대체한 상태에서는 자동 업로드를 열지 않는다. */
export function siteDocumentTargetMatches(site: Pick<Site, 'id' | 'orgId'>, query: URLSearchParams) {
  return (!query.has('site') || query.get('site') === String(site.id))
    && (!query.has('org') || query.get('org') === String(site.orgId));
}
