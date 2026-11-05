// 지도 위 단계 화면: 화면 전체 지도 + 위쪽 검색줄 + 오른쪽 패널(기능명세 8행 '오른쪽에 요약') + 범례.
// 01 지도 · 02 진단 · 03 액션 · 04 보고서가 같은 지도 위 오른쪽 패널로 열린다(지도는 그대로 두고 패널만 바뀐다).

import { useEffect, useRef, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useSearchParams } from 'react-router';
import { attachMap, detachMap, type MapCtl } from '../lib/map';
import { usePageTitle } from '../pages/usePageTitle';
import { MapPanel } from './MapPanel';
import { RegionSearch } from './RegionSearch';
import { NARROW } from './layout';
import { journeySearch } from '../lib/journey';
import { diagnosisApi } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { pad } from './layout';
import { useAuth } from '../lib/auth';
import { MapProvider, useMapView } from './scene';
import { JourneySiteSync } from './JourneySiteSync';
import '../styles/map.css';
import '../styles/reference-base.css';
import '../styles/reference-app.css';
import '../styles/reference-service.css';
import '../styles/map-parity.css';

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
  const [reportExpanded, setReportExpanded] = useState(false);

  useEffect(() => {
    if (!host.current) return;
    setMap(attachMap(host.current));
    return () => detachMap();
  }, []);

  return (
    <div className="scene embedded reference-scene">
      <div ref={host} className="scene-map" />
      {map && (
        <MapProvider key={`${me?.id}:${me?.role}:${me?.org?.id ?? ''}`} map={map}>
          <div className="subbar">
            <RegionSearch />
          </div>
          <aside id="panel" className={`panel${step > 0 ? ' wide' : ''}${step === 3 && reportExpanded ? ' report-expanded' : ''}${folded ? ' folded' : ''}`} aria-label="단계 패널">
            <StepBar step={step} />
            <JourneySiteSync enabled={step > 0} />
            {step === 3 && <div className="panel-tools"><button type="button" className="linkbtn" onClick={() => setReportExpanded(v => !v)}>{reportExpanded ? '지도와 함께 보기' : '보고서 넓게 보기'}</button></div>}
            {step === 0 ? <MapPanel /> : <div className="panel-b in-panel"><Outlet /></div>}
            {(step === 1 || step === 2) && <NextStep step={step} />}
          </aside>
          <button type="button" className={`panel-fold${step === 3 && reportExpanded ? ' report-expanded' : step > 0 ? ' wide' : ''}${folded ? ' folded' : ''}`}
            aria-controls="panel" aria-expanded={!folded} onClick={() => setFolded(f => !f)}>
            {folded ? '◀ 패널 열기' : '▶ 접기'}
          </button>
          <Legend />
          <FoldSync folded={folded} />
          <ResizeSync wide={step > 0} expanded={step === 3 && reportExpanded} />
        </MapProvider>
      )}
    </div>
  );
}

function NextStep({ step }: { step: number }) {
  const [sp] = useSearchParams();
  const { sites } = useMapView();
  const site = sites.site;
  const assessment = useLoad(`footer-assessment:${step}:${site?.id}:${site?.priorityFirst}:${site?.priorityCheck}`, () => step === 1 && site ? diagnosisApi.latest(site.id) : Promise.resolve(null), '진단을 확인하지 못했습니다.');
  if (!site || (step === 1 && !assessment.data)) return null;
  const to = step === 1 ? '/action' : '/report';
  return <div className="panel-f workflow-footer"><Link className="primary" to={to + journeySearch(sp, to)}>{step === 1 ? '추천 활동 보기 →' : '보고서에서 근거 채우기 →'}</Link></div>;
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
  const previousFolded = useRef(folded);
  useEffect(() => {
    // 최초 진입이나 StrictMode 재실행은 건너뛰고, 실제 패널 개폐 때만 위치를 보정한다.
    if (previousFolded.current === folded) return;
    previousFolded.current = folded;
    const w = document.getElementById('panel')?.offsetWidth ?? 0;
    if (innerWidth > NARROW && w) map.panX(folded ? -w / 2 : w / 2);
  }, [folded, map]);
  return null;
}

/** 패널 폭이 달라졌을 때만 원본처럼 사업장과 기본 분석 범위를 다시 맞춘다. */
function ResizeSync({ wide, expanded }: { wide: boolean; expanded: boolean }) {
  const { map, sites } = useMapView();
  const layout = `${wide}:${expanded}`;
  const previous = useRef(layout);
  const site = sites.site;
  useEffect(() => {
    if (previous.current === layout) return;
    previous.current = layout;
    if (site) map.flyToSite([site.lng, site.lat], 10000, pad());
  }, [layout, map, site]);
  return null;
}
