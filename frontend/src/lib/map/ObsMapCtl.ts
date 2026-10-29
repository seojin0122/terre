// 고객 프로젝트의 종 관측 지점 지도(#67, 화면명세서 S-22 · 기능명세 F-26). 컨설턴트 · 관리자 화면에서만 쓴다.
// 점 색: 보호등급(멸종위기 Ⅰ · Ⅱ급)이 붙은 기록은 빨강, 나머지는 회청색. 점을 누르면 종명 · 등급 · 관측일이 보인다.
// 점 목록은 화면(React)이 받아 넘기고, 이 클래스는 받은 점을 찍기만 한다.

import type { FeatureCollection, Point } from 'geojson';
import { LngLatBounds, Map as MlMap, Popup, type GeoJSONSource } from 'maplibre-gl';
import type { ObservationPoint } from '../api';
import { esc } from './MapCtl';
import type { ObsMapView } from './obsMapSlot';
import { baseStyle, KOREA_BOUNDS, MAX_BOUNDS } from './style';

const GRADED = '#e5484d';
const OTHER = '#5b7186';
const gradeText = (g: string) => (g === 'I' ? 'Ⅰ급' : g === 'II' ? 'Ⅱ급' : '');

export class ObsMapCtl implements ObsMapView {
  map: MlMap;
  private ready = false;
  private queue: (() => void)[] = [];
  private popup = new Popup({ closeButton: false, offset: 8 });

  /** withTiles 가 false 면(가짜 API 로 개발할 때) 보호지역 타일을 쓰지 않는다 */
  constructor(container: HTMLElement, withTiles: boolean) {
    this.map = new MlMap({
      container, style: baseStyle(withTiles), bounds: KOREA_BOUNDS, maxBounds: MAX_BOUNDS,
      dragRotate: false, pitchWithRotate: false, touchPitch: false, attributionControl: { compact: true },
    });
    this.map.on('load', () => {
      const m = this.map;
      // 보호지역 경계를 옅게 깔아 관측 지점이 어디쯤인지 보이게 한다
      if (withTiles) {
        m.addLayer({ id: 'pa-line', type: 'line', source: 'protected', 'source-layer': 'protected',
          filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': '#1f9d61', 'line-width': 1, 'line-opacity': 0.6 } });
      }
      m.addSource('obs', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
      m.addLayer({ id: 'obs', type: 'circle', source: 'obs', paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 6, 3, 14, 6.5],
        'circle-color': ['case', ['==', ['get', 'grade'], ''], OTHER, GRADED],
        'circle-stroke-color': '#fff', 'circle-stroke-width': 1, 'circle-opacity': 0.9 } });
      m.on('click', 'obs', e => {
        const p = e.features?.[0]?.properties;
        if (!p) return;
        const g = gradeText(p.grade);
        this.popup.setLngLat(e.lngLat)
          .setHTML(`<b>${esc(p.name)}</b>${g ? ` · 멸종위기 ${g}` : ''}<br><small>관측일 ${esc(p.date)}</small>`).addTo(m);
      });
      m.on('mouseenter', 'obs', () => { m.getCanvas().style.cursor = 'pointer'; });
      m.on('mouseleave', 'obs', () => { m.getCanvas().style.cursor = ''; });
      this.ready = true;
      this.queue.splice(0).forEach(f => f());
    });
  }

  private whenReady(fn: () => void) {
    if (this.ready) fn();
    else this.queue.push(fn);
  }

  /** 점 · 팝업을 지우고 한국 전체로. 다른 프로젝트를 붙일 때(앞 고객의 위치가 남지 않게) */
  clear() {
    this.show([]);
  }

  /** 점을 찍고 점이 모두 보이게 맞춘다. 점이 없으면 한국 전체 */
  show(points: ObservationPoint[]) {
    this.whenReady(() => {
      this.popup.remove();
      const data: FeatureCollection<Point> = {
        type: 'FeatureCollection',
        features: points.map(p => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [p.lng, p.lat] },
          properties: { name: p.speciesName, grade: p.grade ?? '', date: p.observedOn } })),
      };
      (this.map.getSource('obs') as GeoJSONSource).setData(data);
      if (!points.length) {
        this.map.fitBounds(KOREA_BOUNDS, { duration: 0 });
        return;
      }
      const b = new LngLatBounds();
      points.forEach(p => b.extend([p.lng, p.lat]));
      this.map.fitBounds(b, { padding: 40, maxZoom: 14, duration: 0 });
    });
  }
}
