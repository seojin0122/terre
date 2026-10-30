import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { FeatureCollection, LineString } from 'geojson';
import { api, ApiError } from '../lib/api';
import { circle } from '../lib/map/geo';
import { hexCells, hexFeature } from '../lib/map/hex';
import { bandNames, distanceStyle, distanceText, hexLegend, HexRequestGate, readHexParams, readHexResult,
  type HexParams, type HexResult } from '../lib/hexView';
import { useMapView } from '../analysis/scene';
import { pad } from '../analysis/layout';
import '../styles/hex-map.css';

const errorMessage = (e: unknown) => e instanceof ApiError || e instanceof Error ? e.message : '지도를 불러오지 못했습니다. 다시 시도해 주세요.';

/** 거리 지도는 미진단·과거 진단에서도 현재 사업장 위치로 독립 제공한다. */
export function HexCard({ siteId, scopeKey }: { siteId: number; scopeKey: string }) {
  return <HexForSite key={`${siteId}:${scopeKey}`} siteId={siteId} />;
}

function HexForSite({ siteId }: { siteId: number }) {
  const { map, setHexLegend } = useMapView();
  const gate = useRef(new HexRequestGate());
  const [params, setParams] = useState<HexParams | null>(null);
  const [result, setResult] = useState<HexResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retry, setRetry] = useState(0);
  const [busy, setBusy] = useState(false);

  useLayoutEffect(() => {
    const requests = gate.current;
    return () => { requests.invalidate(); map.showHex(null); setHexLegend(null); };
  }, [map, setHexLegend]);

  useEffect(() => {
    const requests = gate.current;
    const version = requests.next();
    api.get<unknown>(`/sites/${siteId}/hex`).then(value => {
      if (requests.accepts(version)) setParams(readHexParams(value, siteId));
    }).catch(e => { if (requests.accepts(version)) setError(errorMessage(e)); });
    return () => requests.invalidate();
  }, [siteId, retry]);

  const hide = () => {
    gate.current.invalidate();
    map.showHex(null); setHexLegend(null); setResult(null); setBusy(false); setError(null);
  };
  const show = async () => {
    if (!params || busy) return;
    const version = gate.current.next();
    setBusy(true); setError(null);
    try {
      const cells = hexCells(circle([params.lng, params.lat], params.radiusKm, 72), params.resolution);
      if (!cells.length || cells.length > 3000) throw new Error('이 범위의 3D 지도를 표시할 수 없습니다. 지도 설정을 확인해 주세요.');
      const value = await api.post<unknown>(`/sites/${siteId}/hex`, { cells });
      if (!gate.current.accepts(version)) return;
      const r = readHexResult(value, cells.map(c => c.id), params);
      const byId = new Map(r.cells.map(c => [c.id, c]));
      const polygons: FeatureCollection = { type: 'FeatureCollection', features: cells.map(c => {
        const x = byId.get(c.id)!;
        const tip = [distanceText(params, x)];
        if (x.species) tip.push(`멸종위기종 기록이 있는 ${params.speciesGridKm} km 격자 (정확한 위치 아님)`);
        return hexFeature(c, { ...distanceStyle(x.band, params.bandsKm.length + 1), tip: tip.join('\n') });
      }) };
      const outline: FeatureCollection<LineString> = { type: 'FeatureCollection', features: r.speciesAreas.map(ring => ({
        type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: ring },
      })) };
      map.showHex(polygons, pad(), outline);
      setHexLegend(hexLegend(params, r)); setResult(r);
    } catch (e) {
      if (gate.current.accepts(version)) setError(errorMessage(e));
    } finally { if (gate.current.accepts(version)) setBusy(false); }
  };
  const counts = (result?.cells ?? []).reduce<Record<string, number>>((by, c) => {
    const key = String(c.band); by[key] = (by[key] ?? 0) + 1; return by;
  }, {});

  return <section className="dg-card hex-card" aria-labelledby="hex-title">
    <header><h2 id="hex-title">주변 보호지역까지 거리 <small>3D 지도</small></h2></header>
    <p>보호지역에 가까울수록 빨갛고 높습니다. 색과 높이는 영향의 크기를 뜻하지 않습니다.</p>
    {!params && !error && <p role="status">지도를 준비하고 있습니다.</p>}
    {error && <p className="form-error" role="alert">{error}</p>}
    <div className="hex-controls">
      {params && !result && <button type="button" className="btn primary" disabled={busy} onClick={show}>{busy ? '계산 중…' : '3D 지도 켜기'}</button>}
      {(result || busy) && <button type="button" className="btn" onClick={hide}>{busy ? '계산 취소' : '3D 지도 끄기'}</button>}
      {!params && error && <button type="button" className="btn" onClick={() => { setError(null); setRetry(n => n + 1); }}>다시 시도</button>}
    </div>
    {result && params && <>
      <div className="hex-counts" aria-label="보호지역까지 거리 구간별 칸 수">
        {bandNames(params).map((label, i) => <span key={label}><i style={{ background: distanceStyle(i, params.bandsKm.length + 1).color }} />{label} {counts[String(i)] ?? 0}칸</span>)}
        {(counts.null ?? 0) > 0 && <span><i style={{ background: distanceStyle(null, 1).color }} />자료 없음 {counts.null}칸</span>}
      </div>
      <p>{result.speciesAreas.length ? `멸종위기종 기록이 있는 ${params.speciesGridKm} km 고정 격자 ${result.speciesAreas.length}개를 점선으로 표시합니다. 정확한 관측 위치가 아닙니다.`
        : result.speciesLayer ? '이 범위의 고정 격자에서 멸종위기종 기록을 확인하지 못했습니다.' : '종 관측 기록 자료가 없습니다.'}</p>
      <p>칸에 마우스를 올리면 거리가 보입니다.</p>
    </>}
    {params && <details className="hex-sources"><summary>지도 기준과 출처</summary><ul>
      {params.notes.filter(line => !line.startsWith('확인 우선 그룹:')).map((line, i) => <li key={i}>{line}</li>)}
      <li>표시 범위 {params.radiusKm} km / 거리 구간 {params.bandsKm.join(', ')} km / 기록 격자 {params.speciesGridKm} km</li>
      {result?.sources.filter(line => !line.startsWith('압력 수준:')).map((line, i) => <li key={`source-${i}`}>{line}</li>)}
    </ul></details>}
  </section>;
}
