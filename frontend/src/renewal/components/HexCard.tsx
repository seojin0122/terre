// 사업장 둘레 H3 칸의 색과 높이는 등록된 민감지역까지의 거리 구간만 나타낸다.
// 사업장 진단의 확인 우선 그룹·활동은 별도로 연결하며 칸마다 적용하지 않는다.
// 종 기록은 서버가 정한 고정 격자 테두리로만 표시한다.

import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { api, type Assessment } from '../lib/api';
import { hexCells, hexFeature, type HexCellInput } from '../lib/map';
import { useUI } from '../lib/ui';
import { pad, useMapView, type HexLegend } from '../analysis/scene';
import { Spinner } from './Common';
import '../styles/hex-meaning.css';

type DistanceKind = 'INSIDE' | 'WITHIN' | 'BEYOND' | 'NO_DATA';
interface Params { siteId: number; lat: number; lng: number; assessmentId: number | null; resolution: number; speciesGridKm: number; radiusKm: number; bandsKm: number[]; notes: string[] }
interface CellResult { id: string; distance: DistanceKind; band: number | null; nearM: number | null; species: boolean }
interface Result { cells: CellResult[]; speciesAreas: [number, number][][]; protectedLayer: boolean; speciesLayer: boolean; sources: string[] }

/** 두 색 사이 t 지점 */
function between(a: string, b: string, t: number) {
  const x = parseInt(a.slice(1), 16), y = parseInt(b.slice(1), 16);
  return '#' + [16, 8, 0].map(s => Math.round(((x >> s) & 255) + (((y >> s) & 255) - ((x >> s) & 255)) * t).toString(16).padStart(2, '0')).join('');
}

/** 첫 목업의 색 띠. 1 = 민감지역 안(빨강) … 0 = 가장 큰 구간 밖(옅은 파랑) */
const RAMP: [number, string][] = [[0, '#e6f2ed'], [0.25, '#7fbfa6'], [0.5, '#f2c06b'], [0.75, '#e0883a'], [1, '#c2410c']];
const ramp = (v: number) => {
  const i = Math.max(1, RAMP.findIndex(([s]) => s >= v));
  const [s0, c0] = RAMP[i - 1], [s1, c1] = RAMP[i];
  return between(c0, c1, Math.min(1, Math.max(0, (v - s0) / (s1 - s0))));
};
const NO_DATA = '#b8bec7';
/** 거리 구간(0 = 안 … far = 구간 밖) → 색 · 높이(m). 자료 없음은 낮은 회색 */
const distanceStyle = (band: number | null, far: number) => {
  if (band == null) return { color: NO_DATA, h: 20 };
  const v = 1 - band / far;
  return { color: ramp(v), h: Math.round(60 + 1090 * Math.pow(v, 1.4)) };
};
const km = (m: number) => (m < 1000 ? `${m} m` : `${(m / 1000).toFixed(1)} km`);
const bandNames = (p: Params) => ['보호지역 안', ...p.bandsKm.map((d, i) => (i ? `${p.bandsKm[i - 1]}~${d} km` : `${d} km 이내`)), `${p.bandsKm.at(-1)} km 내 등록 자료 없음`];

/** 거리와 내부 여부는 서버가 반올림 전 거리로 정한 상태를 그대로 쓴다. */
const distanceText = (p: Params, x: CellResult) => ({
  INSIDE: '보호지역 안',
  WITHIN: `가장 가까운 보호지역까지 ${x.nearM == null ? '거리 정보 없음' : km(x.nearM)}`,
  BEYOND: `${p.bandsKm.at(-1)} km 내 등록된 보호지역 없음`,
  NO_DATA: '보호지역 자료가 없어 거리 산정 불가',
})[x.distance];

export function HexCard({ siteId, assessment }: { siteId: number; assessment?: Assessment }) {
  const app = useMapView();
  const ui = useUI();
  const [params, setParams] = useState<Params | null>(null);
  const [res, setRes] = useState<Result | null>(null);
  const [busy, setBusy] = useState(false);
  // 사업장·진단·지도 생명주기 및 요청마다 갱신한다. 이전 응답은 지도와 UI를 바꾸지 못한다.
  const requestVersion = useRef(0);
  const [context, setContext] = useState({ siteId, assessmentId: assessment?.id, stale: assessment?.stale, map: app.map });
  if (context.siteId !== siteId || context.assessmentId !== assessment?.id || context.stale !== assessment?.stale || context.map !== app.map) {
    setContext({ siteId, assessmentId: assessment?.id, stale: assessment?.stale, map: app.map });
    setParams(null); setRes(null); setBusy(false);
  }
  // 화면 전환이 커밋될 때 바로 무효화하여, passive effect 정리 전 도착한 응답도 막는다.
  useLayoutEffect(() => {
    const version = ++requestVersion.current;
    app.map?.showHex(null);
    api.get<Params>(`/sites/${siteId}/hex`)
      .then(p => { if (version === requestVersion.current) setParams(p); })
      .catch(() => { if (version === requestVersion.current) setParams(null); });
    return () => { ++requestVersion.current; app.map?.showHex(null); };
  }, [siteId, assessment?.id, assessment?.stale, app.map]);
  useEffect(() => () => app.setHexLegend(null), [app.setHexLegend]);
  useEffect(() => {
    if (!params || !res) { app.setHexLegend(null); return; }
    const rows: HexLegend['rows'] = bandNames(params).map((label, i) => ({ label, color: distanceStyle(i, params.bandsKm.length + 1).color }));
    if (res.cells.some(c => c.band == null)) rows.push({ label: '자료 없음', color: NO_DATA });
    if (res.speciesAreas.length) rows.push({ label: `멸종위기종 관측 격자 (${params.speciesGridKm} km, 정확한 위치 아님)`, dashed: true });
    app.setHexLegend({ title: '보호지역까지 거리', rows });
  }, [params, res, app.setHexLegend]);

  /** 카메라·기둥의 색과 높이 계산은 기존 거리 보기와 같다. */
  const draw = (r: Result, p: Params, cs: HexCellInput[]) => {
    const byId = new Map(r.cells.map(c => [c.id, c]));
    const far = p.bandsKm.length + 1;
    const outline: GeoJSON.FeatureCollection = { type: 'FeatureCollection', features: r.speciesAreas.map(ring => ({
      type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: ring } })) };
    app.map?.showHex({
      type: 'FeatureCollection', features: cs.map(c => {
        const x = byId.get(c.id)!;
        const lines = [distanceText(p, x)];
        if (x.species) lines.push(`멸종위기종 관측 기록이 있는 ${p.speciesGridKm} km 격자입니다. 정확한 위치는 표시하지 않습니다.`);
        return hexFeature(c, { ...distanceStyle(x.band, far), tip: lines.join('\n') });
      }),
    }, pad(), outline);
  };
  const show = async () => {
    if (!params || params.siteId !== siteId) return;
    const version = ++requestVersion.current;
    setBusy(true);
    try {
      const cs = hexCells(params.lng, params.lat, params.radiusKm, params.resolution);
      const r = await api.post<Result>(`/sites/${siteId}/hex`, { cells: cs });
      if (version !== requestVersion.current) return;
      setRes(r);
      draw(r, params, cs);
    } catch (e) {
      if (version === requestVersion.current) ui.fail(e);
    } finally {
      if (version === requestVersion.current) setBusy(false);
    }
  };
  const hide = () => { ++requestVersion.current; app.map?.showHex(null); setRes(null); setBusy(false); };
  if (!params || params.siteId !== siteId) return null;

  // 거리 지도는 현재 좌표로 독립 계산한다. 이슈와 대응 활동은 바로 아래 이슈 목록이 잇는다.
  const far = params.bandsKm.length + 1;
  const byBand = (res?.cells ?? []).reduce<Record<string, number>>((counts, c) => {
    const key = String(c.band); counts[key] = (counts[key] ?? 0) + 1; return counts;
  }, {});
  const species = res && (res.speciesAreas.length
    ? <span><i className="dash" />멸종위기종 관측 격자 {res.speciesAreas.length}개 (한 변 {params.speciesGridKm} km)</span>
    : <span>{res.speciesLayer ? '분석 범위 내 멸종위기종 관측 기록 없음' : '종 관측 기록 자료 없음'}</span>);
  return (
    <section className="card hex-distance-card">
      <div className="card-h"><h2>3D 거리 지도 <small>반경 {params.radiusKm} km</small></h2></div>
      <p className="hex-meaning-note">색과 높이는 보호지역까지의 거리입니다. 가까울수록 붉고 높게 표시합니다.</p>
      <div className="hex-ctl">
        {!res && <button className="primary sm" disabled={busy} onClick={show}>{busy ? <Spinner /> : null}3D 지도 켜기</button>}
        {res && <button className="ghost" onClick={hide}>3D 지도 끄기</button>}
      </div>
      {res && <>
        <div className="hex-legend" aria-label="보호지역까지 거리 구간별 칸 수">
          {bandNames(params).map((b, i) => <span key={b}><i style={{ background: distanceStyle(i, far).color }} />{b} {byBand[String(i)] ?? 0}칸</span>)}
          {(byBand.null ?? 0) > 0 && <span><i style={{ background: NO_DATA }} />자료 없음 {byBand.null}칸</span>}
          {species}
        </div>
        <p className="note">칸에 마우스를 올리면 거리가 보입니다.</p>
      </>}
      <details className="credit"><summary>지도 기준과 출처</summary>
        <ul>{params.notes.filter(n => !n.startsWith('확인 우선 그룹:')).map((n, i) => <li key={i}>{n}</li>)}
          <li>분석 범위: 사업장 중심 반경 {params.radiusKm} km</li>
          <li>보호지역까지 거리 구간: {params.bandsKm.join(', ')} km</li>
          <li>종 관측 기록 표시 단위: 한 변 {params.speciesGridKm} km 격자. 정확한 관측 위치는 표시하지 않습니다.</li>
          {res && <li>출처: {res.sources.filter(s => !s.startsWith('압력 수준:')).join(' · ')}</li>}</ul>
      </details>
    </section>
  );
}
