// 사업장 위치 고르기용 지도: 점(사업장 위치) 하나, 꼭짓점을 찍어 그리는 영역(다각형), 또는 원(다각형으로 저장).
// 읍면동 경계를 옅게 깔고, 지역을 고르면 그 지역 전체가 보이게 맞추고 경계를 굵게 표시한다.
// 그리는 상태는 화면(React)이 갖고, 이 클래스는 받은 값을 지도에 그리고 누른 자리를 알려 주기만 한다.
// 그리기 도구 라이브러리 없이 MapLibre 의 click 이벤트와 GeoJSON 레이어만 쓴다.

import { LngLatBounds, Map as MlMap, Marker, type GeoJSONSource } from 'maplibre-gl';
import { ACCENT, baseStyle, EMPTY, kindColor, MAX_BOUNDS } from './style';

export type LngLat = [number, number];
export interface PickerDraw {
  /** 점으로 고른 위치(영역이 있으면 그리지 않는다) */
  point: LngLat | null;
  /** 그리는 중인 꼭짓점(아직 닫지 않은 영역) */
  vertices: LngLat[];
  /** 다 그린 영역 */
  area: GeoJSON.Polygon | GeoJSON.MultiPolygon | null;
  /** 그리는 중인 원(마우스를 따라 커진다) */
  preview?: GeoJSON.Polygon | null;
}

const KOREA = { center: [127.9, 36.1] as LngLat, zoom: 5.4 };

export class PickerCtl {
  map: MlMap;
  onClick: ((lng: number, lat: number) => void) | null = null;
  onMove: ((lng: number, lat: number) => void) | null = null;
  setHandlers(onClick: (lng: number, lat: number) => void, onMove: ((lng: number, lat: number) => void) | null) {
    this.onClick = onClick;
    this.onMove = onMove;
  }
  private ready = false;
  private queue: (() => void)[] = [];
  private marker: Marker;

  constructor(container: HTMLElement) {
    this.map = new MlMap({
      container, style: baseStyle(), center: KOREA.center, zoom: KOREA.zoom, maxBounds: MAX_BOUNDS,
      doubleClickZoom: false, dragRotate: false, pitchWithRotate: false, attributionControl: { compact: false },
    });
    const el = document.createElement('div');
    el.className = 'pick-pt';
    this.marker = new Marker({ element: el });
    this.map.on('load', () => {
      const m = this.map;
      // 보호지역을 옅게 깔아 영역을 그릴 때 주변을 볼 수 있게 한다
      m.addLayer({ id: 'pa-fill', type: 'fill', source: 'protected', 'source-layer': 'protected',
        filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'fill-color': kindColor, 'fill-opacity': 0.14 } });
      m.addLayer({ id: 'pa-line', type: 'line', source: 'protected', 'source-layer': 'protected',
        filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': kindColor, 'line-width': 1 } });
      // 행정경계: 읍면동은 점선, 시군구는 실선. 고른 지역은 파란 굵은 선
      m.addLayer({ id: 'emd-line', type: 'line', source: 'emd', 'source-layer': 'emd',
        paint: { 'line-color': '#6b7280', 'line-width': 0.9, 'line-dasharray': [3, 2], 'line-opacity': 0.7 } });
      m.addLayer({ id: 'sgg-line', type: 'line', source: 'sgg', 'source-layer': 'sgg', minzoom: 6.5,
        paint: { 'line-color': '#374151', 'line-width': 1.3, 'line-opacity': 0.55 } });
      m.addLayer({ id: 'sel-emd', type: 'line', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
        paint: { 'line-color': ACCENT, 'line-width': 2.6 } });
      m.addLayer({ id: 'sel-sgg', type: 'line', source: 'sgg', 'source-layer': 'sgg', filter: ['==', ['get', 'code'], ''],
        paint: { 'line-color': ACCENT, 'line-width': 2.6 } });
      m.addSource('pick', { type: 'geojson', data: EMPTY });
      m.addLayer({ id: 'pick-preview', type: 'fill', source: 'pick', filter: ['==', ['get', 'k'], 'preview'], paint: { 'fill-color': ACCENT, 'fill-opacity': 0.1 } });
      m.addLayer({ id: 'pick-preview-line', type: 'line', source: 'pick', filter: ['==', ['get', 'k'], 'preview'],
        paint: { 'line-color': ACCENT, 'line-width': 2, 'line-dasharray': [2, 1.5] } });
      m.addLayer({ id: 'pick-fill', type: 'fill', source: 'pick', filter: ['==', ['get', 'k'], 'area'], paint: { 'fill-color': ACCENT, 'fill-opacity': 0.2 } });
      m.addLayer({ id: 'pick-line', type: 'line', source: 'pick', filter: ['==', ['get', 'k'], 'area'], paint: { 'line-color': ACCENT, 'line-width': 2.4 } });
      m.addLayer({ id: 'pick-draft', type: 'line', source: 'pick', filter: ['==', ['get', 'k'], 'draft'],
        paint: { 'line-color': ACCENT, 'line-width': 2, 'line-dasharray': [2, 1.5] } });
      m.addLayer({ id: 'pick-vx', type: 'circle', source: 'pick', filter: ['==', ['get', 'k'], 'vertex'],
        paint: { 'circle-radius': 5, 'circle-color': '#fff', 'circle-stroke-color': ACCENT, 'circle-stroke-width': 2.5 } });
      this.ready = true;
      this.queue.splice(0).forEach(f => f());
    });
    this.map.on('click', e => this.onClick?.(e.lngLat.lng, e.lngLat.lat));
    this.map.on('mousemove', e => this.onMove?.(e.lngLat.lng, e.lngLat.lat));
    this.map.getCanvas().style.cursor = 'crosshair';
  }

  private whenReady(fn: () => void) { if (this.ready) fn(); else this.queue.push(fn); }

  /** 받은 점 · 꼭짓점 · 영역을 그린다 */
  draw(d: PickerDraw) {
    this.whenReady(() => {
      const features: GeoJSON.Feature[] = [];
      if (d.area) features.push({ type: 'Feature', properties: { k: 'area' }, geometry: d.area });
      if (d.preview) features.push({ type: 'Feature', properties: { k: 'preview' }, geometry: d.preview });
      if (d.vertices.length > 1) features.push({ type: 'Feature', properties: { k: 'draft' }, geometry: { type: 'LineString', coordinates: d.vertices } });
      d.vertices.forEach(v => features.push({ type: 'Feature', properties: { k: 'vertex' }, geometry: { type: 'Point', coordinates: v } }));
      (this.map.getSource('pick') as GeoJSONSource).setData({ type: 'FeatureCollection', features });
      if (d.point && !d.area && !d.vertices.length) this.marker.setLngLat(d.point).addTo(this.map);
      else this.marker.remove();
    });
  }

  /** 처음 열 때: 영역이 있으면 영역에, 점이 있으면 점에 맞추고, 없으면 전국 */
  fit(point: LngLat | null, area: GeoJSON.Polygon | GeoJSON.MultiPolygon | null) {
    this.map.resize();
    if (area) {
      const b = new LngLatBounds();
      const rings = area.type === 'Polygon' ? area.coordinates : area.coordinates.flat();
      rings.forEach(r => r.forEach(c => b.extend(c as LngLat)));
      if (!b.isEmpty()) { this.map.fitBounds(b, { padding: 36, maxZoom: 16, duration: 0 }); return; }
    }
    if (point) this.map.jumpTo({ center: point, zoom: 14 });
    else this.map.jumpTo(KOREA);
  }

  /** 고른 지역 전체가 보이게 맞추고 경계를 굵게. 시도는 경계 표시 없이 맞추기만 한다 */
  focusRegion(r: { code: string; level: string; bbox: number[] }) {
    this.whenReady(() => {
      this.map.setFilter('sel-emd', ['==', ['get', 'code'], r.level === 'EMD' ? r.code : '']);
      this.map.setFilter('sel-sgg', ['==', ['get', 'code'], r.level === 'SGG' ? r.code : '']);
      const [x0, y0, x1, y1] = r.bbox;
      this.map.fitBounds([[x0, y0], [x1, y1]], { padding: 28, maxZoom: 15, duration: 700 });
    });
  }

  /** 고른 지역 표시를 지운다(다른 사업장 양식을 열 때) */
  clearRegion() {
    this.whenReady(() => {
      this.map.setFilter('sel-emd', ['==', ['get', 'code'], '']);
      this.map.setFilter('sel-sgg', ['==', ['get', 'code'], '']);
    });
  }
}
