// 지도 화면의 상태와 동작: 레이어 켜고 끄기, 지역 고르기(검색 · 지도에서 읍면동 누르기 · 여러 읍면동 함께 고르기),
// 고른 지역의 자연 현황 요약 · 보호종 카드 받기, 내 사업장(목록 · 고른 사업장 · 주변 집계).
// 지도(MapCtl)는 하나를 계속 쓰고, 이 상태가 바뀔 때 지도에 알린다.

import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { api, ApiError, type MapLayers, type RegionDetail, type SpeciesCard } from '../lib/api';
import { useAuth } from '../lib/auth';
import type { Layers, MapCtl, PickedRegion } from '../lib/map';
import { useLoad } from '../lib/useLoad';
import { MAP_LAYER_TEXT } from '../copy/map';
import type { HexLegend } from '../lib/hexView';
import { pad } from './layout';
import { useSiteState } from './site/sites';

const NO_LAYERS: MapLayers = { revision: '', layers: [] };
const INITIAL_LAYERS: Layers = { admin: true, relief: false, rings: true, kinds: {} };
/** 함께 고를 수 있는 읍면동 수(서버와 같은 값) */
const MAX_REGIONS = 20;

/** 고른 지역의 자연 현황 요약과 보호종 카드. 받는 중이면 loading, 못 받으면 그 부분의 오류 문구 */
export interface RegionInfo {
  loading: boolean;
  detail: RegionDetail | null;
  detailError: string | null;
  species: SpeciesCard[];
  speciesError: string | null;
}
const NO_INFO: RegionInfo = { loading: false, detail: null, detailError: null, species: [], speciesError: null };

const errorText = (r: PromiseSettledResult<unknown>) =>
  r.status === 'rejected' ? (r.reason instanceof ApiError ? r.reason.message : '서버에 연결하지 못했습니다.') : null;

/**
 * 고른 지역 목록을 지도 · 패널에 보일 하나로. 여러 곳이면 이름을 "해룡면 · 별량면"(4곳부터 "해룡면 외 3곳")으로.
 * 여러 곳의 범위는 지도에서 눌러 고른 곳의 범위를 몰라 여기서 정하지 않고, 서버 요약(고른 곳을 모두 합친 범위)으로 맞춘다
 */
function combined(list: PickedRegion[]): PickedRegion | null {
  if (list.length <= 1) return list[0] ?? null;
  const names = list.map(x => x.name);
  const name = names.length <= 3 ? names.join(' · ') : `${names[0]} 외 ${names.length - 1}곳`;
  const last = list[list.length - 1];
  return { code: list[0].code, codes: list.map(x => x.code), name, fullName: name, level: 'EMD', at: last.at };
}

function useMapState(map: MapCtl) {
  const [hexLegend, setHexLegend] = useState<HexLegend | null>(null);
  const [layers, setLayersState] = useState<Layers>(INITIAL_LAYERS);
  // 공개 레이어 설정을 다시 확인하는 동안에는 이전 설정을 지도의 정답으로 남기지 않는다.
  const registryRequest = useRef<Promise<MapLayers> | null>(null);
  const registryRetryPending = useRef(false);
  const registryLoad = useLoad('map-layers', () => {
    registryRetryPending.current = false;
    // 같은 요청이 끝나기 전에는 Promise를 함께 쓴다(개발 모드의 effect 재실행도 포함).
    registryRequest.current ??= api.get<MapLayers>('/layers').finally(() => {
      registryRequest.current = null;
    });
    return registryRequest.current;
  }, MAP_LAYER_TEXT.failed);
  const registry = registryLoad.data ?? NO_LAYERS;
  const retryMapLayers = () => {
    // 클릭 직후 재렌더되기 전 연타도 한 번의 재시도로 처리한다.
    if (registryLoad.loading || registryRetryPending.current || registryRequest.current) return;
    registryRetryPending.current = true;
    registryLoad.retry();
  };
  /** 고른 지역. 여러 곳은 읍면동끼리만 */
  const [picked, setPicked] = useState<PickedRegion[]>([]);
  /** 켜면 누르거나 검색한 읍면동을 지금 고른 곳에 더하거나 뺀다(Shift 를 누른 채 눌러도 같다) */
  const [multi, setMulti] = useState(false);
  const [info, setInfo] = useState<RegionInfo>(NO_INFO);
  const [notice, setNotice] = useState<string | null>(null);
  // 지역을 빠르게 바꿀 때 늦게 도착한 예전 요약은 버린다
  const seq = useRef(0);
  const autoRegion = useRef(false);
  const lastSite = useRef<string | null>(null);
  useEffect(() => () => { ++seq.current; lastSite.current = null; }, []);

  /** 고른 지역을 바꾸고 지도에 알린 뒤, 요약 · 보호종 카드를 받는다. fit 이 아니면(지도에서 더하기 · 빼기) 지도를 옮기지 않는다 */
  const apply = useCallback((list: PickedRegion[], fit = true, fromSite = false) => {
    setNotice(null);
    setPicked(list);
    const c = combined(list);
    map.showRegion(fit || !c ? c : { ...c, bbox: undefined }, pad());
    const my = ++seq.current;
    if (!list.length) {
      setInfo(NO_INFO);
      return;
    }
    setInfo({ ...NO_INFO, loading: true });
    const codes = list.map(x => x.code);
    const q = codes.map(encodeURIComponent).join(',');
    const first = encodeURIComponent(codes[0]);
    Promise.allSettled([
      api.get<RegionDetail>(codes.length > 1 ? `/regions/summary?codes=${q}` : `/regions/${first}`),
      api.get<SpeciesCard[]>(`/regions/species?codes=${q}`),
    ]).then(([d, sp]) => {
      if (my !== seq.current) return;
      const detail = d.status === 'fulfilled' ? d.value : null;
      if (fromSite && c && detail) {
        // 사업장 중심은 그대로 두고 지역의 정식 명칭·이름표 위치만 보완한다.
        const region: PickedRegion = { code: detail.code, name: detail.name, fullName: detail.fullName,
          level: detail.level, at: detail.center };
        setPicked([region]);
        map.showRegion(region, pad());
      }
      // 여러 곳: 이름표를 합친 구역 안의 한 점으로 옮기고, 검색으로 더했으면 합친 범위로 지도를 맞춘다
      if (c && list.length > 1 && detail) map.showRegion({ ...c, at: detail.center, bbox: fit ? detail.bbox : undefined }, pad());
      setInfo({
        loading: false,
        detail,
        detailError: errorText(d),
        species: sp.status === 'fulfilled' ? sp.value : [],
        speciesError: errorText(sp),
      });
    });
  }, [map]);

  /**
   * 지역 고르기. add 이고(여러 곳 고르기 켬 · Shift) 지금 고른 곳이 읍면동이면 그 읍면동을 더하거나 뺀다.
   * 시군구를 고르거나 add 가 아니면 그곳 하나만. null 이면 모두 지운다
   */
  const selectRegion = useCallback((r: PickedRegion | null, add = false) => {
    autoRegion.current = false;
    setNotice(null);
    if (!r) return apply([]);
    const emdOnly = picked.length > 0 && picked.every(x => x.level === 'EMD');
    if (!add || r.level !== 'EMD' || !emdOnly) return apply([r]);
    if (picked.some(x => x.code === r.code)) return apply(picked.filter(x => x.code !== r.code), false);
    if (picked.length >= MAX_REGIONS) return setNotice(`한 번에 ${MAX_REGIONS}곳까지 함께 고를 수 있습니다.`);
    // 검색으로 더하면(범위를 알면) 고른 곳이 모두 보이게 옮기고, 지도에서 눌러 더하면 그대로 둔다
    apply([...picked, r], !!r.bbox);
  }, [picked, apply]);

  // 지도는 화면을 나갔다 와도(다른 메뉴 · 다른 계정) 그대로 남아 있다. 이 화면의 상태는 처음 값으로 시작하므로
  // 들어올 때 지도도 처음 값으로 맞춘다(켜 둔 고도 음영 · 예전에 고른 지역 강조가 남지 않게)
  useEffect(() => {
    map.setLayers(INITIAL_LAYERS);
    map.showRegion(null);
    map.setSites([], null);
    map.showSiteArea(null, null, []);
  }, [map]);

  // 사업장은 기업 담당자만(컨설턴트는 고객사를 고른 뒤 그 기업의 사업장을 다룬다)
  const { me } = useAuth();
  const sites = useSiteState(map, me?.role === 'CORP');
  const { chooseSite } = sites;
  const selectedId = sites.site?.id;
  const siteLng = sites.site?.lng;
  const siteLat = sites.site?.lat;
  const siteRegionCode = sites.site?.regionCode;
  const siteRegionName = sites.site?.regionName;
  // 외부 URL·서버 사업장 선택을 지도와 맞춘다. 원시 선택값이 바뀔 때만 실행해 재렌더 반복을 막는다.
  /* eslint-disable react-hooks/set-state-in-effect */
  useEffect(() => {
    const key = JSON.stringify([selectedId, siteLng, siteLat, siteRegionCode]);
    if (lastSite.current === key) return;
    lastSite.current = key;
    // 같은 사업장의 단순 재조회·단계 이동은 사용자가 고른 지역을 덮지 않는다.
    if (selectedId != null && siteRegionCode && siteLng != null && siteLat != null) {
      autoRegion.current = true;
      apply([{ code: siteRegionCode, name: siteRegionName ?? '지역 정보 불러오는 중',
        fullName: siteRegionName ?? '지역 정보 불러오는 중', level: 'EMD', at: [siteLng, siteLat] }], false, true);
    } else if (autoRegion.current) {
      autoRegion.current = false;
      apply([]);
    }
  }, [apply, selectedId, siteLng, siteLat, siteRegionCode, siteRegionName]);
  /* eslint-enable react-hooks/set-state-in-effect */

  useEffect(() => {
    map.setHandlers({ onRegionClick: (r, shift) => selectRegion(r, multi || shift), onSiteClick: chooseSite });
    map.setPadding(pad);
  }, [map, selectRegion, multi, chooseSite]);

  useEffect(() => {
    map.setRegistry(registry);
  }, [map, registry]);

  const applyLayers = (next: Layers) => {
    setLayersState(next);
    map.setLayers(next);
  };
  const setLayer = (k: 'admin' | 'relief' | 'rings') => applyLayers({ ...layers, [k]: !layers[k] });
  /** 보호지역 레이어 하나가 켜져 있는지(처음 값은 그 레이어의 '처음에 켜기') */
  const kindOn = (code: string) => layers.kinds[code] ?? registry.layers.find(l => l.code === code)?.defaultOn ?? false;
  const setKind = (code: string) => applyLayers({ ...layers, kinds: { ...layers.kinds, [code]: !kindOn(code) } });
  /** 보호지역 레이어를 모두 켜거나 끈다. 지도에는 한 번에 알려 필터를 한 번만 바꾼다(행정경계 · 고도 · 반경은 그대로) */
  const setAllKinds = (on: boolean) =>
    applyLayers({ ...layers, kinds: { ...layers.kinds, ...Object.fromEntries(registry.layers.map(l => [l.code, on])) } });

  return {
    map, layers, setLayer, mapLayers: registry.layers, kindOn, setKind, setAllKinds, hexLegend, setHexLegend,
    mapLayersLoading: registryLoad.loading, mapLayersError: registryLoad.error, retryMapLayers,
    /** 고른 지역(여러 곳이면 합친 하나) */
    region: combined(picked),
    picked, selectRegion, multi, setMulti, info, notice,
    /** 내 사업장: 목록 · 고른 사업장 · 주변 집계 */
    sites,
  };
}

export type MapState = ReturnType<typeof useMapState>;
const Ctx = createContext<MapState | null>(null);

export function MapProvider({ map, children }: { map: MapCtl; children: ReactNode }) {
  const s = useMapState(map);
  return <Ctx.Provider value={s}>{children}</Ctx.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useMapView(): MapState {
  const s = useContext(Ctx);
  if (!s) throw new Error('useMapView 는 MapProvider 안에서만 쓸 수 있어요');
  return s;
}
