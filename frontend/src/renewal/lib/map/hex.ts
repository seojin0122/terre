// 사업장 둘레 육각 지도용 H3 칸 만들기: 사업장 둘레 원을 H3 칸으로 나눈다.
// 칸 크기 · 범위는 서버의 설정값(/sites/{id}/hex)을 쓴다. 칸 평가(보호지역까지 거리 · 기록 격자 · 위치 민감도)는 서버가 한다.

import { cellToBoundary, polygonToCells } from 'h3-js';
import { circle } from './geo';

export interface HexCellInput { id: string; ring: [number, number][] }

/** GeoJSON 순서([경도, 위도])의 닫힌 고리에서 마지막(첫 점과 같은) 점을 뺀다 */
const open = (ring: number[][]) => ring.slice(0, ring.length > 1 && ring[0][0] === ring[ring.length - 1][0] && ring[0][1] === ring[ring.length - 1][1] ? -1 : undefined) as [number, number][];

export function hexCells(lng: number, lat: number, radiusKm: number, res: number): HexCellInput[] {
  const ring = circle([lng, lat], radiusKm, 72);
  return polygonToCells([ring], res, true).map(id => ({ id, ring: open(cellToBoundary(id, true)) }));
}

/**
 * 칸 → 지도에 그릴 GeoJSON(닫힌 고리). 칸을 가운데 쪽으로 조금 줄여(scale) 기둥이 한 칸씩 떨어져 보이게 한다.
 * 그리기만 그렇고, 칸 평가는 원래 칸 경계로 한다.
 */
export const hexFeature = (c: HexCellInput, props: Record<string, unknown>, scale = 0.9): GeoJSON.Feature => {
  const cx = c.ring.reduce((a, p) => a + p[0], 0) / c.ring.length;
  const cy = c.ring.reduce((a, p) => a + p[1], 0) / c.ring.length;
  const ring = c.ring.map(([x, y]) => [cx + (x - cx) * scale, cy + (y - cy) * scale]);
  return { type: 'Feature', properties: { id: c.id, ...props }, geometry: { type: 'Polygon', coordinates: [[...ring, ring[0]]] } };
};
