// 지도 모양: 바탕 지도(OpenStreetMap 한 종류, 기능명세 6행) · 타일 출처, 보호지역 종류별 색, 화면에 올리는 레이어 순서

import type { FeatureCollection } from 'geojson';
import type { FilterSpecification, Map as MlMap, RasterDEMSourceSpecification, StyleSpecification } from 'maplibre-gl';

/** 한국 전체가 보이는 범위(처음 화면) [[서, 남], [동, 북]] */
export const KOREA_BOUNDS: [[number, number], [number, number]] = [[124.6, 33.1], [131.0, 38.65]];
/**
 * 지도를 그 밖으로 멀리 옮기지 못하게 막는 범위. 화면 전체가 이 안에 있어야 해서, 너무 좁으면
 * 세로로 긴 휴대폰 화면에서 한국 전체를 맞추지 못하고 확대된 채 위로 밀린다. 그래서 넉넉하게 잡는다
 */
export const MAX_BOUNDS: [[number, number], [number, number]] = [[113, 22], [142, 46]];

/** 레이어 설정이 오기 전에 쓰는 보호지역 색 */
const DEFAULT_COLOR = '#1f9d61';

/** 레이어 설정의 (코드, 색) 목록으로 만든 색 식. 목록이 비면 한 가지 색 */
export const colorOf = (pairs: [string, string][]) =>
  (pairs.length ? ['match', ['get', 'kind'], ...pairs.flat(), DEFAULT_COLOR] : DEFAULT_COLOR) as unknown as string;

// 이전 max-age=3600 응답을 건너뛰고 서버 재검증 정책으로 전환한다.
const tileUrl = (layer: string) => `${location.origin}/api/v1/tiles/${layer}/{z}/{x}/{y}.mvt?cache=revalidate-v1`;

/**
 * 바탕 지도와 벡터 타일 출처. withTiles 가 false 면(가짜 API 로 개발할 때) 서버 타일을 부르지 않는다
 */
export function baseStyle(withTiles: boolean): StyleSpecification {
  const vector: StyleSpecification['sources'] = withTiles ? {
    protected: { type: 'vector', tiles: [tileUrl('protected')], minzoom: 5, maxzoom: 14, attribution: '보호지역: 국토교통부(브이월드 제공) · 국립공원공단' },
    sgg: { type: 'vector', tiles: [tileUrl('sgg')], minzoom: 5, maxzoom: 14 },
    emd: { type: 'vector', tiles: [tileUrl('emd')], minzoom: 9, maxzoom: 14, attribution: '행정경계: 통계청 SGIS(공공누리 1유형)' },
  } : {};
  return {
    version: 8,
    sources: {
      osm: {
        type: 'raster', tiles: ['https://tile.openstreetmap.org/{z}/{x}/{y}.png'], tileSize: 256, maxzoom: 19,
        attribution: '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noreferrer">OpenStreetMap</a> 기여자',
      },
      ...vector,
    },
    layers: [
      { id: 'bg', type: 'background', paint: { 'background-color': '#f5f6f8' } },
      // OSM 기본 그림은 색이 많아 위에 올리는 보호지역 · 경계가 묻힌다. 색을 빼고 조금 밝게 깐다
      { id: 'osm', type: 'raster', source: 'osm', paint: { 'raster-saturation': -0.72, 'raster-contrast': -0.1, 'raster-brightness-min': 0.12 } },
    ],
  };
}

/** 서버 타일로 그리는 레이어: 아래부터 보호지역 → 행정경계 → 고른 지역 강조 */
export function addTileLayers(m: MlMap) {
  const notBuffer: FilterSpecification = ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'];
  m.addLayer({ id: 'pa-fill', type: 'fill', source: 'protected', 'source-layer': 'protected', filter: notBuffer,
    paint: { 'fill-color': DEFAULT_COLOR, 'fill-opacity': 0.16 } });
  m.addLayer({ id: 'pa-line', type: 'line', source: 'protected', 'source-layer': 'protected', filter: notBuffer,
    paint: { 'line-color': DEFAULT_COLOR, 'line-width': 1.4 } });
  // 국립공원 주변 3km 는 보호지역이 아니라 참고 범위라 경계선만 점선으로
  m.addLayer({ id: 'pa-3km', type: 'line', source: 'protected', 'source-layer': 'protected',
    filter: ['==', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': DEFAULT_COLOR, 'line-width': 1.8, 'line-dasharray': [2, 2], 'line-opacity': 0.9 } });

  // 읍면동은 누르기 · 마우스 올리기를 받으려고 거의 투명하게 채운다
  m.addLayer({ id: 'emd-fill', type: 'fill', source: 'emd', 'source-layer': 'emd', paint: { 'fill-color': '#1e80fd', 'fill-opacity': 0.001 } });
  m.addLayer({ id: 'emd-line', type: 'line', source: 'emd', 'source-layer': 'emd',
    paint: { 'line-color': '#6b7280', 'line-width': ['interpolate', ['linear'], ['zoom'], 9, 0.5, 13, 1.2], 'line-dasharray': [3, 2], 'line-opacity': 0.7 } });
  m.addLayer({ id: 'emd-hover', type: 'line', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
    paint: { 'line-color': '#1e80fd', 'line-width': 1.6, 'line-opacity': 0.6 } });
  m.addLayer({ id: 'sgg-line', type: 'line', source: 'sgg', 'source-layer': 'sgg', minzoom: 6.5,
    paint: { 'line-color': '#374151', 'line-width': 1.4, 'line-opacity': 0.55 } });

  // 고른 지역(검색하거나 누른 시군구 · 읍면동) 강조: 같은 타일에서 코드로 골라 굵은 선으로
  m.addLayer({ id: 'sel-sgg-fill', type: 'fill', source: 'sgg', 'source-layer': 'sgg', filter: ['==', ['get', 'code'], ''],
    paint: { 'fill-color': '#1e80fd', 'fill-opacity': 0.07 } });
  m.addLayer({ id: 'sel-emd-fill', type: 'fill', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
    paint: { 'fill-color': '#1e80fd', 'fill-opacity': 0.07 } });
  m.addLayer({ id: 'sel-sgg', type: 'line', source: 'sgg', 'source-layer': 'sgg', filter: ['==', ['get', 'code'], ''],
    paint: { 'line-color': '#1e80fd', 'line-width': 2.6 } });
  m.addLayer({ id: 'sel-emd', type: 'line', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
    paint: { 'line-color': '#1e80fd', 'line-width': 2.6 } });
}

/** 고도 타일(서버가 내보내는 Copernicus DEM, 약 30 m). 음영기복으로만 쓰고, 12단계보다 가까이 보면 12단계 타일을 늘려 쓴다 */
export function demSource(): RasterDEMSourceSpecification {
  return {
    type: 'raster-dem', tiles: [`${location.origin}/api/v1/tiles/dem/{z}/{x}/{y}.png?cache=revalidate-v1`], tileSize: 256, encoding: 'terrarium', minzoom: 5, maxzoom: 12,
    attribution: '고도: Copernicus DEM GLO-30 © DLR e.V. 2010-2014, © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the EU and ESA',
  };
}

/** 고른 사업장의 영역(그린 다각형)과 분석 반경 원. 서버 타일이 없어도(가짜 API) 그린다 */
export function addSiteLayers(m: MlMap) {
  const empty = (): FeatureCollection => ({ type: 'FeatureCollection', features: [] });
  m.addSource('site-area', { type: 'geojson', data: empty() });
  m.addLayer({ id: 'site-area-fill', type: 'fill', source: 'site-area', paint: { 'fill-color': '#1e80fd', 'fill-opacity': 0.14 } });
  m.addLayer({ id: 'site-area-line', type: 'line', source: 'site-area', paint: { 'line-color': '#1e80fd', 'line-width': 2.2 } });
  m.addSource('rings', { type: 'geojson', data: empty() });
  m.addLayer({ id: 'rings', type: 'line', source: 'rings',
    paint: { 'line-color': '#1e80fd', 'line-width': 1.6, 'line-dasharray': [3, 2], 'line-opacity': 0.75 } });
}
