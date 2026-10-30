import { cellToBoundary, getHexagonAreaAvg, polygonToCells, UNITS } from 'h3-js';
import type { Feature, Polygon } from 'geojson';

export interface HexCellInput { id: string; ring: [number, number][] }
export const MAX_HEX_CELLS = 3000;

/** 사업장 둘레 원([경도, 위도])을 서버 설정 해상도의 실제 H3 칸으로 나눈다. */
export function hexCells(boundary: [number, number][], resolution: number): HexCellInput[] {
  if (!Number.isInteger(resolution) || resolution < 0 || resolution > 15 || boundary.length < 4
    || boundary.some(p => p.length !== 2 || !p.every(Number.isFinite) || Math.abs(p[0]) > 180 || Math.abs(p[1]) > 90)) {
    throw new Error('지도 설정을 확인하지 못했습니다. 다시 시도해 주세요.');
  }
  const xs = boundary.map(p => p[0]), ys = boundary.map(p => p[1]);
  // 무리한 해상도에서 수백만 칸을 먼저 만들지 않는다. 위경도 상자의 보수적 면적 추정으로 생성량을 제한한다.
  const boxKm2 = (Math.max(...xs) - Math.min(...xs)) * (Math.max(...ys) - Math.min(...ys)) * 111.32 ** 2;
  if (boxKm2 / getHexagonAreaAvg(resolution, UNITS.km2) > MAX_HEX_CELLS * 4) {
    throw new Error('이 범위의 3D 지도를 표시할 수 없습니다. 지도 설정을 확인해 주세요.');
  }
  const ids = polygonToCells([boundary], resolution, true);
  if (!ids.length || ids.length > MAX_HEX_CELLS) throw new Error('이 범위의 3D 지도를 표시할 수 없습니다. 지도 설정을 확인해 주세요.');
  return ids.map(id => {
    const ring = cellToBoundary(id, true);
    const last = ring.at(-1)!;
    if (ring[0][0] === last[0] && ring[0][1] === last[1]) ring.pop();
    return { id, ring: ring as [number, number][] };
  });
}

/** 평가에는 원래 경계를 보내고, 표시 도형만 줄여 기둥 사이를 띄운다. */
export function hexFeature(cell: HexCellInput, props: Record<string, unknown>, scale = 0.9): Feature<Polygon> {
  const x = cell.ring.reduce((sum, p) => sum + p[0], 0) / cell.ring.length;
  const y = cell.ring.reduce((sum, p) => sum + p[1], 0) / cell.ring.length;
  const ring = cell.ring.map(p => [x + (p[0] - x) * scale, y + (p[1] - y) * scale]);
  return { type: 'Feature', properties: { ...props, id: cell.id }, geometry: { type: 'Polygon', coordinates: [[...ring, ring[0]]] } };
}
