// 내 사업장 상태: 목록, 고른 사업장(주소의 ?site= 라서 단계를 옮겨도 이어진다), 고른 사업장의 영역과 주변 집계(기능명세 8 · 10행).
// 지도에는 사업장 점 · 고른 사업장의 영역 · 분석 반경 원을 알린다.

import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router';
import { api, ApiError, type Site, type SiteDetail, type SiteNearby } from '../../lib/api';
import type { LngLat, MapCtl } from '../../lib/map';
import { useOpenProject } from '../../lib/openProject';
import { useLoad } from '../../lib/useLoad';
import { changeJourneySite, positiveId } from '../../lib/journey';
import { defaultJourneySite, selectedJourneySite } from '../../lib/journeySite';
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
  const site = selectedJourneySite(sp, sites ?? []);
  const key = site ? `${site.id}:${version}` : '';
  const detail = useLoad(`site:${key}`, () => (site ? api.get<SiteDetail>(`/sites/${site.id}`) : Promise.resolve(null)),
    '알 수 없는 오류가 났습니다.');
  const nearby = useLoad(`nearby:${key}`, () => (site ? api.get<SiteNearby>(`/sites/${site.id}/nearby`) : Promise.resolve(null)),
    '알 수 없는 오류가 났습니다.');

  /** 사업장 고르기(null 이면 고르지 않음). 주소 변경 뒤 선택 좌표로 바로 이동한다. */
  const chooseSite = useCallback((id: number | null, saved?: Pick<Site, 'id' | 'orgId'>) => {
    setSp(prev => {
      const next = new URLSearchParams(prev);
      // 새 등록 응답은 목록 재조회보다 먼저 도착한다. 그 응답의 소속을 사용해 바로 선택한다.
      const chosen = id == null ? null : saved?.id === id ? saved : sites?.find(s => s.id === id);
      return chosen === undefined ? prev : changeJourneySite(next, chosen);
    }, { replace: true });
  }, [setSp, sites]);

  /** 직접 들어온 단계의 첫 선택. 새 수동 선택·잘못된 소속을 덮지 않고 지도 이동 의도도 함께 설정한다. */
  const chooseDefaultSite = useCallback((candidate: Pick<Site, 'id' | 'orgId'>) => {
    setSp(prev => {
      const next = defaultJourneySite(prev, [candidate], candidate.orgId);
      if (!next) return prev;
      flyTo.current = candidate.id;
      return next;
    }, { replace: true });
  }, [setSp]);

  const reload = useCallback(() => setVersion(v => v + 1), []);

  useEffect(() => {
    map.setSites(sites ?? [], site?.id ?? null);
  }, [map, sites, site?.id]);

  // 위치 수정 뒤 목록·상세가 서로 다른 순서로 도착해도 옛 중심에 새 도형/반경을 그리지 않는다.
  const geometryCurrent = !!site && detail.data?.id === site.id
    && detail.data.lat === site.lat && detail.data.lng === site.lng && detail.data.regionCode === site.regionCode;
  const radiiM = geometryCurrent ? nearby.data?.radiiM : undefined;
  useEffect(() => {
    const center: LngLat | null = site ? [site.lng, site.lat] : null;
    map.showSiteArea(center, geometryCurrent ? detail.data?.boundary ?? null : null, radiiM ?? []);
  }, [map, site, detail.data, geometryCurrent, radiiM]);

  const selectedId = site?.id;
  const lat = site?.lat;
  const lng = site?.lng;
  useEffect(() => {
    if (selectedId == null || lat == null || lng == null) return;
    // 기존 2km 카메라 맞춤을 즉시 사용한다. 실제 진단 반경은 서버 집계 그대로다.
    // 집계가 늦게 와도 사용자가 옮긴 지도나 3D 시점을 다시 초기화하지 않는다.
    map.flyToSite([lng, lat], 2000, pad());
  }, [map, selectedId, lat, lng]);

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
    /** 실제 지도에 그린 반경. 목록과 상세 위치가 일치한 뒤에만 공개한다. */
    radiiM,
    chooseSite,
    chooseDefaultSite,
    reload,
  };
}

export type SiteState = ReturnType<typeof useSiteState>;
