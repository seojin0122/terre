// 지도 위 단계 화면: 화면 전체 지도 + 위쪽 검색줄 + 오른쪽 패널(기능명세 8행 '오른쪽에 요약') + 범례.
// 01 지도 · 02 진단 · 03 액션 · 04 보고서가 같은 지도 위 오른쪽 패널로 열린다(지도는 그대로 두고 패널만 바뀐다).

import { useEffect, useRef, useState } from 'react';
import { NavLink, Outlet, useLocation, useSearchParams } from 'react-router';
import { attachMap, detachMap, type MapCtl } from '../lib/map';
import { usePageTitle } from '../pages/usePageTitle';
import { MapPanel } from './MapPanel';
import { RegionSearch } from './RegionSearch';
import { NARROW } from './layout';
import { journeySearch } from '../lib/journey';
import { useAuth } from '../lib/auth';
import { MapProvider, useMapView } from './scene';
import { JourneySiteSync } from './JourneySiteSync';
import '../styles/map.css';

/** 단계: TNFD LEAP 순서 */
const STEPS = [
  { to: '/map', no: '01', label: '지도', leap: 'L' },
  { to: '/diagnosis', no: '02', label: '진단', leap: 'E · A' },
  { to: '/action', no: '03', label: '액션', leap: '' },
  { to: '/report', no: '04', label: '보고서', leap: 'P' },
];

export function AnalysisPage() {
  const { me } = useAuth();
  const { pathname } = useLocation();
  const step = Math.max(0, STEPS.findIndex(x => x.to === pathname));
  // 다른 메뉴에서 돌아왔을 때 브라우저 탭 제목이 그 메뉴 이름으로 남지 않게
  usePageTitle(STEPS[step].label);
  const host = useRef<HTMLDivElement>(null);
  const [map, setMap] = useState<MapCtl | null>(null);
  // 패널을 접으면 지도를 넓게 본다(넓은 화면만. 좁은 화면은 패널이 지도 아래에 깔린다)
  const [folded, setFolded] = useState(false);

  useEffect(() => {
    if (!host.current) return;
    setMap(attachMap(host.current));
    return () => detachMap();
  }, []);

  return (
    <div className="scene">
      <div ref={host} className="scene-map" />
      {map && (
        <MapProvider key={`${me?.id}:${me?.role}:${me?.org?.id ?? ''}`} map={map}>
          <div className="subbar">
            <RegionSearch />
          </div>
          <aside id="panel" className={`panel${step > 0 ? ' wide' : ''}${folded ? ' folded' : ''}`} aria-label="단계 패널">
            <StepBar step={step} />
            <JourneySiteSync enabled={step > 0} />
            {step === 0 ? <MapPanel /> : <div className="panel-b"><Outlet /></div>}
          </aside>
          <button type="button" className={`panel-fold${step > 0 ? ' wide' : ''}${folded ? ' folded' : ''}`}
            aria-controls="panel" aria-expanded={!folded} onClick={() => setFolded(f => !f)}>
            {folded ? '◀ 패널 열기' : '▶ 접기'}
          </button>
          <Legend />
          <FoldSync folded={folded} />
        </MapProvider>
      )}
    </div>
  );
}

/** 단계 표시. 누르면 같은 지도 위에서 그 단계 패널로(고른 사업장 · 고객사는 그대로) */
function StepBar({ step }: { step: number }) {
  const [sp] = useSearchParams();
  return (
    <nav className="steps-mini" aria-label="단계">
      {STEPS.map((x, i) => (
        <NavLink key={x.to} to={x.to + journeySearch(sp, x.to)} className={i === step ? 'on' : i < step ? 'done' : undefined}>
          <span className="no">{x.no}</span>
          {x.label}
          {x.leap && <small title="TNFD LEAP">{x.leap}</small>}
        </NavLink>
      ))}
    </nav>
  );
}

/** 범례: 지금 켠 레이어만 */
function Legend() {
  const s = useMapView();
  const kinds = s.mapLayers.filter(l => s.kindOn(l.code));
  // 사업장 반경은 고른 사업장의 집계가 왔을 때만(원이 그려졌을 때)
  const rings = s.layers.rings && !!s.sites.radiiM?.length;
  if (!s.hexLegend && !s.layers.admin && !s.layers.relief && !kinds.length && !rings) return null;
  const layers = <>
      {s.layers.admin && <div><i style={{ border: '1.5px dashed #6b7280' }} />행정경계</div>}
      {kinds.map(l => (
        <div key={l.code}>
          <i style={l.dashed ? { border: `1.5px dashed ${l.color}` } : { background: `${l.color}40`, border: `1.5px solid ${l.color}` }} />
          {l.name}
        </div>
      ))}
      {s.layers.relief && <div><i style={{ background: 'linear-gradient(135deg,#8b929c,#e3e6eb)' }} />고도(음영기복)</div>}
      {rings && <div><i style={{ border: '1.5px dashed #1e80fd', borderRadius: '50%' }} />사업장 반경 {s.sites.radiiM?.map(r => r / 1000).join(' · ')} km</div>}
  </>;
  return <div className="legend" aria-label="범례">
    {s.hexLegend ? <>
      <strong className="hex-legend-title">{s.hexLegend.title}</strong>
      {s.hexLegend.rows.map((row, i) => <div key={i}><i style={row.dashed ? { border: '2px dashed #6d28d9' } : { background: row.color }} />{row.label}</div>)}
      <details className="hex-base-legend"><summary>기본 지도 레이어 범례</summary>{layers}</details>
    </> : layers}
  </div>;
}

/** 패널을 접고 펼 때 지금 보던 곳이 보이는 자리의 가운데에 오도록 지도를 옆으로만 옮긴다 */
function FoldSync({ folded }: { folded: boolean }) {
  const { map } = useMapView();
  const first = useRef(true);
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    const w = document.getElementById('panel')?.offsetWidth ?? 0;
    if (innerWidth > NARROW && w) map.panX(folded ? -w / 2 : w / 2);
  }, [folded, map]);
  return null;
}
