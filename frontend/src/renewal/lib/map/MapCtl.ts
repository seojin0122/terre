// 지도 제어: MapLibre 지도 하나를 만들고, 화면 상태가 바뀌면 레이어 · 카메라를 바꾼다.
// React 바깥(명령형)에서 다루는 편이 지도 라이브러리와 잘 맞아서 클래스로 감쌌다.
// 레이어(기능명세 7행): 행정경계 · 고도(음영기복), 그리고 기본 데이터로 넣은 보호지역 · 사업장 반경.

import { AttributionControl, Map as MlMap, Marker, Popup, type GeoJSONSource, type MapLayerMouseEvent, type PointLike, type RasterTileSource, type VectorTileSource } from 'maplibre-gl';
import type { MapLayer, MapLayers, RegionDetail, Site } from '../api';
import { GROUP_COLOR, siteTone, TONE_NAME } from '../format';
import { circle, off } from './geo';
import { regionLabelOffset } from './labelPlacement';
import { addLayers, baseStyle, basemapTileUrl, colorOf, demSource, EMPTY, KOREA_BOUNDS, mapTileUrl, MAX_BOUNDS, SATELLITE_ATTRIBUTION,
  SATELLITE_BOUNDS } from './style';

/** 켜고 끄는 레이어. kinds 는 레이어 설정의 보호지역 레이어(코드 → 켜짐), 없으면 그 레이어의 '처음에 켜기' */
/** satellite: 일반지도 위에 위성 영상과 지명을 깐다(끄면 일반지도) */
export interface Layers { admin: boolean; relief: boolean; rings: boolean; satellite: boolean; kinds: Record<string, boolean> }
// 분석 반경(km). 서버 설정(/meta 의 analysis.radiiKm)을 받아 바꾼다
export let RADII_KM: number[] = [1, 5, 10];
export const setRadiiKm = (r: number[]) => { if (r.length) RADII_KM = r; };

export interface MapHandlers {
  /** 읍면동을 누름. additive 면 여러 곳 고르기(Shift 또는 여러 곳 고르기 켬) */
  onRegionClick?: (code: string, additive: boolean) => void;
  onSiteClick?: (id: number) => void;
  /** 위성지도 타일이 로그인 만료(401)로 거절됨. 화면이 세션을 갱신한 뒤 reloadSatellite 를 부른다 */
  onBasemapAuth?: () => void;
}

export class MapCtl {
  map: MlMap;
  private ready = false;
  private queue: (() => void)[] = [];
  private handlers: MapHandlers = {};
  private siteMks: Marker[] = [];
  /** 고른 사업장 이름표를 접었는지(사업장을 다시 그려도 유지) */
  private tagHidden = false;
  private ringMks: Marker[] = [];
  private regionMk: Marker | null = null;
  /** 지도를 눌러 지역을 고를 수 있는지. 사업장 하나를 보는 진단 화면에서는 끈다(이동 · 확대 · 레이어 · 말풍선 · 사업장 고르기는 그대로) */
  private regionPick = true;
  /** 누르기 전에 지역 이름과 단위를 보여 주는 말풍선 */
  private regionTip: Popup | null = null;
  private tipTimer = 0;
  private tipCode = '';
  private site: Site | null = null;
  /** 화면이 위치를 정했는지(기억한 위치 · 전체 지도 · 사업장). 정했으면 첫 로드의 한국 전체 맞춤이 덮어쓰지 않는다 */
  private cameraSet = false;
  /** 카메라를 옮기려는 의도가 바뀔 때마다 늘어난다(화면 맞춤 · 전체 지도 · 위치 복원 · 사용자가 직접 움직임) */
  private intent = 0;
  /** 지도가 준비되기 전에 받은 카메라 명령은 마지막 하나만 남긴다(늦게 실행된 옛 명령이 새 위치를 덮지 않게) */
  private pendingCam: (() => void) | null = null;
  /** 그 명령 뒤에 받은 패널 접기 · 펼치기 이동의 합(준비되면 맞춤이 끝난 뒤에 더한다) */
  private pendingPan = 0;
  private layers: Layers = { admin: true, relief: true, rings: true, satellite: false, kinds: {} };
  /** 반경 원을 퍼뜨린 사업장(같은 사업장을 다시 그릴 때는 퍼뜨리지 않는다) · 퍼지는 중인 애니메이션 */
  private ringFor: number | null = null;
  private ringAnim = 0;
  /** 레이어 설정의 공개 레이어(등록 순서) */
  private registry: MapLayer[] = [];
  /** 지금 그린 육각 지도(다음 그리기의 시작 높이) · 기둥 높이 바꾸는 중인 애니메이션 */
  private hexShown: GeoJSON.FeatureCollection | null = null;
  private hexAnim = 0;
  multi = false;
  setMulti(on: boolean) { this.multi = on; }
  /** 지도 출처 줄 높이 → --map-attrib-h (지도는 앱에 하나라 문서 전체에 둔다) */
  private attribObs = new ResizeObserver(([e]) =>
    document.documentElement.style.setProperty('--map-attrib-h', `${Math.ceil(e.target.getBoundingClientRect().height)}px`));

  constructor(container: HTMLElement) {
    this.map = new MlMap({
      container, style: baseStyle(), center: [127.9, 36.1], zoom: 6, maxBounds: MAX_BOUNDS,
      canvasContextAttributes: { preserveDrawingBuffer: true },
      attributionControl: false,
    });
    // 요약 패널이 오른쪽(기능명세 8행)이라 지도 출처 표시는 왼쪽 아래에 둔다.
    // OSM 타일 정책상 출처를 접는 단추 뒤에 숨기지 않고 늘 펼쳐 둔다
    this.map.addControl(new AttributionControl({ compact: false }), 'bottom-left');
    this.map.on('error', e => this.onMapError(e as unknown as { sourceId?: string; error?: { status?: number } }));
    // 출처 줄은 화면 폭에 따라 1~6줄이 된다. 높이를 CSS 변수로 알려 왼쪽 아래 범례가 그 위에 놓이게 한다
    const attrib = container.querySelector('.maplibregl-ctrl-attrib');
    if (attrib) this.attribObs.observe(attrib);
    // 사용자가 끌거나 확대하면(지도 준비 전이라도) 그 전에 보낸 화면 맞춤은 쓰지 않는다
    this.map.on('movestart', e => this.onMoveStart(e));
    this.map.on('load', () => {
      // 처음 화면: 아직 사업장 · 지역으로 옮기지 않았으면 한국 전체를 패널에 가리지 않게 맞춘다(크기가 정해진 뒤에)
      this.map.resize();
      if (!this.cameraSet && !this.site && this.map.getZoom() <= 6) {
        const narrow = innerWidth <= 980;
        this.map.fitBounds(KOREA_BOUNDS, { duration: 0,
          padding: narrow ? { top: 30, bottom: innerHeight * 0.5, left: 20, right: 20 } : { top: 90, bottom: 40, left: 40, right: 460 } });
      }
      this.onLoad();
    });
  }

  destroy() { this.attribObs.disconnect(); this.map.remove(); }

  setHandlers(h: MapHandlers) { this.handlers = h; }

  private whenReady(fn: () => void) { if (this.ready) fn(); else this.queue.push(fn); }

  private onLoad() {
    const m = this.map;
    addLayers(m);
    m.on('click', 'pa-fill', e => {
      const p = e.features?.[0]?.properties as { name: string; kind_name: string } | undefined;
      if (p) new Popup({ offset: 6, closeButton: false, maxWidth: '260px' }).setLngLat(e.lngLat)
        .setHTML(`<div class="pp"><div><b>${esc(p.name)}</b><span>${esc(p.kind_name)}</span></div></div>`).addTo(m);
    });
    // 보호지역 안을 눌러도 그 자리의 지역은 고른다(보호지역 이름 말풍선은 위에서 따로 뜬다)
    m.on('click', e => {
      this.pickRegionAt(e.point, this.multi || e.originalEvent.shiftKey);
    });
    m.on('mousemove', 'emd-fill', e => this.hoverRegion(e, 'emd-hover', 'EMD'));
    m.on('mousemove', 'sgg-fill', e => this.hoverRegion(e, 'sgg-hover', 'SGG'));
    m.on('mouseleave', 'emd-fill', () => this.clearRegionHover());
    m.on('mouseleave', 'sgg-fill', () => this.clearRegionHover());
    m.on('mouseout', () => this.clearRegionHover());
    m.on('movestart', () => this.clearRegionHover());
    const el = document.createElement('div');
    el.className = 'rg-mk';
    this.regionMk = new Marker({ element: el });
    m.on('move', () => this.placeRegionLabel());
    this.applyLayersWhenReady();
  }

  /** 사용자가 직접 움직임: 늦은 응답의 맞춤을 막고, 준비 전이면 기다리던 맞춤과 첫 한국 전체 맞춤도 취소한다 */
  private onMoveStart(e: { originalEvent?: unknown }) {
    if (!e.originalEvent) return;
    this.intent++;
    if (!this.ready) { this.cameraSet = true; this.pendingCam = null; this.pendingPan = 0; }
  }

  /** 준비 완료: 레이어를 적용하고 기다리던 명령을 실행한다. 카메라는 마지막으로 받은 명령 하나와 그 뒤의 패널 이동만 순서대로 */
  private applyLayersWhenReady() {
    this.ready = true;
    this.applyLayers();
    this.queue.splice(0).forEach(f => f());
    const cam = this.pendingCam, dx = this.pendingPan;
    this.pendingCam = null; this.pendingPan = 0;
    const pan = () => this.map.panBy([dx, 0], { duration: 450 });
    if (cam && dx) {
      // 맞춤이 끝난 뒤에 더한다(움직이는 중에 옮기면 맞춤이 중간에 멈춘다). 그사이 다른 이동이 있었으면 더하지 않는다
      const intent = this.intent;
      this.map.once('moveend', () => { if (this.intent === intent) pan(); });
    }
    cam?.();
    if (!cam && dx) pan();
  }

  /** 지역을 고를 수 있는 화면인지 정한다. 끄면 이름 말풍선과 강조선도 함께 지운다 */
  setRegionPick(on: boolean) {
    this.regionPick = on;
    if (!on && this.ready) this.clearRegionHover();
  }

  private pickRegionAt(point: PointLike, additive: boolean) {
    if (!this.layers.admin || !this.regionPick) return;
    const code = this.regionCodeAt(point);
    if (code) this.handlers.onRegionClick?.(code, additive);
  }

  /** 지역 위에 올리면: 강조선 · 포인터 커서, 잠깐 멈추면 이름과 단위 말풍선(움직이는 동안 따라온다) */
  private hoverRegion(e: MapLayerMouseEvent, hoverLayer: 'emd-hover' | 'sgg-hover', level: 'EMD' | 'SGG') {
    if (!this.layers.admin || !this.regionPick) return;
    // 사업장 표식 위에서는 그 표식의 설명만 보여 준다
    if ((e.originalEvent.target as Element | null)?.closest?.('.site-dot, .site-mk')) { this.clearRegionHover(); return; }
    const p = e.features?.[0]?.properties;
    if (!p) return;
    const m = this.map, code = String(p.code);
    m.setFilter(hoverLayer, ['==', ['get', 'code'], code]);
    m.getCanvas().style.cursor = 'pointer';
    this.regionTip ??= new Popup({ closeButton: false, closeOnClick: false, offset: 12, maxWidth: '280px', className: 'rg-tip' });
    const tip = this.regionTip;
    if (code !== this.tipCode) { this.tipCode = code; tip.setHTML(regionTipHtml(String(p.full_name), level, this.multi)); }
    tip.setLngLat(e.lngLat);
    if (!tip.isOpen() && !this.tipTimer) {
      this.tipTimer = window.setTimeout(() => { this.tipTimer = 0; if (this.tipCode) tip.addTo(m); }, TIP_DELAY_MS);
    }
  }

  private clearRegionHover() {
    const m = this.map;
    clearTimeout(this.tipTimer);
    this.tipTimer = 0;
    this.tipCode = '';
    this.regionTip?.remove();
    m.getCanvas().style.cursor = '';
    m.setFilter('emd-hover', ['==', ['get', 'code'], '']);
    m.setFilter('sgg-hover', ['==', ['get', 'code'], '']);
  }

  /** 누른 자리의 지역 코드: 가까우면 읍면동, 읍면동 타일이 없는 먼 거리에서는 시군구 */
  private regionCodeAt(point: PointLike): string | null {
    const hit = this.map.queryRenderedFeatures(point, { layers: ['emd-fill'] })[0]
      ?? this.map.queryRenderedFeatures(point, { layers: ['sgg-fill'] })[0];
    return hit ? String(hit.properties.code) : null;
  }

  private setVis(id: string, on: boolean) { if (this.map.getLayer(id)) this.map.setLayoutProperty(id, 'visibility', on ? 'visible' : 'none'); }

  setLayers(l: Layers) { this.layers = l; this.whenReady(() => this.applyLayers()); }

  /** 레이어 설정을 받아 색 · 타일 주소(레이어가 바뀌면 새 타일)를 맞춘다 */
  setRegistry(reg: MapLayers) {
    this.registry = reg.layers;
    this.whenReady(() => {
      const src = this.map.getSource('protected') as VectorTileSource | undefined;
      src?.setTiles([mapTileUrl('protected', location.origin, reg.revision)]);
      const color = colorOf(reg.layers.map(l => [l.code, l.color] as [string, string]));
      this.map.setPaintProperty('pa-fill', 'fill-color', color);
      this.map.setPaintProperty('pa-line', 'line-color', color);
      this.applyLayers();
    });
  }

  private applyLayers() {
    const L = this.layers;
    ['emd-line', 'emd-hover', 'sgg-line', 'sgg-hover', 'region-fill', 'region-line'].forEach(id => this.setVis(id, L.admin));
    // 켠 레이어만: 경계선만 점선인 레이어(국립공원 주변 3km)는 pa-3km 로 따로 그린다
    const on = this.registry.filter(l => L.kinds[l.code] ?? l.defaultOn);
    const solid = on.filter(l => !l.dashed).map(l => l.code), dashed = on.filter(l => l.dashed).map(l => l.code);
    this.map.setFilter('pa-fill', ['in', ['get', 'kind'], ['literal', solid]]);
    this.map.setFilter('pa-line', ['in', ['get', 'kind'], ['literal', solid]]);
    this.map.setFilter('pa-3km', ['in', ['get', 'kind'], ['literal', dashed]]);
    this.setVis('rings', L.rings && !!this.site);
    this.ringMks.forEach(mk => { mk.getElement().style.display = L.rings ? '' : 'none'; });
    if (L.relief) this.ensureRelief();
    this.setVis('hill', L.relief);
    if (L.satellite) this.ensureSatellite();
    this.setVis('sat', L.satellite);
    this.setVis('sat-label', L.satellite);
    if (this.regionMk) { if (L.admin && this.regionMk.getElement().textContent) this.regionMk.addTo(this.map); else this.regionMk.remove(); }
    this.placeRegionLabel();
  }

  /** 고른 사업장 점이 지역 이름표를 가리면 이름표를 사업장 오른쪽으로 비켜 둔다(줌 · 이동 때마다 다시 잰다) */
  private placeRegionLabel() {
    const mk = this.regionMk;
    if (!mk) return;
    const el = mk.getElement(), at = el.isConnected ? mk.getLngLat() : null, s = this.site;
    mk.setOffset(at ? regionLabelOffset(this.map.project(at), s ? this.map.project([s.lng, s.lat]) : null, el.offsetWidth, el.offsetHeight) : [0, 0]);
  }

  /** 고도(음영기복): 우리 서버의 Copernicus DEM 타일로 그림자만 입힌다(3D 지형은 쓰지 않음) */
  private ensureRelief() {
    if (this.map.getSource('dem-hs')) return;
    this.map.addSource('dem-hs', demSource());
    // 위성지도를 켜 두었으면 음영은 위성 영상 위, 지명 아래에 둔다
    this.map.addLayer({ id: 'hill', type: 'hillshade', source: 'dem-hs', paint: {
      'hillshade-shadow-color': '#6f7f73', 'hillshade-highlight-color': '#ffffff', 'hillshade-accent-color': '#9aa89c', 'hillshade-exaggeration': 0.16 } },
      this.map.getLayer('sat-label') ? 'sat-label' : 'pa-fill');
  }

  /** 위성 타일 한두 장이 실패해도 아래 일반지도가 그대로 보이므로 따로 알리지 않는다(로그인 만료만 화면에 넘긴다). 다른 오류는 그대로 남긴다 */
  private onMapError(e: { sourceId?: string; error?: { status?: number } }) {
    if (e.sourceId === 'sat' || e.sourceId === 'sat-label') {
      if (e.error?.status === 401) this.handlers.onBasemapAuth?.();
      return;
    }
    console.error(e.error ?? e);
  }

  /** 위성지도: 일반지도 위에 위성 영상과 지명 겹침을 깐다. 처음 켤 때만 소스를 더해, 켜기 전에는 요청하지 않는다 */
  private ensureSatellite() {
    if (this.map.getSource('sat')) return;
    const raster = (layer: 'satellite' | 'hybrid') => ({ type: 'raster' as const, tiles: [basemapTileUrl(layer)], tileSize: 256,
      minzoom: 6, maxzoom: 18, bounds: SATELLITE_BOUNDS });
    this.map.addSource('sat', { ...raster('satellite'), attribution: SATELLITE_ATTRIBUTION });
    this.map.addSource('sat-label', raster('hybrid'));
    this.map.addLayer({ id: 'sat', type: 'raster', source: 'sat' }, this.map.getLayer('hill') ? 'hill' : 'pa-fill');
    this.map.addLayer({ id: 'sat-label', type: 'raster', source: 'sat-label' }, 'pa-fill');
  }

  /** 세션을 갱신한 뒤 위성 타일을 다시 받는다(로그인 만료로 비었던 칸을 채운다) */
  reloadSatellite() {
    (this.map.getSource('sat') as RasterTileSource | undefined)?.setTiles([basemapTileUrl('satellite')]);
    (this.map.getSource('sat-label') as RasterTileSource | undefined)?.setTiles([basemapTileUrl('hybrid')]);
  }

  /**
   * 사업장 둘레 육각 지도(3D 기둥). 칸마다 properties 의 color · h(높이, m) · tip(마우스를 올리면 보일 글, 줄바꿈 \n)으로 그리고,
   * outline(멸종위기종 기록 격자 등 테두리만 그릴 다각형)은 기둥 위에 점선으로 그린다.
   * 처음 그리면 지도를 칸 범위에 맞춰 가까이 기울이고(첫 목업의 카메라) 기둥이 바닥에서 솟아오르며, 보기를 바꿔 다시 그리면
   * 지금 높이에서 새 높이로 바뀐다. null 이면 기둥을 내리고 지운 뒤 평면으로 돌린다.
   */
  showHex(fc: GeoJSON.FeatureCollection | null, padding?: { top: number; bottom: number; left: number; right: number },
    outline?: GeoJSON.FeatureCollection | null) {
    this.whenReady(() => {
      const m = this.map;
      if (!m.getSource('hex')) {
        m.addSource('hex', { type: 'geojson', data: EMPTY });
        m.addLayer({ id: 'hex-ext', type: 'fill-extrusion', source: 'hex', paint: {
          'fill-extrusion-color': ['get', 'color'], 'fill-extrusion-height': ['get', 'h'], 'fill-extrusion-base': 0,
          'fill-extrusion-opacity': 0.88 } });
        m.addSource('hex-outline', { type: 'geojson', data: EMPTY });
        m.addLayer({ id: 'hex-outline', type: 'line', source: 'hex-outline', paint: {
          'line-color': '#6d28d9', 'line-width': 2.2, 'line-dasharray': [2, 1.4], 'line-opacity': 0.9 } });
        const tip = new Popup({ closeButton: false, closeOnClick: false, offset: 10, maxWidth: '240px' });
        m.on('mousemove', 'hex-ext', e => {
          const t = e.features?.[0]?.properties?.tip;
          if (t) tip.setLngLat(e.lngLat).setHTML(esc(String(t)).replace(/\n/g, '<br>')).addTo(m);
        });
        m.on('mouseleave', 'hex-ext', () => tip.remove());
      }
      const src = m.getSource('hex') as GeoJSONSource;
      const prev = this.hexShown;
      if (!fc && !prev) return;
      const before = new Map((prev?.features ?? []).map(f => [String(f.properties?.id), Number(f.properties?.h ?? 0)]));
      // 시작 높이 h0 → 목표 높이 h. 끌 때는 지금 그려진 칸을 0 으로 내린다
      const data: GeoJSON.FeatureCollection = fc
        ? { ...fc, features: fc.features.map(f => ({ ...f, properties: { ...f.properties, h0: before.get(String(f.properties?.id)) ?? 0 } })) }
        : { ...prev!, features: prev!.features.map(f => ({ ...f, properties: { ...f.properties, h0: f.properties?.h ?? 0, h: 0 } })) };
      this.hexShown = fc;
      cancelAnimationFrame(this.hexAnim);
      src.setData(data);
      (m.getSource('hex-outline') as GeoJSONSource).setData((fc && outline) || EMPTY);
      const t0 = performance.now(), dur = fc ? 1100 : 450;
      const step = (now: number) => {
        const t = Math.min(1, (now - t0) / dur), k = 1 - Math.pow(1 - t, 3);
        m.setPaintProperty('hex-ext', 'fill-extrusion-height', ['+', ['get', 'h0'], ['*', ['-', ['get', 'h'], ['get', 'h0']], k]]);
        if (t < 1) this.hexAnim = requestAnimationFrame(step);
        else if (!fc) src.setData(EMPTY);
      };
      this.hexAnim = requestAnimationFrame(step);
      if (fc && !prev) {
        const pts = fc.features.flatMap(f => (f.geometry as GeoJSON.Polygon).coordinates[0]);
        const xs = pts.map(p => p[0]), ys = pts.map(p => p[1]);
        // 칸 범위가 다 들어오는 거리보다 조금 가까이(가장자리가 살짝 잘려도 기둥이 크게 보이게)
        const cam = m.cameraForBounds([[Math.min(...xs), Math.min(...ys)], [Math.max(...xs), Math.max(...ys)]], { padding, bearing: 24 });
        m.easeTo({ center: cam?.center, zoom: cam?.zoom == null ? undefined : cam.zoom + 0.2, pitch: 57, bearing: 24, duration: 1200 });
      } else if (!fc) m.easeTo({ pitch: 0, bearing: 0, duration: 700 });
    });
  }

  /** 고른 지역(여러 읍면동이면 합친 경계) 강조 + 지역 이름표 */
  showRegion(r: RegionDetail | null) {
    this.whenReady(() => {
      (this.map.getSource('region') as GeoJSONSource).setData(r
        ? { type: 'FeatureCollection', features: [{ type: 'Feature', properties: {}, geometry: r.geometry }] } : EMPTY);
      if (!this.regionMk) return;
      this.regionMk.getElement().textContent = r ? (r.codes.length > 1 ? r.name : r.fullName.split(' ').slice(-2).join(' ')) : '';
      if (r) this.regionMk.setLngLat(r.center as [number, number]);
      this.applyLayers();
    });
  }

  fitRegion(r: RegionDetail, padding: { top: number; bottom: number; left: number; right: number }) {
    this.cam(() => {
      const [x0, y0, x1, y1] = r.bbox;
      const cam = this.map.cameraForBounds([[x0, y0], [x1, y1]], { padding, bearing: 0 });
      if (!cam) return;
      this.map.easeTo({ center: cam.center, zoom: Math.min(cam.zoom ?? 10, 13.5), pitch: 0, bearing: 0, duration: 700 });
    });
  }

  /** 사업장 영역(그린 다각형). 없으면 지운다 */
  showBoundary(b: GeoJSON.Polygon | GeoJSON.MultiPolygon | null) {
    this.whenReady(() => {
      (this.map.getSource('site-area') as GeoJSONSource).setData(b
        ? { type: 'FeatureCollection', features: [{ type: 'Feature', properties: {}, geometry: b }] } : EMPTY);
    });
  }

  /** 사업장 표시: 고른 사업장은 크게(분석 반경 포함), 나머지는 점. 점 색은 확인 우선 그룹(진단 전은 회색) */
  setSites(sites: Site[], current: Site | null) {
    this.site = current;
    this.whenReady(() => {
      this.siteMks.forEach(mk => mk.remove());
      this.siteMks = [];
      this.ringMks.forEach(mk => mk.remove());
      this.ringMks = [];
      for (const s of sites) {
        const el = document.createElement('div');
        if (current && s.id === current.id) {
          el.className = `site-mk${this.tagHidden ? ' tag-off' : ''}`;
          el.innerHTML = `<i class="core" data-hint="눌러서 이름표 펴기 · 접기"></i><div class="tag" data-hint="눌러서 이름표 접기"><b>${esc(s.name)}</b><span>${esc(s.industryName ?? '사업장')}</span><em aria-hidden="true">×</em></div>`;
          const flip = (hide: boolean) => (ev: Event) => { ev.stopPropagation(); this.tagHidden = hide; el.classList.toggle('tag-off', hide); };
          el.querySelector('.tag')?.addEventListener('click', flip(true));
          el.querySelector('.core')?.addEventListener('click', ev => flip(!this.tagHidden)(ev));
        } else {
          const tone = siteTone(s);
          el.className = 'site-dot';
          el.style.borderColor = GROUP_COLOR[tone];
          el.dataset.hint = TONE_NAME[tone];
          el.dataset.hintTitle = s.name;
          el.addEventListener('click', ev => { ev.stopPropagation(); this.handlers.onSiteClick?.(s.id); });
        }
        this.siteMks.push(new Marker({ element: el }).setLngLat([s.lng, s.lat]).addTo(this.map));
      }
      const src = this.map.getSource('rings') as GeoJSONSource;
      cancelAnimationFrame(this.ringAnim);
      if (current) {
        const c: [number, number] = [current.lng, current.lat];
        const draw = (k: number) => src.setData({ type: 'FeatureCollection',
          features: RADII_KM.map(r => ({ type: 'Feature', properties: { r }, geometry: { type: 'LineString', coordinates: circle(c, Math.max(0.01, r * k)) } })) });
        const labels = () => RADII_KM.forEach(r => {
          const e = document.createElement('div');
          e.className = 'ring-mk';
          e.textContent = `${r} km`;
          e.style.display = this.layers.rings ? '' : 'none';
          this.ringMks.push(new Marker({ element: e, anchor: 'top' }).setLngLat(off(c, 0, -(r + 0.05))).addTo(this.map));
        });
        // 새로 고른 사업장이면 반경 원이 사업장에서 퍼져 나간다(움직임을 줄이는 설정이면 바로 그린다)
        const grow = this.ringFor !== current.id && !matchMedia('(prefers-reduced-motion: reduce)').matches;
        this.ringFor = current.id;
        if (grow) {
          const t0 = performance.now(), dur = 900;
          const step = (now: number) => {
            const t = Math.min(1, (now - t0) / dur);
            draw(1 - Math.pow(1 - t, 3));
            if (t < 1) this.ringAnim = requestAnimationFrame(step); else labels();
          };
          draw(0);
          this.ringAnim = requestAnimationFrame(step);
        } else { draw(1); labels(); }
      } else { this.ringFor = null; src.setData(EMPTY); }
      this.applyLayers();
    });
  }

  /** 사업장으로: 가장 큰 분석 반경이 다 보이게 */
  /** 지도를 가로로만 옮긴다(기울기 · 방향 · 확대는 그대로). 패널을 접고 펼 때 쓴다 */
  panX(dx: number) {
    this.intent++;
    if (this.ready) this.map.panBy([dx, 0], { duration: 450 }); else this.pendingPan += dx;
  }

  flyToSite(site: Site, padding: { top: number; bottom: number; left: number; right: number }) {
    this.cam(() => {
      const r = Math.max(...RADII_KM) + 0.6;
      const c: [number, number] = [site.lng, site.lat];
      const sw = off(c, -r, -r), ne = off(c, r, r);
      const cam = this.map.cameraForBounds([sw, ne], { padding, bearing: 0 });
      // 사업장으로 갈 때는 지도를 조금 기울여 산과 물길(고도 음영)이 보이게 한다
      this.map.easeTo({ center: cam?.center ?? c, zoom: Math.min((cam?.zoom ?? 11.5) - 0.1, 13.5), pitch: 38, bearing: -8, duration: 1100 });
    });
  }

  /** 서비스의 전체 지도(한국 전체). 고른 고객사 · 사업장 · 진단은 그대로 두고 위치만 바꾼다 */
  overview(padding?: { top: number; bottom: number; left: number; right: number }, animate = false) {
    this.cam(() => this.map.fitBounds(KOREA_BOUNDS, { padding: padding ?? 40, pitch: 0, bearing: 0, duration: animate ? 700 : 0 }));
  }

  /** 카메라 명령: 지도가 준비됐으면 바로, 아니면 마지막 명령으로 남긴다 */
  private cam(fn: () => void) {
    this.cameraSet = true;
    this.intent++;
    if (this.ready) fn(); else { this.pendingCam = fn; this.pendingPan = 0; }
  }

  /** 늦게 도착한 응답이 카메라를 옮겨도 되는지 볼 때 쓴다(요청할 때 값과 같으면 그사이 다른 이동이 없었다) */
  cameraIntent() { return this.intent; }

  /** 지금 위치 · 확대 · 기울기(화면별로 기억해 두었다가 돌아오면 되돌린다) */
  camera() {
    const c = this.map.getCenter();
    return { center: [c.lng, c.lat] as [number, number], zoom: this.map.getZoom(), pitch: this.map.getPitch(), bearing: this.map.getBearing() };
  }

  restoreCamera(c: { center: [number, number]; zoom: number; pitch: number; bearing: number }) {
    this.cam(() => this.map.jumpTo({ center: c.center, zoom: c.zoom, pitch: c.pitch, bearing: c.bearing }));
  }

  /** 지도가 멈출 때마다(사용자 이동 · 화면 맞춤 모두) 부른다. 돌려준 함수로 해제한다 */
  onMoveEnd(fn: () => void) {
    this.map.on('moveend', fn);
    return () => { this.map.off('moveend', fn); };
  }
}

/** 멈춘 뒤 말풍선을 띄우기까지(지나가는 동안 깜빡이지 않게) */
const TIP_DELAY_MS = 250;

/** 말풍선 내용: 눌렀을 때 고르게 될 이름과 단위. 여러 곳 고르기는 읍면동만이라 시군구에서는 확대를 알린다 */
export function regionTipHtml(fullName: string, level: 'EMD' | 'SGG', multi = false) {
  const hint = level === 'EMD' ? '읍면동 · 눌러서 보기' : multi ? '시군구 · 확대하면 읍면동을 고를 수 있음' : '시군구 · 눌러서 보기';
  return `<b>${esc(fullName.split(' ').slice(-2).join(' '))}</b><span>${hint}</span>`;
}

export function esc(s: string | null | undefined) {
  return String(s ?? '').replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!);
}
