// 지도(현황) 화면의 상태와 동작: 지역 검색 · 고르기(여러 읍면동 함께), 레이어, 사업장 고르기 · 주변 집계.
// 고른 사업장은 주소(?site=)에 남겨 진단 · 액션 · 보고서 메뉴로 옮겨 가도 그대로 쓴다.

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router';
import { api, getMeta, type MapLayers, type RegionDetail, type Site, type SiteDetail, type SiteNearby, type SpeciesCard } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useUI } from '../lib/ui';
import { type Layers, type MapCtl, setRadiiKm } from '../lib/map';
import { clearJourney } from '../lib/journey';
import { useLoad } from '../lib/useLoad';
import { setAllProtectedLayers } from './mapLayerState';
import { canLoadSatellite } from './satellite';
import { MAP_LAYER_TEXT } from '../copy/map';
import { isSingleSiteRegion, nextRegionPick, REGION_SELECT_LIMIT } from './regionSelection';
import { isPanelFolded } from './panelFold';
import { customerSites } from '../lib/customerContext';
import { useLeaveGuard } from '../components/LeaveGuard';

let panelWide = false;
export interface HexLegend { title: string; rows: { label: string; color?: string; dashed?: boolean }[] }
/** 좁은 화면 기준(아래쪽 카드로 바뀌고 접기가 없다) */
export const NARROW = 980;
/** 진단 · 액션 · 보고서 단계는 패널이 넓다(지도 맞춤에 쓴다) */
export const setPanelWide = (wide: boolean) => { panelWide = wide; };

/** 지도에서 패널에 가리지 않게 비워 둘 자리 */
export const pad = () => {
  const el = document.getElementById('panel');
  // 접힌 패널은 지도를 가리지 않는다. 좁은 화면에서는 접기가 없어 패널이 그대로 보인다
  const folded = innerWidth > NARROW && isPanelFolded();
  const panel = el && !folded ? el.getBoundingClientRect() : undefined;
  const map = document.getElementById('map')?.getBoundingClientRect();
  return innerWidth <= NARROW
    ? { top: 30, bottom: Math.min((panel?.height ?? 0) + 20, Math.max(20, (map?.height ?? innerHeight) - 160)), left: 24, right: 24 }
    : { top: 40, bottom: 40, left: 40, right: folded ? 40 : panel ? panel.width + 40 : panelWide ? 610 : 450 };
};

function useMapState(map: MapCtl | null) {
  const { me } = useAuth();
  const role = me?.role;
  const ui = useUI();
  const leaveGuard = useLeaveGuard();
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  const [sp, setSp] = useSearchParams();
  const [layers, setLayersState] = useState<Layers>({ admin: true, relief: true, rings: true, satellite: false, kinds: {} });
  // 지도 본체는 화면을 나가도 재사용한다. 새 화면의 버튼 상태를 준비된 지도에도 바로 반영한다.
  useEffect(() => { map?.setLayers(layers); }, [map, layers]);
  // 보호지역 레이어 목록은 관리자 레이어 설정(공개 레이어, 등록 순서)에서 받는다
  const registryLoad = useLoad(() => api.get<MapLayers>('/layers'));
  const registry = registryLoad.error ? null : registryLoad.data;
  const [allSites, setSites] = useState<Site[]>([]);
  const org = sp.get('org');
  const sites = useMemo(() => customerSites(allSites, role, org), [allSites, role, org]);
  const [sitesLoad, setSitesLoad] = useState<'loading' | 'ok' | 'failed'>('loading');
  const sitesLoaded = useRef(false);
  const [region, setRegion] = useState<RegionDetail | null>(null);
  const [species, setSpecies] = useState<SpeciesCard[]>([]);
  const [speciesFailed, setSpeciesFailed] = useState(false);
  const [regionBusy, setRegionBusy] = useState(false);
  const [regionFailed, setRegionFailed] = useState<{ codes: string[]; fit: boolean } | null>(null);
  const regionSeq = useRef(0);
  const selectedCodes = useRef<string[]>([]);
  const [multi, setMultiState] = useState(false);
  const [detail, setDetail] = useState<SiteDetail | null>(null);
  const [nearby, setNearby] = useState<SiteNearby | null>(null);
  const [nearbyFailedFor, setNearbyFailedFor] = useState<number | null>(null);
  const [nearbyTry, setNearbyTry] = useState(0);
  const [hexLegend, setHexLegend] = useState<HexLegend | null>(null);
  const siteId = Number(sp.get('site')) || null;
  const site = useMemo(() => sites.find(s => s.id === siteId) ?? null, [sites, siteId]);
  const fail = ui.fail;

  /** 지역 요약 불러오기: 한 곳은 /regions/{code}, 여러 읍면동은 /regions/summary?codes= */
  const loadRegion = useCallback(async (codes: string[], fit: boolean) => {
    const changed = selectedCodes.current.length !== codes.length || selectedCodes.current.some((code, i) => code !== codes[i]);
    // 응답 전에 또 눌러도 앞서 고른 곳이 빠지지 않게 선택 목록을 먼저 바꾼다. 조회가 실패해도 그대로 둔다
    selectedCodes.current = [...codes];
    // 나중에 고른 지역이 먼저 도착해도, 앞선 요청의 늦은 응답이 덮어쓰지 않게 마지막 요청만 받는다
    const n = ++regionSeq.current;
    setRegionFailed(null);
    if (!codes.length) { setRegionBusy(false); setRegion(null); setSpecies([]); setSpeciesFailed(false); map?.showRegion(null); return; }
    // 다른 범위를 기다리는 동안 이전 합산 요약·종 카드·지도 강조를 새 사업장 정보처럼 보여 주지 않는다.
    if (changed) { setRegion(null); setSpecies([]); setSpeciesFailed(false); map?.showRegion(null); }
    setRegionBusy(true);
    // 응답을 기다리는 동안 전체 지도 · 화면 전환 · 사업장 보기 · 직접 이동이 있었으면 늦은 응답으로 지도를 옮기지 않는다
    const intent = map?.cameraIntent();
    try {
      const q = codes.join(',');
      // 보호종만 실패해도 지역 요약은 보여 준다
      const [r, cards] = await Promise.all([
        api.get<RegionDetail>(codes.length > 1 ? `/regions/summary?codes=${q}` : `/regions/${codes[0]}`),
        api.get<SpeciesCard[]>(`/regions/species?codes=${q}`).catch(() => null),
      ]);
      if (n !== regionSeq.current) return;
      setRegion(r);
      setSpecies(cards ?? []);
      setSpeciesFailed(cards == null);
      map?.showRegion(r);
      if (fit && map?.cameraIntent() === intent) map?.fitRegion(r, pad());
    } catch {
      if (n === regionSeq.current) setRegionFailed({ codes, fit });
    } finally {
      if (n === regionSeq.current) setRegionBusy(false);
    }
  }, [map]);

  /**
   * 지역 고르기. additive(여러 곳 고르기 켬 · Shift 누름)이고 지금 고른 곳이 읍면동이면 그 읍면동을 더하거나 뺀다.
   * 여러 곳은 읍면동끼리만 함께 고를 수 있다(시군구를 고르면 한 곳만).
   */
  const selectRegion = useCallback((code: string, additive = false) => {
    const pick = nextRegionPick(selectedCodes.current, code, additive);
    // 멀리서 누르면 시군구가 온다. 여러 곳 고르기는 읍면동끼리만이라 지금 고른 곳을 지우지 않고 안내한다
    if (pick.kind === 'needEmd') return ui.toast('여러 곳 선택은 읍면동 단위입니다. 지도를 확대한 뒤 읍면동을 선택하세요.');
    if (pick.kind === 'limit') return ui.toast(`읍면동은 한 번에 ${REGION_SELECT_LIMIT}곳까지 선택할 수 있습니다.`);
    // 지역을 고르면 지역 정보만 바꾼다. 작업 중인 사업장 선택은 그대로 두고, 패널은 고른 지역 요약을 보인다
    // (사업장이 있는 읍면동 하나만 고르면 사업장 카드 안에 그 지역 요약이 붙는다)
    loadRegion(pick.codes, !pick.add);
  }, [loadRegion, ui]);

  const reloadSites = useCallback(async () => {
    if (!sitesLoaded.current) setSitesLoad('loading');
    try {
      const list = await api.get<Site[]>('/sites');
      sitesLoaded.current = true;
      setSites(list);
      setSitesLoad('ok');
      return customerSites(list, role, org);
    } catch (e) {
      // 못 받은 것을 '사업장 없음'으로 보이지 않는다. 받아 둔 목록이 있으면 그대로 둔다
      if (sitesLoaded.current) fail(e); else setSitesLoad('failed');
      return undefined;
    }
  }, [fail, role, org]);

  // 주소를 직접 바꿔도 다른 기업의 사업장·진단을 선택한 기업의 화면에 가져오지 않는다.
  useEffect(() => {
    if (me?.role !== 'ADMIN' || sitesLoad !== 'ok' || !siteId || site) return;
    setSp(params => {
      if (params.get('site') !== String(siteId)) return params;
      const next = new URLSearchParams(params);
      clearJourney(next); next.delete('site'); next.delete('scopeSite');
      return next;
    }, { replace: true });
  }, [me?.role, sitesLoad, siteId, site, setSp]);

  // 처음 들어올 때: 분석 반경 · 사업장 목록. 지도 위치는 화면별 기억(CameraSync)이 정한다
  useEffect(() => {
    if (!me || !map) return;
    (async () => {
      const meta = await getMeta().catch(() => null);
      if (meta) setRadiiKm(meta.analysis.radiiKm);
      await reloadSites();
    })().catch(fail);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [me?.id, map]);

  // 고른 사업장이 바뀌면: 지도 표시 · 영역 · 주변 집계(8 · 10행) · 그 사업장의 읍면동 요약.
  // 지도 위치는 여기서 옮기지 않는다(지도 메뉴는 기억한 위치, 진단은 사업장 맞춤: CameraSync)
  useEffect(() => {
    if (!map) return;
    map.setSites(sites, site);
    if (!site) map.showBoundary(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [map, sites, site?.id]);

  // 다른 사업장의 집계를 새 결과가 올 때까지 남겨 두지 않는다(같은 사업장을 다시 받을 때는 그대로 둔다)
  const regionSite = useRef<number | null>(null);
  useEffect(() => {
    if (!map || !site) { regionSite.current = null; return; }
    // 사업장이 바뀔 때만 그 사업장의 읍면동을 고른다. 목록을 다시 받아도 사용자가 고른 다른 지역을 되돌리지 않는다
    if (regionSite.current !== site.id) {
      regionSite.current = site.id;
      if (site.regionCode && !isSingleSiteRegion(selectedCodes.current, site.regionCode)) loadRegion([site.regionCode], false);
      else if (!site.regionCode && selectedCodes.current.length) loadRegion([], false);
    }
    let cancel = false;
    (async () => {
      const [d, n] = await Promise.all([api.get<SiteDetail>(`/sites/${site.id}`), api.get<SiteNearby>(`/sites/${site.id}/nearby`)]);
      if (cancel) return;
      setDetail(d);
      setNearby(n);
      setNearbyFailedFor(null);
      map.showBoundary(d.boundary ?? null);
    })().catch(e => { if (!cancel) { setNearbyFailedFor(site.id); fail(e); } });
    return () => { cancel = true; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [map, sites, site?.id, nearbyTry]);

  // 사용자가 직접 고른 사업장(목록 · 지도 표시 · 등록 직후). 지도 메뉴는 이때만 그 사업장으로 옮긴다
  const explicitPick = useRef<number | null>(null);
  const takeExplicitPick = useCallback((id: number) => {
    const hit = explicitPick.current === id;
    explicitPick.current = null;
    return hit;
  }, []);
  const doChooseSite = useCallback((id: number | null, list: Site[]) => {
    explicitPick.current = id;
    const selected = list.find(s => s.id === id);
    // 같은 사업장을 다시 골라도 남아 있는 합산 범위를 단독 지역으로 바꾼다.
    if (selected && !isSingleSiteRegion(selectedCodes.current, selected.regionCode)) loadRegion(selected.regionCode ? [selected.regionCode] : [], false);
    setSp(p => {
      if (id == null || p.get('site') !== String(id)) clearJourney(p);
      if (id == null) { p.delete('site'); return p; }
      p.set('site', String(id));
      const s = list.find(x => x.id === id);
      if (s) {
        // 보고서 범위는 그 기업 안에서만 뜻이 있다
        if (p.get('org') !== String(s.orgId)) p.delete('scopeSite');
        p.set('org', String(s.orgId));
      }
      return p;
    });
  }, [setSp, loadRegion]);
  /** 사업장 바꾸기. 저장하지 않은 입력이 있으면 먼저 묻는다 */
  const chooseSite = useCallback((id: number | null, list: Site[] = sites) => {
    if (id != null && id === siteId) return doChooseSite(id, list);
    leaveGuard(() => doChooseSite(id, list));
  }, [sites, siteId, doChooseSite, leaveGuard]);
  /** 선택한 사업장 보기: 지도를 그 사업장으로 옮기고, 다른 지역을 보고 있었으면 사업장 카드로 돌아온다 */
  const focusSite = useCallback(() => {
    if (!site) return;
    if (site.regionCode && !isSingleSiteRegion(selectedCodes.current, site.regionCode)) loadRegion([site.regionCode], false);
    else if (!site.regionCode && selectedCodes.current.length) loadRegion([], false);
    map?.flyToSite(site, pad());
  }, [site, map, loadRegion]);
  /** 사업장을 고른 채 다른 지역을 보고 있는지(지역 클릭 · 검색). 이때 패널은 지역 요약 + 작업 중 사업장 표시 */
  const regionFocus = !!site && !!region && !(region.codes.length === 1 && region.codes[0] === site.regionCode);

  const selectRegisteredSite = (saved: Site, select = true) => {
    if (!mounted.current) return;
    setSites(current => current.some(s => s.id === saved.id)
      ? current.map(s => s.id === saved.id ? saved : s)
      : [...current, saved]);
    if (select) doChooseSite(saved.id, [saved]);
  };

  // 위성 타일이 로그인 만료로 거절되면 세션을 한 번 갱신하고 다시 받는다(짧은 시간에 여러 장이 실패해도 한 번만)
  const basemapAuthAt = useRef(0);
  useEffect(() => {
    map?.setHandlers({ onRegionClick: (c, add) => selectRegion(c, add), onSiteClick: id => chooseSite(id),
      onBasemapAuth: () => {
        if (Date.now() - basemapAuthAt.current < 10_000) return;
        basemapAuthAt.current = Date.now();
        api.get('/me').then(() => map.reloadSatellite(), () => undefined);
      } });
  }, [map, selectRegion, chooseSite]);

  useEffect(() => {
    if (map && !registryLoad.loading) map.setRegistry(registry ?? { revision: '', layers: [] });
  }, [map, registry, registryLoad.loading]);
  const setLayer = (k: 'admin' | 'relief' | 'rings') => setLayersState(l => ({ ...l, [k]: !l[k] }));
  /** 위성지도 켜고 끄기. 처음 켤 때 타일 하나를 받아 보고, 못 받으면 알리고 일반지도에 머문다(인증키가 없거나 제공처가 응답하지 않을 때) */
  const satelliteChecked = useRef(false);
  const [satelliteBusy, setSatelliteBusy] = useState(false);
  const setSatellite = async (on: boolean) => {
    if (on && !satelliteChecked.current) {
      setSatelliteBusy(true);
      const ok = await canLoadSatellite(() => api.get('/me'));
      if (!mounted.current) return;
      setSatelliteBusy(false);
      if (!ok) { ui.toast(MAP_LAYER_TEXT.satelliteFailed); return; }
      satelliteChecked.current = true;
    }
    if (mounted.current) setLayersState(l => ({ ...l, satellite: on }));
  };
  /** 보호지역 레이어 하나 켜고 끄기(처음 값은 그 레이어의 '처음에 켜기') */
  const kindOn = (code: string) => layers.kinds[code] ?? registry?.layers.find(x => x.code === code)?.defaultOn ?? false;
  const setKind = (code: string) => setLayersState(l => {
    return { ...l, kinds: { ...l.kinds, [code]: !kindOn(code) } };
  });
  const setAllKinds = (on: boolean) => {
    if (registryLoad.loading || registryLoad.error || !registry?.layers.length) return;
    const n = setAllProtectedLayers(layers, registry.layers.map(l => l.code), on);
    setLayersState(n);
  };
  const setMulti = (on: boolean) => { setMultiState(on); map?.setMulti(on); };

  return { me, ui, map, layers, setLayer, setSatellite, satelliteBusy, mapLayers: registry?.layers ?? [], kindOn, setKind, setAllKinds,
    mapLayersLoading: registryLoad.loading, mapLayersError: registryLoad.error, retryMapLayers: registryLoad.reload,
    sites, sitesLoad, site, regionFocus, focusSite, takeExplicitPick, detail: detail?.id === site?.id ? detail : null, nearby: nearby?.siteId === site?.id ? nearby : null,
    nearbyFailed: nearbyFailedFor != null && nearbyFailedFor === site?.id, retryNearby: () => { setNearbyFailedFor(null); setNearbyTry(n => n + 1); }, chooseSite, selectRegisteredSite, reloadSites, region, species, speciesFailed, regionBusy,
    regionFailed: !!regionFailed, retryRegion: () => { const t = regionFailed ?? (region ? { codes: region.codes, fit: false } : null); if (t) loadRegion(t.codes, t.fit); }, selectRegion, multi, setMulti, hexLegend, setHexLegend };
}

export type MapState = ReturnType<typeof useMapState>;
const Ctx = createContext<MapState | null>(null);

export function MapProvider({ map, children }: { map: MapCtl | null; children: ReactNode }) {
  const s = useMapState(map);
  return <Ctx.Provider value={s}>{children}</Ctx.Provider>;
}

export function useMapView() {
  const s = useContext(Ctx);
  if (!s) throw new Error('MapProvider 안에서만 쓸 수 있습니다');
  return s;
}

export const useOptionalMapView = () => useContext(Ctx);
