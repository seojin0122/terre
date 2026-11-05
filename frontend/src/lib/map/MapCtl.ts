// 지도 제어: MapLibre 지도 하나를 만들고, 화면 상태가 바뀌면 레이어 · 카메라를 바꾼다.
// React 바깥(명령형)에서 다루는 편이 지도 라이브러리와 잘 맞아서 클래스로 감쌌다.
// 레이어(기능명세 7행): 행정경계 · 고도(음영기복) · 보호지역(관리자 레이어 설정의 공개 레이어) · 사업장 반경.
// 사업장(9 · 8 · 10행): 등록한 사업장 점, 고른 사업장의 영역과 분석 반경 원.

import { AttributionControl, Map as MlMap, Marker, Popup, type GeoJSONSource, type VectorTileSource } from 'maplibre-gl';
import type { Area, BBox, MapLayers, RegionLevel, Site } from '../api';
import type { FeatureCollection, Polygon } from 'geojson';
import { circle, off, type LngLat } from './geo';
import { addSiteLayers, addTileLayers, baseStyle, colorOf, demSource, KOREA_BOUNDS, MAX_BOUNDS } from './style';

/** 켜고 끄는 레이어. kinds 는 보호지역 레이어(코드 → 켜짐), 없으면 그 레이어의 '처음에 켜기'. rings 는 사업장 반경 원 */
export interface Layers {
  admin: boolean;
  relief: boolean;
  rings: boolean;
  kinds: Record<string, boolean>;
}

/** 지도에 찍는 사업장 */
export type SitePin = Pick<Site, 'id' | 'name' | 'lat' | 'lng' | 'industryName' | 'locationLevel' | 'priorityFirst' | 'priorityCheck'>;

/** 지도에서 고른 지역. bbox 가 있으면 그 범위로 옮긴다([서, 남, 동, 북]) */
export interface PickedRegion {
  code: string;
  name: string;
  fullName: string;
  level: RegionLevel;
  /** 여러 읍면동을 함께 고르면 그 코드 모두(code 는 첫 곳) */
  codes?: string[];
  bbox?: BBox;
  /** 이름표 위치. 없으면 bbox 가운데 */
  at?: [number, number];
}

export interface Padding {
  top: number;
  bottom: number;
  left: number;
  right: number;
}

export interface MapHandlers {
  /** 읍면동을 누름. shift 는 Shift 를 누른 채 눌렀는지(여러 곳 고르기) */
  onRegionClick?: (r: PickedRegion, shift: boolean) => void;
  /** 고르지 않은 사업장 점을 누름 */
  onSiteClick?: (id: number) => void;
}

export class MapCtl {
  map: MlMap;
  private ready = false;
  private queue: (() => void)[] = [];
  private handlers: MapHandlers = {};
  private layers: Layers = { admin: true, relief: false, rings: true, kinds: {} };
  private registry: MapLayers = { revision: '', layers: [] };
  private regionMk: Marker | null = null;
  private siteMks: Marker[] = [];
  private ringMks: Marker[] = [];
  private moved = false;
  private tagHidden = false;
  private hexShown: FeatureCollection | null = null;
  private hexAnimation = 0;
  private hexVersion = 0;
  private hexTip: Popup | null = null;
  /** 지도에서 패널 · 검색줄에 가리지 않게 비워 둘 자리(화면이 알려 준다) */
  private padding: () => Padding = () => ({ top: 90, bottom: 40, left: 40, right: 460 });

  /** withTiles 가 false 면(가짜 API 로 개발할 때) 서버 타일 레이어를 만들지 않는다 */
  constructor(container: HTMLElement, private readonly withTiles: boolean) {
    this.map = new MlMap({
      container, style: baseStyle(withTiles), center: [127.9, 36.1], zoom: 6, maxBounds: MAX_BOUNDS, attributionControl: false,
      // Shift 를 누른 채 누르기는 여러 읍면동 고르기로 쓴다. 켜 두면 MapLibre 가 상자 확대(Shift 드래그)로 보고 click 을 막는다
      boxZoom: false,
    });
    // 요약 패널이 오른쪽(기능명세 8행)이라 지도 출처 표시는 왼쪽 아래에 둔다
    this.map.addControl(new AttributionControl({ compact: true }), 'bottom-left');
    this.map.on('load', () => {
      // 처음 화면: 아직 지역으로 옮기지 않았으면 한국 전체를 패널에 가리지 않게 맞춘다(크기가 정해진 뒤에)
      this.map.resize();
      if (!this.moved) this.map.fitBounds(KOREA_BOUNDS, { duration: 0, padding: this.padding() });
      this.onLoad();
    });
  }

  destroy() {
    this.hexVersion++;
    cancelAnimationFrame(this.hexAnimation);
    this.hexTip?.remove();
    this.map.remove();
  }

  /** 거리 기둥과 고정 종 격자. 끄면 평면으로 돌아가며 기본 지도 레이어는 보존한다. */
  showHex(features: FeatureCollection | null, padding?: Padding, outline?: FeatureCollection | null) {
    const version = ++this.hexVersion;
    this.whenReady(() => {
      if (version !== this.hexVersion) return;
      const m = this.map;
      const previous = this.hexShown;
      const next = features?.features.length ? features : null;
      if (!next && !previous) {
        // 끄는 애니메이션 중 이탈·사업장 변경으로 정리가 반복되면 남은 소스도 즉시 비운다.
        cancelAnimationFrame(this.hexAnimation);
        this.hexAnimation = 0;
        this.hexTip?.remove();
        const source = m.getSource('hex') as GeoJSONSource | undefined;
        source?.setData({ type: 'FeatureCollection', features: [] });
        (m.getSource('hex-outline') as GeoJSONSource | undefined)?.setData({ type: 'FeatureCollection', features: [] });
        if (source) {
          m.setPaintProperty('hex-ext', 'fill-extrusion-height', 0);
          m.easeTo({ pitch: 0, bearing: 0, duration: 0 });
        }
        return;
      }
      this.hexTip?.remove();
      if (!m.getSource('hex')) {
        m.addSource('hex', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        m.addLayer({ id: 'hex-ext', type: 'fill-extrusion', source: 'hex', paint: {
          'fill-extrusion-color': ['get', 'color'], 'fill-extrusion-height': ['get', 'h'],
          'fill-extrusion-base': 0, 'fill-extrusion-opacity': 0.88,
        } });
        m.addSource('hex-outline', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
        m.addLayer({ id: 'hex-outline', type: 'line', source: 'hex-outline', paint: {
          'line-color': '#6d28d9', 'line-width': 2.2, 'line-dasharray': [2, 1.4], 'line-opacity': 0.9,
        } });
        const tip = new Popup({ closeButton: false, closeOnClick: false, offset: 10, maxWidth: '240px' });
        this.hexTip = tip;
        m.on('mousemove', 'hex-ext', e => {
          const text = e.features?.[0]?.properties?.tip;
          if (text && this.hexShown) tip.setLngLat(e.lngLat).setHTML(esc(String(text)).replace(/\n/g, '<br>')).addTo(m);
        });
        m.on('mouseleave', 'hex-ext', () => tip.remove());
      }
      const before = new Map((previous?.features ?? []).map(f => [String(f.properties?.id), Number(f.properties?.h ?? 0)]));
      const data: FeatureCollection = next
        ? { ...next, features: next.features.map(f => ({ ...f, properties: { ...f.properties, h0: before.get(String(f.properties?.id)) ?? 0 } })) }
        : { ...previous!, features: previous!.features.map(f => ({ ...f, properties: { ...f.properties, h0: f.properties?.h ?? 0, h: 0 } })) };
      this.hexShown = next;
      cancelAnimationFrame(this.hexAnimation);
      const source = m.getSource('hex') as GeoJSONSource;
      source.setData(data);
      (m.getSource('hex-outline') as GeoJSONSource).setData((next && outline) || { type: 'FeatureCollection', features: [] });
      m.setPaintProperty('hex-ext', 'fill-extrusion-height', ['get', 'h0']);
      const start = performance.now(), duration = next ? 1100 : 450;
      const animate = (now: number) => {
        if (version !== this.hexVersion) return;
        const t = Math.min(1, (now - start) / duration), eased = 1 - Math.pow(1 - t, 3);
        m.setPaintProperty('hex-ext', 'fill-extrusion-height', ['+', ['get', 'h0'], ['*', ['-', ['get', 'h'], ['get', 'h0']], eased]]);
        if (t < 1) this.hexAnimation = requestAnimationFrame(animate);
        else if (!next) source.setData({ type: 'FeatureCollection', features: [] });
      };
      this.hexAnimation = requestAnimationFrame(animate);
      if (next && !previous) {
        const pts = next.features.flatMap(f => (f.geometry as Polygon).coordinates[0]);
        const xs = pts.map(p => p[0]), ys = pts.map(p => p[1]);
        const camera = m.cameraForBounds([[Math.min(...xs), Math.min(...ys)], [Math.max(...xs), Math.max(...ys)]], { padding, bearing: 24 });
        m.easeTo({ center: camera?.center, zoom: camera?.zoom === undefined ? undefined : camera.zoom + 0.2, pitch: 57, bearing: 24, duration: 1200 });
      } else if (!next) m.easeTo({ pitch: 0, bearing: 0, duration: 700 });
    });
  }

  setHandlers(h: MapHandlers) {
    this.handlers = h;
  }

  /** 처음 화면(한국 전체)을 맞출 때 비워 둘 자리를 알려 준다 */
  setPadding(fn: () => Padding) {
    this.padding = fn;
  }

  private whenReady(fn: () => void) {
    if (this.ready) fn();
    else this.queue.push(fn);
  }

  private onLoad() {
    const m = this.map;
    if (this.withTiles) {
      addTileLayers(m);
      m.on('click', 'pa-fill', e => {
        const p = e.features?.[0]?.properties as { name: string; kind_name: string } | undefined;
        if (p) new Popup({ offset: 6, closeButton: false, maxWidth: '260px' }).setLngLat(e.lngLat)
          .setHTML(`<div class="map-pop"><b>${esc(p.name)}</b><span>${esc(p.kind_name)}</span></div>`).addTo(m);
      });
      // 보호지역 안을 눌러도 그 자리의 읍면동은 고른다(보호지역 이름 말풍선은 위에서 따로 뜬다)
      m.on('click', e => {
        if (!this.layers.admin) return;
        const f = m.queryRenderedFeatures(e.point, { layers: ['emd-fill'] })[0];
        if (!f) return;
        const p = f.properties as { code: string; name: string; full_name: string };
        this.handlers.onRegionClick?.(
          { code: String(p.code), name: p.name, fullName: p.full_name, level: 'EMD', at: [e.lngLat.lng, e.lngLat.lat] }, e.originalEvent.shiftKey);
      });
      m.on('mousemove', 'emd-fill', e => {
        if (this.layers.admin) m.setFilter('emd-hover', ['==', ['get', 'code'], String(e.features?.[0]?.properties.code ?? '')]);
      });
      m.on('mouseleave', 'emd-fill', () => m.setFilter('emd-hover', ['==', ['get', 'code'], '']));
    }
    addSiteLayers(m);
    const el = document.createElement('div');
    el.className = 'rg-mk';
    this.regionMk = new Marker({ element: el });
    this.ready = true;
    this.applyLayers();
    this.queue.splice(0).forEach(f => f());
  }

  private setVis(id: string, on: boolean) {
    if (this.map.getLayer(id)) this.map.setLayoutProperty(id, 'visibility', on ? 'visible' : 'none');
  }

  setLayers(l: Layers) {
    this.layers = l;
    this.whenReady(() => this.applyLayers());
  }

  /** 레이어 설정을 받아 색 · 타일 주소(설정이 바뀌면 새 타일)를 맞춘다 */
  setRegistry(reg: MapLayers) {
    this.registry = reg;
    this.whenReady(() => {
      if (!this.withTiles) return;
      (this.map.getSource('protected') as VectorTileSource | undefined)
        ?.setTiles([`${location.origin}/api/v1/tiles/protected/{z}/{x}/{y}.mvt?v=${encodeURIComponent(reg.revision)}`]);
      const color = colorOf(reg.layers.map(l => [l.code, l.color] as [string, string]));
      this.map.setPaintProperty('pa-fill', 'fill-color', color);
      this.map.setPaintProperty('pa-line', 'line-color', color);
      this.map.setPaintProperty('pa-3km', 'line-color', color);
      this.applyLayers();
    });
  }

  private applyLayers() {
    const L = this.layers;
    ['emd-line', 'emd-hover', 'sgg-line', 'sel-sgg', 'sel-emd', 'sel-sgg-fill', 'sel-emd-fill'].forEach(id => this.setVis(id, L.admin));
    // 켠 레이어만. 경계선만 점선인 레이어(국립공원 주변 3km)는 pa-3km 로 따로 그린다
    const reg = this.registry.layers;
    // 레이어 설정을 받기 전(또는 못 받으면)에는 보호지역을 그리지 않는다. 토글 · 범례 없이 그림만 보이지 않게
    ['pa-fill', 'pa-line', 'pa-3km'].forEach(id => this.setVis(id, reg.length > 0));
    if (reg.length && this.map.getLayer('pa-fill')) {
      const on = reg.filter(l => L.kinds[l.code] ?? l.defaultOn);
      const solid = on.filter(l => !l.dashed).map(l => l.code);
      const dashed = on.filter(l => l.dashed).map(l => l.code);
      this.map.setFilter('pa-fill', ['in', ['get', 'kind'], ['literal', solid]]);
      this.map.setFilter('pa-line', ['in', ['get', 'kind'], ['literal', solid]]);
      this.map.setFilter('pa-3km', ['in', ['get', 'kind'], ['literal', dashed]]);
    }
    if (L.relief) this.ensureRelief();
    this.setVis('hill', L.relief);
    this.setVis('rings', L.rings);
    this.ringMks.forEach(mk => (mk.getElement().style.display = L.rings ? '' : 'none'));
    if (this.regionMk) {
      if (L.admin && this.regionMk.getElement().textContent) this.regionMk.addTo(this.map);
      else this.regionMk.remove();
    }
  }

  /** 고도(음영기복): 서버의 Copernicus DEM 타일로 그림자만 입힌다(3D 지형은 쓰지 않음) */
  private ensureRelief() {
    if (!this.withTiles || this.map.getSource('dem-hs')) return;
    this.map.addSource('dem-hs', demSource());
    this.map.addLayer({
      id: 'hill', type: 'hillshade', source: 'dem-hs',
      paint: { 'hillshade-shadow-color': '#6b7480', 'hillshade-highlight-color': '#ffffff', 'hillshade-accent-color': '#aab3be', 'hillshade-exaggeration': 0.8 },
    }, this.map.getLayer('pa-fill') ? 'pa-fill' : undefined);
  }

  /** 고른 지역 강조 + 이름표(여러 읍면동이면 모두 강조). bbox 가 있으면 패널에 가리지 않게 그 범위로 옮긴다. null 이면 지운다 */
  showRegion(r: PickedRegion | null, padding?: Padding) {
    if (r?.bbox) this.moved = true;
    this.whenReady(() => {
      if (this.map.getLayer('sel-sgg')) {
        this.map.setFilter('sel-sgg', ['==', ['get', 'code'], r?.level === 'SGG' ? r.code : '']);
        this.map.setFilter('sel-sgg-fill', ['==', ['get', 'code'], r?.level === 'SGG' ? r.code : '']);
        this.map.setFilter('sel-emd', ['in', ['get', 'code'], ['literal', r?.level === 'EMD' ? (r.codes ?? [r.code]) : []]]);
        this.map.setFilter('sel-emd-fill', ['in', ['get', 'code'], ['literal', r?.level === 'EMD' ? (r.codes ?? [r.code]) : []]]);
      }
      const mk = this.regionMk;
      if (mk) {
        mk.getElement().textContent = !r ? '' : (r.codes?.length ?? 0) > 1 ? r.name : r.fullName.split(' ').slice(-2).join(' ');
        const at = r?.at ?? (r?.bbox ? [(r.bbox[0] + r.bbox[2]) / 2, (r.bbox[1] + r.bbox[3]) / 2] as [number, number] : null);
        if (at) mk.setLngLat(at);
      }
      if (r?.bbox) {
        const [x0, y0, x1, y1] = r.bbox;
        const cam = this.map.cameraForBounds([[x0, y0], [x1, y1]], { padding });
        if (cam) this.map.easeTo({ center: cam.center, zoom: Math.min(cam.zoom ?? 10, 13.5), pitch: 0, bearing: 0, duration: 700 });
      }
      this.applyLayers();
    });
  }

  /** 사업장 점. 고른 사업장은 크게 이름표와 함께, 나머지는 작은 점(누르면 onSiteClick) */
  setSites(sites: SitePin[], currentId: number | null) {
    this.whenReady(() => {
      this.siteMks.forEach(mk => mk.remove());
      this.siteMks = sites.map(s => {
        const el = document.createElement('div');
        if (s.id === currentId) {
          el.className = `site-mk${this.tagHidden ? ' tag-off' : ''}`;
          const tag = document.createElement('div');
          tag.className = 'tag';
          tag.title = '눌러서 이름표 접기';
          const name = document.createElement('b');
          const kind = document.createElement('span');
          name.textContent = s.name;
          kind.textContent = s.industryName ?? '사업장';
          const close = document.createElement('em'); close.textContent = '×'; close.setAttribute('aria-hidden', 'true');
          tag.append(name, kind, close);
          const core = document.createElement('i'); core.className = 'core'; core.title = '눌러서 이름표 펴기 · 접기';
          tag.addEventListener('click', ev => { ev.stopPropagation(); this.tagHidden = true; el.classList.add('tag-off'); });
          core.addEventListener('click', ev => { ev.stopPropagation(); this.tagHidden = !this.tagHidden; el.classList.toggle('tag-off', this.tagHidden); });
          el.append(core, tag);
        } else {
          el.className = 'site-dot';
          const first = s.priorityFirst, check = s.priorityCheck;
          const color = first == null ? '#8b929c' : first > 0 ? '#e5484d' : (check ?? 0) > 0 ? '#f08c00' : '#1e80fd';
          el.style.borderColor = color;
          el.title = `${s.name} · ${first == null ? '진단 상태 확인 필요' : first > 0 ? '우선 확인 있음' : (check ?? 0) > 0 ? '확인 있음' : '참고만'}`;
          el.addEventListener('click', ev => {
            ev.stopPropagation(); // 아래의 읍면동까지 고르지 않게
            this.handlers.onSiteClick?.(s.id);
          });
        }
        return new Marker({ element: el }).setLngLat([s.lng, s.lat]).addTo(this.map);
      });
    });
  }

  /** 고른 사업장의 영역과 분석 반경 원(radiiM, 작은 것부터). center 가 null 이면 지운다 */
  showSiteArea(center: LngLat | null, boundary: Area | null, radiiM: number[]) {
    this.whenReady(() => {
      (this.map.getSource('site-area') as GeoJSONSource).setData({
        type: 'FeatureCollection', features: center && boundary ? [{ type: 'Feature', properties: {}, geometry: boundary }] : [],
      });
      (this.map.getSource('rings') as GeoJSONSource).setData({
        type: 'FeatureCollection',
        features: center ? radiiM.map(r => ({ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: circle(center, r / 1000) } })) : [],
      });
      // 원마다 아래쪽 끝에 반경 이름표
      this.ringMks.forEach(mk => mk.remove());
      this.ringMks = center ? radiiM.map(r => {
        const el = document.createElement('div');
        el.className = 'ring-mk';
        el.textContent = `${r / 1000} km`;
        el.style.display = this.layers.rings ? '' : 'none';
        return new Marker({ element: el, anchor: 'top' }).setLngLat(off(center, 0, -r / 1000)).addTo(this.map);
      }) : [];
    });
  }

  /** 사업장으로 옮긴다: radiusM 원이 다 보이게(패널에 가리지 않게) */
  flyToSite(center: LngLat, radiusM: number, padding: Padding) {
    this.moved = true;
    this.whenReady(() => {
      const r = radiusM / 1000 + 0.6;
      const cam = this.map.cameraForBounds([off(center, -r, -r), off(center, r, r)], { padding });
      this.map.easeTo({ center: cam?.center ?? center, zoom: Math.min(cam?.zoom ?? 11.5, 13.5), pitch: 0, bearing: 0, duration: 700 });
    });
  }

  /** 지도를 가로로만 옮긴다(확대는 그대로). 패널을 접고 펼 때 쓴다 */
  panX(dx: number) {
    this.whenReady(() => this.map.panBy([dx, 0], { duration: 450 }));
  }
}

export function esc(s: string | null | undefined) {
  return String(s ?? '').replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[ch]!);
}
