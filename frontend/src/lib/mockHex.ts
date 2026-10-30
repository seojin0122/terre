/** 브라우저 화면 검사용 합성 응답입니다. 실제 공간 판정 결과가 아닙니다. */
import type { SiteDetail } from './api';
import type { HexParams, HexResult } from './hexView';

export function mockHexParams(site: SiteDetail): HexParams {
  return { siteId: site.id, lat: site.lat, lng: site.lng, assessmentId: null, resolution: 9, speciesGridKm: 6,
    nearKm: 1, radiusKm: 5, bandsKm: [1, 3, 5], notes: [
      '거리: 칸 가운데에서 가장 가까운 보호지역까지의 직선거리입니다. 영향의 크기를 계산한 값은 아닙니다.',
      '멸종위기종 기록은 서버가 정한 고정 격자로 표시하며 정확한 관측 위치를 보여 주지 않습니다.',
    ] };
}

export function mockHexResult(body: unknown, site: SiteDetail): HexResult | null {
  if (!body || typeof body !== 'object' || !('cells' in body) || !Array.isArray(body.cells)
    || !body.cells.length || body.cells.length > 3000) return null;
  const cells = body.cells as { id: string; ring: [number, number][] }[];
  if (cells.some(c => typeof c?.id !== 'string' || !Array.isArray(c.ring) || c.ring.length < 3)
    || new Set(cells.map(c => c.id)).size !== cells.length) return null;
  // 합성 좌표도 요청 칸 크기가 아니라 고정 원점에 맞춘 같은 격자만 돌려준다.
  const dx = 0.065, dy = 0.054;
  const x = Math.floor(site.lng / dx) * dx, y = Math.floor(site.lat / dy) * dy;
  const area: [number, number][] = [[x, y], [x + dx, y], [x + dx, y + dy], [x, y + dy], [x, y]];
  return { protectedLayer: true, speciesLayer: true, sources: ['UI 검사 전용 합성 자료 (실제 보호지역·종 관측 자료 아님)'],
    speciesAreas: [area], cells: cells.map((cell, i) => {
      const band = i % 5;
      const cx = cell.ring.reduce((n, p) => n + p[0], 0) / cell.ring.length;
      const cy = cell.ring.reduce((n, p) => n + p[1], 0) / cell.ring.length;
      return { id: cell.id, distance: band === 0 ? 'INSIDE' : band === 4 ? 'BEYOND' : 'WITHIN', band,
        nearM: band === 0 ? 0 : band === 4 ? null : [0, 500, 2000, 4000][band],
        species: cx >= x && cx <= x + dx && cy >= y && cy <= y + dy };
    }) };
}
