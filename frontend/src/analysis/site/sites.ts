// 내 사업장 상태: 목록, 고른 사업장(주소의 ?site= 라서 단계를 옮겨도 이어진다), 고른 사업장의 영역과 주변 집계(기능명세 8 · 10행).
// 지도에는 사업장 점 · 고른 사업장의 영역 · 분석 반경 원을 알린다.

import { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { api, ApiError, type Site, type SiteDetail, type SiteNearby } from '../../lib/api';
import type { LngLat, MapCtl } from '../../lib/map';
import { useOpenProject } from '../../lib/openProject';
import { useLoad } from '../../lib/useLoad';
import { changeJourneySite, positiveId } from '../../lib/journey';
import { pad } from '../layout';

/** enabled 가 아니면(기업 담당자가 아니면) 목록을 받지 않는다 */
export function useSiteState(map: MapCtl, enabled: boolean) {
  const [sp, setSp] = useSearchParams();
  const siteId = positiveId(sp.get('site'));
  // 이 값을 올리면 목록 · 고른 사업장의 상세 · 주변 집계를 다시 받는다(등록 · 수정 · 삭제 뒤)
  const [version, setVersion] = useState(0);
  // 목록은 다시 받는 동안에도 예전 것을 보여 준다(지도의 사업장 점이 깜빡이지 않게)
  const [sites, setSites] = useState<Site[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  useEffect(() => {
    if (!enabled) return;
    let live = true;
    api.get<Site[]>('/sites')
      .then(rows => {
        if (!live) return;
        setSites(rows);
        setListError(null);
      })
      .catch(e => live && setListError(e instanceof ApiError ? e.message : '사업장 목록을 받지 못했습니다.'));
    return () => {
      live = false;
    };
  }, [enabled, version]);
  const site = sites?.find(s => s.id === siteId) ?? null;
  const key = site ? `${site.id}:${version}` : '';
  const detail = useLoad(`site:${key}`, () => (site ? api.get<SiteDetail>(`/sites/${site.id}`) : Promise.resolve(null)),
    '알 수 없는 오류가 났습니다.');
  const nearby = useLoad(`nearby:${key}`, () => (site ? api.get<SiteNearby>(`/sites/${site.id}/nearby`) : Promise.resolve(null)),
    '알 수 없는 오류가 났습니다.');

  // 고른 사업장으로 지도를 옮길지. 들어올 때 주소에 사업장이 있으면 그리로 간다
  const flyTo = useRef<number | null>(siteId);

  /** 사업장 고르기(null 이면 고르지 않음). 지도는 주변 집계가 오면 가장 큰 반경이 다 보이게 옮긴다 */
  const chooseSite = useCallback((id: number | null, saved?: Pick<Site, 'id' | 'orgId'>) => {
    flyTo.current = id;
    setSp(prev => {
      const next = new URLSearchParams(prev);
      // 새 등록 응답은 목록 재조회보다 먼저 도착한다. 그 응답의 소속을 사용해 바로 선택한다.
      const chosen = id == null ? null : saved?.id === id ? saved : sites?.find(s => s.id === id);
      return chosen === undefined ? prev : changeJourneySite(next, chosen);
    }, { replace: true });
  }, [setSp, sites]);

  const reload = useCallback(() => setVersion(v => v + 1), []);

  useEffect(() => {
    map.setSites(sites ?? [], site?.id ?? null);
  }, [map, sites, site?.id]);

  useEffect(() => {
    const center: LngLat | null = site ? [site.lng, site.lat] : null;
    map.showSiteArea(center, detail.data?.boundary ?? null, nearby.data?.radiiM ?? []);
  }, [map, site, detail.data, nearby.data]);

  useEffect(() => {
    if (!site || flyTo.current !== site.id || nearby.loading) return;
    flyTo.current = null;
    // 주변 집계를 못 받았으면 사업장 둘레 2 km 가 보이게
    map.flyToSite([site.lng, site.lat], nearby.data ? Math.max(...nearby.data.radiiM) : 2000, pad());
  }, [map, site, nearby.loading, nearby.data]);

  // 왼쪽 메뉴의 '열린 프로젝트'에 고른 사업장 이름
  const { setOpenProject } = useOpenProject();
  const siteName = site?.name ?? null;
  useEffect(() => {
    setOpenProject(siteName ? { name: siteName } : null);
  }, [setOpenProject, siteName]);

  return {
    /** 목록. 처음 받는 중이거나 못 받았으면 null */
    sites,
    listError,
    site,
    detail,
    nearby,
    chooseSite,
    reload,
  };
}

export type SiteState = ReturnType<typeof useSiteState>;
