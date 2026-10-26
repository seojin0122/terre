// 사업장 위치 고르기용 작은 지도: 점(사업장 위치) 하나, 꼭짓점을 찍어 그리는 영역(다각형), 원(다각형으로 저장).
// 지역을 고르면 그 지역 전체가 보이게 맞추고 경계를 굵게 표시한다(행정경계 타일이 있을 때).
// 그리는 상태는 화면(React)이 갖고, 이 클래스는 받은 값을 지도에 그리고 누른 자리를 알려 주기만 한다.
// 그리기 도구 라이브러리 없이 MapLibre 의 click 이벤트와 GeoJSON 레이어만 쓴다.

import type { Feature, FeatureCollection, Geometry, Polygon } from 'geojson';
import { LngLatBounds, Map as MlMap, Marker, type FilterSpecification, type GeoJSONSource } from 'maplibre-gl';
import type { Area, BBox, RegionLevel } from '../api';
import type { LngLat } from './geo';
import { baseStyle, KOREA_BOUNDS, MAX_BOUNDS } from './style';

export interface PickerDraw {
  /** 점으로 고른 위치. 영역이 있거나 그리는 중이면 그리지 않는다 */
  point: LngLat | null;
  /** 그리는 중인 꼭짓점(아직 닫지 않은 영역) 또는 원의 가운데 */
  vertices: LngLat[];
  /** 다 그린 영역 */
  area: Area | null;
  /** 그리는 중인 원(마우스를 따라 커진다) */
  preview: Polygon | null;
  /** 첫 꼭짓점을 다시 눌러 영역을 닫을 수 있음(꼭짓점 3개 이상). 첫 점을 크게 그리고, 올리면 손가락 커서 */
  closable?: boolean;
}

/** 꼭짓점을 눌렀다고 보는 화면 거리(px) */
const HIT_PX = 10;

const BLUE = '#1e80fd';
const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] };

export interface PickerHandlers {
  /** 지도를 누름(끌어서 옮긴 것은 빼고) */
  onClick?: (p: LngLat) => void;
  /** 마우스가 지도 위에서 움직임 */
  onMove?: (p: LngLat) => void;
}

export class PickerCtl {
  map: MlMap;
  private handlers: PickerHandlers = {};
  private ready = false;
  private queue: (() => void)[] = [];
  private marker: Marker;
  /** 누르면 영역이 닫히는 첫 꼭짓점 */
  private closeAt: LngLat | null = null;

  /** withTiles 가 false 면(가짜 API 로 개발할 때) 행정경계 타일을 쓰지 않는다 */
  constructor(container: HTMLElement, private readonly withTiles: boolean) {
    this.map = new MlMap({
      container, style: baseStyle(withTiles), bounds: KOREA_BOUNDS, maxBounds: MAX_BOUNDS,
      // 꼭짓점을 빠르게 찍을 때 확대되지 않게, 그릴 때 지도가 돌아가지 않게
      doubleClickZoom: false, dragRotate: false, pitchWithRotate: false, touchPitch: false,
      attributionControl: { compact: true },
    });
    const el = document.createElement('div');
    el.className = 'pick-pt';
    this.marker = new Marker({ element: el });
    this.map.on('load', () => this.onLoad());
    this.map.on('click', e => this.handlers.onClick?.([e.lngLat.lng, e.lngLat.lat]));
    this.map.on('mousemove', e => {
      const p: LngLat = [e.lngLat.lng, e.lngLat.lat];
      this.map.getCanvas().style.cursor = this.closeAt && this.near(p, this.closeAt) ? 'pointer' : 'crosshair';
      this.handlers.onMove?.(p);
    });
    this.map.getCanvas().style.cursor = 'crosshair';
  }

  private onLoad() {
    const m = this.map;
    if (this.withTiles) {
      // 행정경계: 읍면동은 점선, 시군구는 실선. 고른 지역은 파란 굵은 선
      m.addLayer({ id: 'emd-line', type: 'line', source: 'emd', 'source-layer': 'emd',
        paint: { 'line-color': '#6b7280', 'line-width': 0.9, 'line-dasharray': [3, 2], 'line-opacity': 0.7 } });
      m.addLayer({ id: 'sgg-line', type: 'line', source: 'sgg', 'source-layer': 'sgg', minzoom: 6.5,
        paint: { 'line-color': '#374151', 'line-width': 1.3, 'line-opacity': 0.55 } });
      m.addLayer({ id: 'sel-emd', type: 'line', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
        paint: { 'line-color': BLUE, 'line-width': 2.6 } });
      m.addLayer({ id: 'sel-sgg', type: 'line', source: 'sgg', 'source-layer': 'sgg', filter: ['==', ['get', 'code'], ''],
        paint: { 'line-color': BLUE, 'line-width': 2.6 } });
    }
    // 그린 것: k 값으로 나눠 그린다(preview 그리는 중인 원 · area 다 그린 영역 · draft 그리는 중인 선 · vertex 꼭짓점)
    m.addSource('pick', { type: 'geojson', data: EMPTY });
    const is = (k: string): FilterSpecification => ['==', ['get', 'k'], k];
    m.addLayer({ id: 'pick-preview', type: 'fill', source: 'pick', filter: is('preview'), paint: { 'fill-color': BLUE, 'fill-opacity': 0.1 } });
    m.addLayer({ id: 'pick-preview-line', type: 'line', source: 'pick', filter: is('preview'),
      paint: { 'line-color': BLUE, 'line-width': 2, 'line-dasharray': [2, 1.5] } });
    m.addLayer({ id: 'pick-fill', type: 'fill', source: 'pick', filter: is('area'), paint: { 'fill-color': BLUE, 'fill-opacity': 0.2 } });
    m.addLayer({ id: 'pick-line', type: 'line', source: 'pick', filter: is('area'), paint: { 'line-color': BLUE, 'line-width': 2.4 } });
    m.addLayer({ id: 'pick-draft', type: 'line', source: 'pick', filter: is('draft'),
      paint: { 'line-color': BLUE, 'line-width': 2, 'line-dasharray': [2, 1.5] } });
    // 닫을 수 있는 첫 꼭짓점(first)은 크고 파랗게
    const first: FilterSpecification = ['==', ['get', 'first'], true];
    m.addLayer({ id: 'pick-vx', type: 'circle', source: 'pick', filter: is('vertex'),
      paint: { 'circle-radius': ['case', first, 7, 5], 'circle-color': ['case', first, BLUE, '#fff'],
        'circle-stroke-color': ['case', first, '#fff', BLUE], 'circle-stroke-width': 2.5 } });
    this.ready = true;
    this.queue.splice(0).forEach(f => f());
  }

  setHandlers(h: PickerHandlers) {
    this.handlers = h;
  }

  private whenReady(fn: () => void) {
    if (this.ready) fn();
    else this.queue.push(fn);
  }

  /** 두 위치가 지금 화면에서 px 픽셀 안에 있는지 */
  near(a: LngLat, b: LngLat, px = HIT_PX) {
    const p = this.map.project(a);
    const q = this.map.project(b);
    return Math.hypot(p.x - q.x, p.y - q.y) <= px;
  }

  /** 받은 점 · 꼭짓점 · 영역을 그린다 */
  draw(d: PickerDraw) {
    this.closeAt = d.closable ? d.vertices[0] ?? null : null;
    if (!this.closeAt) this.map.getCanvas().style.cursor = 'crosshair';
    this.whenReady(() => {
      const features: Feature[] = [];
      const add = (k: string, geometry: Geometry, first = false) =>
        features.push({ type: 'Feature', properties: { k, first }, geometry });
      if (d.area) add('area', d.area);
      if (d.preview) add('preview', d.preview);
      if (d.vertices.length > 1) add('draft', { type: 'LineString', coordinates: d.vertices });
      d.vertices.forEach((v, i) => add('vertex', { type: 'Point', coordinates: v }, i === 0 && !!d.closable));
      (this.map.getSource('pick') as GeoJSONSource).setData({ type: 'FeatureCollection', features });
      if (d.point && !d.area && !d.vertices.length) this.marker.setLngLat(d.point).addTo(this.map);
      else this.marker.remove();
    });
  }

  /** 양식을 열 때: 영역이 있으면 영역에, 점이 있으면 점에 맞추고, 없으면 한국 전체 */
  fit(point: LngLat | null, area: Area | null) {
    this.map.resize();
    if (area) {
      const b = new LngLatBounds();
      (area.type === 'Polygon' ? area.coordinates : area.coordinates.flat()).forEach(ring => ring.forEach(c => b.extend(c as LngLat)));
      if (!b.isEmpty()) {
        this.map.fitBounds(b, { padding: 36, maxZoom: 16, duration: 0 });
        return;
      }
    }
    if (point) this.map.jumpTo({ center: point, zoom: 14 });
    else this.map.fitBounds(KOREA_BOUNDS, { padding: 12, duration: 0 });
  }

  /** 고른 지역 전체가 보이게 맞추고 경계를 굵게. 시도는 경계 표시 없이 맞추기만 한다 */
  focusRegion(r: { code: string; level: RegionLevel; bbox: BBox }) {
    this.setSelected(r);
    this.whenReady(() => {
      const [x0, y0, x1, y1] = r.bbox;
      this.map.fitBounds([[x0, y0], [x1, y1]], { padding: 28, maxZoom: 15, duration: 700 });
    });
  }

  /** 고른 지역 표시. null 이면 지운다(다른 사업장 양식을 열 때) */
  setSelected(r: { code: string; level: RegionLevel } | null) {
    this.whenReady(() => {
      if (!this.map.getLayer('sel-emd')) return;
      this.map.setFilter('sel-emd', ['==', ['get', 'code'], r?.level === 'EMD' ? r.code : '']);
      this.map.setFilter('sel-sgg', ['==', ['get', 'code'], r?.level === 'SGG' ? r.code : '']);
    });
  }
}
