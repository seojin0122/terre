/** 색·높이는 거리만 나타낸다. 진단 점수나 활동 적합도를 칸 표현에 섞지 않는다. */
export interface HexParams {
  siteId: number; lat: number; lng: number; assessmentId: number | null;
  resolution: number; speciesGridKm: number; nearKm: number; radiusKm: number;
  bandsKm: number[]; notes: string[];
}
export interface HexCellResult {
  id: string; distance: 'INSIDE' | 'WITHIN' | 'BEYOND' | 'NO_DATA';
  band: number | null; nearM: number | null; species: boolean;
}
export interface HexResult {
  cells: HexCellResult[]; speciesAreas: [number, number][][];
  protectedLayer: boolean; speciesLayer: boolean; sources: string[];
}
export interface HexLegend { title: string; rows: { label: string; color?: string; dashed?: boolean }[] }


const object = (x: unknown): Record<string, unknown> => {
  if (x === null || typeof x !== 'object' || Array.isArray(x)) throw new Error('지도 응답을 확인하지 못했습니다. 다시 시도해 주세요.');
  return x as Record<string, unknown>;
};
const finite = (x: unknown): x is number => typeof x === 'number' && Number.isFinite(x);
const positive = (x: unknown): x is number => finite(x) && x > 0;
const strings = (x: unknown): x is string[] => Array.isArray(x) && x.every(v => typeof v === 'string');
const pair = (x: unknown): x is [number, number] => Array.isArray(x) && x.length === 2
  && finite(x[0]) && finite(x[1]) && x[0] >= -180 && x[0] <= 180 && x[1] >= -90 && x[1] <= 90;
const invalid = () => new Error('지도 응답을 확인하지 못했습니다. 다시 시도해 주세요.');

/** 서버가 분절한 격자 외곽은 허용하고, 퇴화·교차 경계를 정상 격자로 그리지 않는다. */
function validGridRing(value: unknown): value is [number, number][] {
  if (!Array.isArray(value) || value.length < 5 || !value.every(pair)) return false;
  const ring = value as [number, number][];
  const last = ring.at(-1)!;
  if (ring[0][0] !== last[0] || ring[0][1] !== last[1]) return false;
  if (new Set(ring.slice(0, -1).map(p => `${p[0]},${p[1]}`)).size < 4) return false;
  let area = 0;
  const side = (a: number[], b: number[], c: number[]) => (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
  for (let i = 0; i < ring.length - 1; i++) {
    const a = ring[i], b = ring[i + 1];
    if (a[0] === b[0] && a[1] === b[1]) return false;
    area += a[0] * b[1] - b[0] * a[1];
    for (let j = i + 2; j < ring.length - 1; j++) {
      if (i === 0 && j === ring.length - 2) continue;
      const c = ring[j], d = ring[j + 1];
      if (side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0) return false;
    }
  }
  return Math.abs(area) > 1e-12;
}

/** 잘못된 설정을 임의 기본값이나 0으로 바꾸지 않는다. */
export function readHexParams(raw: unknown, siteId: number): HexParams {
  const p = object(raw);
  if (p.siteId !== siteId || !pair([p.lng, p.lat]) || !Number.isInteger(p.resolution)
    || (p.resolution as number) < 0 || (p.resolution as number) > 15
    || !positive(p.radiusKm) || !positive(p.speciesGridKm) || !positive(p.nearKm)
    || !Array.isArray(p.bandsKm) || !p.bandsKm.length || !p.bandsKm.every(positive)
    || p.bandsKm.some((v, i, list) => i > 0 && v <= list[i - 1])
    || !(p.assessmentId === null || (Number.isSafeInteger(p.assessmentId) && (p.assessmentId as number) > 0))
    || !strings(p.notes)) throw invalid();
  return p as unknown as HexParams;
}

/** 누락·중복·다른 칸의 늦은 결과를 정상 자료 없음으로 표시하지 않는다. */
export function readHexResult(raw: unknown, ids: string[], params: HexParams): HexResult {
  const r = object(raw);
  if (typeof r.protectedLayer !== 'boolean' || typeof r.speciesLayer !== 'boolean'
    || !Array.isArray(r.cells) || r.cells.length !== ids.length || !strings(r.sources)
    || !Array.isArray(r.speciesAreas)) throw invalid();
  const remaining = new Set(ids);
  if (remaining.size !== ids.length) throw invalid();
  for (const item of r.cells) {
    const c = object(item);
    if (typeof c.id !== 'string' || !remaining.delete(c.id) || typeof c.species !== 'boolean') throw invalid();
    if (c.distance === 'INSIDE') { if (c.band !== 0 || c.nearM !== 0) throw invalid(); }
    else if (c.distance === 'WITHIN') {
      if (!Number.isInteger(c.band) || (c.band as number) < 1 || (c.band as number) > params.bandsKm.length || !positive(c.nearM)) throw invalid();
    } else if (c.distance === 'BEYOND') { if (c.band !== params.bandsKm.length + 1 || c.nearM !== null) throw invalid(); }
    else if (c.distance === 'NO_DATA') { if (c.band !== null || c.nearM !== null) throw invalid(); }
    else throw invalid();
    if ((!r.protectedLayer && c.distance !== 'NO_DATA') || (r.protectedLayer && c.distance === 'NO_DATA')
      || (!r.speciesLayer && c.species)) throw invalid();
  }
  for (const ring of r.speciesAreas) {
    if (!validGridRing(ring)) throw invalid();
  }
  if (!r.speciesLayer && r.speciesAreas.length) throw invalid();
  return r as unknown as HexResult;
}

const ramp: [number, string][] = [[0, '#d6e6ff'], [0.25, '#5394f2'], [0.5, '#ffb347'], [0.75, '#ff8a3d'], [1, '#e5484d']];
function color(value: number): string {
  const i = Math.max(1, ramp.findIndex(([n]) => n >= value));
  const [a, ca] = ramp[i - 1], [b, cb] = ramp[i];
  const t = Math.min(1, Math.max(0, (value - a) / (b - a)));
  const x = parseInt(ca.slice(1), 16), y = parseInt(cb.slice(1), 16);
  return '#' + [16, 8, 0].map(s => Math.round(((x >> s) & 255) + (((y >> s) & 255) - ((x >> s) & 255)) * t).toString(16).padStart(2, '0')).join('');
}
export function distanceStyle(band: number | null, far: number): { color: string; h: number } {
  if (band === null) return { color: '#b8bec7', h: 20 };
  const v = 1 - band / far;
  return { color: color(v), h: Math.round(60 + 1090 * Math.pow(v, 1.4)) };
}
export function bandNames(p: HexParams): string[] {
  return ['보호지역 안', ...p.bandsKm.map((d, i) => i ? `${p.bandsKm[i - 1]}~${d} km` : `${d} km 이내`), `${p.bandsKm.at(-1)} km 안에 없음`];
}
export function distanceText(p: HexParams, c: HexCellResult): string {
  const km = (m: number) => m < 1000 ? `${m} m` : `${(m / 1000).toFixed(1)} km`;
  return { INSIDE: '보호지역 안', WITHIN: `가장 가까운 보호지역 ${c.nearM === null ? '거리 모름' : km(c.nearM)}`,
    BEYOND: `${p.bandsKm.at(-1)} km 안에 보호지역 없음`, NO_DATA: '보호지역 자료가 없어 거리를 모름' }[c.distance];
}
export function hexLegend(p: HexParams, r: HexResult): HexLegend {
  const rows: HexLegend['rows'] = bandNames(p).map((label, i) => ({ label, color: distanceStyle(i, p.bandsKm.length + 1).color }));
  if (r.cells.some(c => c.band === null)) rows.push({ label: '자료 없음', color: distanceStyle(null, 1).color });
  if (r.speciesAreas.length) rows.push({ label: `멸종위기종 기록 ${p.speciesGridKm} km 격자 (정확한 위치 아님)`, dashed: true });
  return { title: '색과 높이 = 보호지역까지 거리', rows };
}

/** 사업장 전환·끄기·취소 뒤 도착한 이전 요청은 UI와 지도를 바꾸지 못한다. */
export class HexRequestGate {
  private version = 0;
  next(): number { return ++this.version; }
  accepts(version: number): boolean { return this.version === version; }
  invalidate(): void { this.version++; }
}
