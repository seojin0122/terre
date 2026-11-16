// 지도 모양: 바탕 지도(OpenStreetMap 한 종류, 기능명세 6행) · 타일 출처, 보호지역 종류별 색, 화면에 올리는 레이어 순서

import type { Map as MlMap, StyleSpecification } from 'maplibre-gl';

export const EMPTY: GeoJSON.FeatureCollection = { type: 'FeatureCollection', features: [] };
/** 지도에 그리는 선 색: 글자색(잉크)과 선택 · 사업장 · 반경을 표시하는 강조색 하나(remodel.css 토큰과 같은 값) */
export const INK = '#1f2329';
export const ACCENT = '#1a73e8';
/** 행정경계 선 색: 밝은 바탕 지도 위에서 시선을 뺏지 않게 옅게 그린다 */
const BOUNDARY_SGG = '#6b7684';
const BOUNDARY_EMD = '#8b95a1';

/** 보호지역 종류별 색 (범례와 같은 색). 초록 숲 · 파란 물 바탕 위에서 구분되게 고른 값이고, 화면은 레이어 설정(protected_kind.color)을 먼저 쓴다 */
export const KIND_COLOR: [string, string][] = [
  ['NATIONAL_PARK', '#0b8457'], ['WETLAND', '#00a3bf'], ['BAEKDUDAEGAN', '#4c9a2a'],
  ['PROVINCIAL_PARK', '#12a594'], ['COUNTY_PARK', '#6a9f00'], ['WATER_SOURCE', '#5b6ee1'],
  ['MARINE_PROTECTED', '#2f5fb3'], ['WILDLIFE_PROTECTION', '#d08700'], ['FOREST_PROTECTION', '#7fa32c'],
];
/** 축소할수록 선을 가늘고 옅게 그려 작은 구역이 많은 전국 화면에서 뭉치지 않게 한다 */
const PA_LINE_WIDTH = ['interpolate', ['linear'], ['zoom'], 5, 0.3, 8, 0.7, 11, 1.4, 14, 1.8] as unknown as number;
const PA_LINE_OPACITY = ['interpolate', ['linear'], ['zoom'], 5, 0.45, 9, 0.85, 12, 1] as unknown as number;
const PA_FILL_OPACITY = ['interpolate', ['linear'], ['zoom'], 5, 0.3, 9, 0.2, 13, 0.14] as unknown as number;
export const kindColor = ['match', ['get', 'kind'], ...KIND_COLOR.flat(), '#1f9d61'] as unknown as string;
/** 레이어 설정의 색으로 만든 색 식. 레이어가 없으면 한 가지 색 */
export const colorOf = (pairs: [string, string][]) =>
  (pairs.length ? ['match', ['get', 'kind'], ...pairs.flat(), '#1f9d61'] : '#1f9d61') as unknown as string;

/** 바탕 지도와 벡터 타일 출처 */
/** 한국 전체가 보이는 범위(처음 화면)와, 그 밖으로 너무 멀리 가지 않게 막는 범위 */
export const KOREA_BOUNDS: [[number, number], [number, number]] = [[124.6, 33.1], [131.0, 38.65]];
export const MAX_BOUNDS: [[number, number], [number, number]] = [[120.5, 31], [135.5, 41]];

/** 기존 타일 경로의 공개 인증 예외와 nginx 캐시 정책을 그대로 사용한다. */
export const mapTileUrl = (layer: 'protected' | 'sgg' | 'emd' | 'dem', origin = location.origin, revision?: string) =>
  `${origin}/api/v1/tiles/${layer}/{z}/{x}/{y}.${layer === 'dem' ? 'png' : 'mvt'}${revision ? `?v=${encodeURIComponent(revision)}` : ''}`;

/** 위성지도 배경. 서버가 브이월드 영상을 그때그때 받아 넘긴다(로그인한 사용자만, 서버에 저장하지 않음) */
export const basemapTileUrl = (layer: 'satellite' | 'hybrid', origin = location.origin) =>
  `${origin}/api/v1/tiles/basemap/${layer}/{z}/{x}/{y}`;
export const SATELLITE_ATTRIBUTION = '위성 영상: 국토교통부(브이월드 제공)';
/** 브이월드 영상은 국내만 있다. 이 범위 밖과 6단계보다 먼 확대에서는 요청하지 않고 아래 일반지도가 보인다 */
export const SATELLITE_BOUNDS: [number, number, number, number] = [124.0, 32.8, 132.0, 39.0];

export function baseStyle(): StyleSpecification {
  const origin = location.origin;
  return {
    version: 8,
    sources: {
      osm: { type: 'raster', tiles: ['https://tile.openstreetmap.org/{z}/{x}/{y}.png'], tileSize: 256, maxzoom: 19,
        attribution: '© <a href="https://www.openstreetmap.org/copyright" target="_blank">OpenStreetMap</a> 기여자' },
      protected: { type: 'vector', tiles: [mapTileUrl('protected', origin)], minzoom: 5, maxzoom: 14,
        attribution: '보호지역: 국토교통부(브이월드 제공)·국립공원공단' },
      sgg: { type: 'vector', tiles: [mapTileUrl('sgg', origin)], minzoom: 5, maxzoom: 14 },
      emd: { type: 'vector', tiles: [mapTileUrl('emd', origin)], minzoom: EMD_MIN_ZOOM, maxzoom: 14,
        attribution: '행정경계: 통계청 SGIS(공공누리 1유형), vuski/admdongkor' },
    },
    layers: [
      // 타일이 오기 전 바탕은 OSM 기본 땅 색과 맞춘다
      { id: 'bg', type: 'background', paint: { 'background-color': '#f2efe9' } },
      // OSM 기본 색을 살리고, 도로 · 글자의 어두운 값만 조금 들어 올려 밝게 깐다
      { id: 'osm', type: 'raster', source: 'osm', paint: { 'raster-saturation': -0.18, 'raster-brightness-min': 0.1 } },
    ],
  };
}

/** 지도에 올리는 레이어: 아래부터 보호지역 → 행정경계 → 고른 지역 → 사업장 영역 → 분석 반경 */
/** 읍면동 타일을 주는 가장 작은 줌(서버 TileService.EMD_MIN_ZOOM 과 같다) */
export const EMD_MIN_ZOOM = 9;

export function addLayers(m: MlMap) {
  m.addLayer({ id: 'pa-fill', type: 'fill', source: 'protected', 'source-layer': 'protected',
    filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'fill-color': kindColor, 'fill-opacity': PA_FILL_OPACITY } });
  m.addLayer({ id: 'pa-line', type: 'line', source: 'protected', 'source-layer': 'protected',
    filter: ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': kindColor, 'line-width': PA_LINE_WIDTH, 'line-opacity': PA_LINE_OPACITY } });
  m.addLayer({ id: 'pa-3km', type: 'line', source: 'protected', 'source-layer': 'protected',
    filter: ['==', ['get', 'kind'], 'NATIONAL_PARK_3KM'], paint: { 'line-color': '#0b8457', 'line-width': 1, 'line-dasharray': [2, 2], 'line-opacity': 0.55 } });

  // 읍면동 타일은 줌 EMD_MIN_ZOOM 부터 온다. 그보다 멀리서는 시군구를 누를 수 있게 같은 줌까지만 시군구 칸을 깐다
  m.addLayer({ id: 'sgg-fill', type: 'fill', source: 'sgg', 'source-layer': 'sgg', maxzoom: EMD_MIN_ZOOM, paint: { 'fill-color': INK, 'fill-opacity': 0.001 } });
  m.addLayer({ id: 'sgg-hover', type: 'line', source: 'sgg', 'source-layer': 'sgg', maxzoom: EMD_MIN_ZOOM, filter: ['==', ['get', 'code'], ''],
    paint: { 'line-color': INK, 'line-width': 1.6, 'line-opacity': 0.5 } });
  m.addLayer({ id: 'emd-fill', type: 'fill', source: 'emd', 'source-layer': 'emd', paint: { 'fill-color': INK, 'fill-opacity': 0.001 } });
  m.addLayer({ id: 'emd-line', type: 'line', source: 'emd', 'source-layer': 'emd',
    paint: { 'line-color': BOUNDARY_EMD, 'line-width': ['interpolate', ['linear'], ['zoom'], 9, 0.5, 13, 1], 'line-dasharray': [3, 2], 'line-opacity': 0.6 } });
  m.addLayer({ id: 'emd-hover', type: 'line', source: 'emd', 'source-layer': 'emd', filter: ['==', ['get', 'code'], ''],
    paint: { 'line-color': INK, 'line-width': 1.6, 'line-opacity': 0.5 } });
  m.addLayer({ id: 'sgg-line', type: 'line', source: 'sgg', 'source-layer': 'sgg', minzoom: 6.5,
    paint: { 'line-color': BOUNDARY_SGG, 'line-width': 1.1, 'line-opacity': 0.55 } });

  m.addSource('region', { type: 'geojson', data: EMPTY });
  m.addLayer({ id: 'region-fill', type: 'fill', source: 'region', paint: { 'fill-color': ACCENT, 'fill-opacity': 0.05 } });
  m.addLayer({ id: 'region-line', type: 'line', source: 'region', paint: { 'line-color': ACCENT, 'line-width': 2, 'line-opacity': 0.8 } });

  m.addSource('site-area', { type: 'geojson', data: EMPTY });
  m.addLayer({ id: 'site-area-fill', type: 'fill', source: 'site-area', paint: { 'fill-color': ACCENT, 'fill-opacity': 0.14 } });
  m.addLayer({ id: 'site-area-line', type: 'line', source: 'site-area', paint: { 'line-color': ACCENT, 'line-width': 2.2 } });

  m.addSource('rings', { type: 'geojson', data: EMPTY });
  m.addLayer({ id: 'rings', type: 'line', source: 'rings',
    paint: { 'line-color': ACCENT, 'line-width': ['match', ['get', 'r'], 5, 1.8, 1.1], 'line-dasharray': [3, 3], 'line-opacity': ['match', ['get', 'r'], 5, 0.9, 0.6] } });
}

/** 고도 타일(우리 서버가 내보내는 Copernicus DEM, 약 30 m). 음영기복으로만 쓴다. 12단계보다 가까이 보면 12단계 타일을 늘려 쓴다 */
export function demSource() {
  return { type: 'raster-dem' as const, tiles: [mapTileUrl('dem')],
    tileSize: 256, encoding: 'terrarium' as const, minzoom: 5, maxzoom: 12,
    attribution: '고도: Copernicus DEM GLO-30 © DLR e.V. 2010-2014, © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the EU and ESA' };
}
