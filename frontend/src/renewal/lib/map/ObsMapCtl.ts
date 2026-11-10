// 고객 프로젝트의 종 관측 지점 지도(기능명세 27행 "지도 점 표시"). 컨설턴트 화면에서만 쓴다.
// 점 색: 보호등급(멸종위기 Ⅰ · Ⅱ급)이 붙은 기록은 빨강, 나머지는 회청색. 점을 누르면 종명 · 등급 · 관측일이 보인다.

import { LngLatBounds, Map as MlMap, Popup, type GeoJSONSource } from 'maplibre-gl';
import { gradeLabel } from '../format';
import { esc } from './MapCtl';
import { baseStyle, EMPTY, kindColor } from './style';

export interface ObsPoint { lat: number; lng: number; speciesName: string; grade: string | null; observedOn: string }

export class ObsMapCtl {
  map: MlMap;
  private ready = false;
  private queue: (() => void)[] = [];
  private popup = new Popup({ closeButton: false, offset: 8 });

  constructor(container: HTMLElement) {
    this.map = new MlMap({
      container, style: baseStyle(), center: [127.9, 36.1], zoom: 5.4,
      dragRotate: false, pitchWithRotate: false, attributionControl: { compact: false },
    });
    this.map.on('load', () => {
      const m = this.map;
      // 보호지역 경계를 옅게 깔아 관측 지점이 어디쯤인지 보이게 한다
      m.addLayer({ id: 'pa-line', type: 'line', source: 'protected', 'source-layer': 'protected',
        filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': kindColor, 'line-width': 1, 'line-opacity': 0.6 } });
      m.addSource('obs', { type: 'geojson', data: EMPTY });
      m.addLayer({ id: 'obs', type: 'circle', source: 'obs', paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 6, 3, 14, 6.5],
        'circle-color': ['case', ['==', ['get', 'grade'], ''], '#5b7186', '#e5484d'],
        'circle-stroke-color': '#fff', 'circle-stroke-width': 1, 'circle-opacity': 0.9 } });
      m.on('click', 'obs', e => {
        const p = e.features?.[0]?.properties;
        if (!p) return;
        const g = gradeLabel(p.grade || null);
        this.popup.setLngLat(e.lngLat)
          .setHTML(`<b>${esc(p.name)}</b>${g ? ` · 멸종위기 ${g}` : ''}<br><small>관측일 ${esc(p.date)}</small>`).addTo(m);
      });
      m.on('mouseenter', 'obs', () => { m.getCanvas().style.cursor = 'pointer'; });
      m.on('mouseleave', 'obs', () => { m.getCanvas().style.cursor = ''; });
      this.ready = true;
      this.queue.splice(0).forEach(f => f());
    });
  }

  private whenReady(fn: () => void) { if (this.ready) fn(); else this.queue.push(fn); }

  /** 점을 찍고 점이 모두 보이게 맞춘다. 점이 없으면 전국 */
  show(points: ObsPoint[]) {
    this.whenReady(() => {
      this.popup.remove();
      (this.map.getSource('obs') as GeoJSONSource).setData({
        type: 'FeatureCollection',
        features: points.map(p => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [p.lng, p.lat] },
          properties: { name: p.speciesName, grade: p.grade ?? '', date: p.observedOn } })),
      });
      if (!points.length) { this.map.jumpTo({ center: [127.9, 36.1], zoom: 5.4 }); return; }
      const b = new LngLatBounds();
      points.forEach(p => b.extend([p.lng, p.lat]));
      this.map.fitBounds(b, { padding: 40, maxZoom: 14, duration: 0 });
    });
  }
}
