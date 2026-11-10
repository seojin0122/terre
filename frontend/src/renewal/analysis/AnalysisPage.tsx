// 지도 위 단계 화면(시안 · TNFD LEAP 순서): 화면 전체 지도(기능명세 6행) + 위에 뜬 검색 · 레이어 + 오른쪽 요약 카드(8행 '오른쪽에 요약').
// 01 지도(현황, 6~11행) · 02 진단은 지도 위 오른쪽 카드로, 03 액션 · 04 보고서는 표와 글이 많아 지도 위를 덮는 넓은 화면으로 연다.
// 단계는 왼쪽 메뉴(4행)로만 오간다(같은 메뉴를 두 번 두지 않는다).

import { useEffect, useRef, useState } from 'react';
import { Link, Outlet, useLocation, useSearchParams } from 'react-router';
import { api, type RegionHit } from '../lib/api';
import { attachMap, detachMap, type MapCtl } from '../lib/map';
import { siteStatusText } from '../lib/format';
import { journeySearch } from '../lib/journey';
import { latestOnly } from '../lib/latestOnly';
import { MapProvider, pad, setPanelWide, useMapView } from './scene';
import { LocateView } from './panels/LocateView';
import { MapChips } from './MapChips';
import { NO_HIT } from '../components/RegionSearch';

const STEPS = ['/map', '/diagnosis', '/action', '/report'];

/** 진단 화면이 지도 카드 아래 단추를 조절할 때 쓴다 */
export interface DiagnosisOutlet { setPastOpen: (open: boolean) => void }

export function AnalysisPage() {
  const loc = useLocation();
  const step = Math.max(0, STEPS.indexOf(loc.pathname));
  // 진단은 넓은 카드, 액션 · 보고서는 넓은 화면. 지도 맞춤(pad)이 같은 렌더에서 쓰도록 바로 알린다
  setPanelWide(step > 0);
  const page = step >= 2;
  const host = useRef<HTMLDivElement>(null);
  const [map, setMap] = useState<MapCtl | null>(null);
  // 진단 이력에서 이전 진단을 여는 동안에는 다음 단계로 넘기지 않는다
  const [pastOpen, setPastOpen] = useState(false);
  useEffect(() => {
    if (!host.current) return;
    setMap(attachMap(host.current));
    return () => detachMap();
  }, []);
  return (
    <div className={`scene embedded ${page ? 'page-mode' : ''}`}>
      <div ref={host} />
      {map && <MapProvider map={map}>
        {!page && <SubBar pickRegion={step === 0} />}
        <aside className={`panel ${step > 0 ? 'wide' : ''} ${page ? 'page-panel' : ''}`} id="panel">
          {step === 0 ? <LocateView /> : <Outlet context={{ setPastOpen } satisfies DiagnosisOutlet} />}
          {step === 1 && !pastOpen && <NextStep />}
        </aside>
        {!page && <Legend />}<StepSync step={step} />
      </MapProvider>}
    </div>
  );
}

function NextStep() {
  const s = useMapView();
  const [sp] = useSearchParams();
  if (!s.site || !s.site.lastAssessmentId) return null;
  const query = new URLSearchParams(sp);
  query.set('site', String(s.site.id)); query.set('org', String(s.site.orgId));
  return <div className="panel-f workflow-footer">
    <Link className="primary" to={'/action' + journeySearch(query, '/action')}>추천 활동 보기 →</Link>
  </div>;
}

/**
 * 진단 · 액션 · 보고서는 사업장 하나를 보므로, 고른 사업장이 없으면 첫 사업장을 지도에도 띄운다.
 * 카드 너비가 바뀌면 사업장이 카드에 가리지 않게 다시 맞춘다
 */
function StepSync({ step }: { step: number }) {
  const s = useMapView();
  const [sp, setSp] = useSearchParams();
  // 고른 고객사가 있으면 그 기업의 첫 사업장만 띄운다. 다른 기업의 사업장으로 고객사를 바꾸지 않는다
  const org = sp.get('org');
  const first = org ? s.sites.find(x => String(x.orgId) === org) : s.sites[0];
  useEffect(() => {
    if (step > 0 && !sp.get('site') && first) setSp(p => { p.set('site', String(first.id)); p.set('org', String(first.orgId)); return p; }, { replace: true });
  }, [step, sp, first, setSp]);
  useEffect(() => { s.map?.setRegionPick(step === 0); }, [s.map, step]);
  const wide = step === 1;
  useEffect(() => { if (s.site && step < 2) s.map?.flyToSite(s.site, pad()); }, [wide]); // eslint-disable-line react-hooks/exhaustive-deps
  return null;
}

const LEVEL_NAME: Record<string, string> = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' };

/**
 * 위쪽 줄: 행정구역 검색(시군구 · 읍면동, 지오코딩 없음) · 고른 지역 · 여러 곳 고르기 · 사업장 고르기, 그 아래 레이어 칩.
 * 지역을 고르는 칸은 지도 화면에서만 둔다. 진단은 사업장 하나를 보므로 지역을 바꾸면 보던 사업장이 풀린다
 */
function SubBar({ pickRegion }: { pickRegion: boolean }) {
  const s = useMapView();
  const report = useLocation().pathname === '/report';
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<RegionHit[]>([]);
  const [open, setOpen] = useState<'sugg' | 'sites' | null>(null);
  const [idx, setIdx] = useState(0);
  const timer = useRef(0);
  const latest = useRef(latestOnly()).current;
  useEffect(() => {
    const close = (e: MouseEvent) => { if (!(e.target as HTMLElement).closest('.sb-wrap')) setOpen(null); };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);
  const search = (v: string) => {
    setQ(v);
    // 새 응답을 기다리는 동안에는 이전 목록이 Enter 로 골리지 않게 강조를 뺀다
    setIdx(-1);
    clearTimeout(timer.current);
    const isLatest = latest.begin();
    if (!v.trim()) { setHits([]); return; }
    timer.current = window.setTimeout(async () => {
      const found = await api.get<RegionHit[]>(`/regions?q=${encodeURIComponent(v.trim())}`).catch(() => [] as RegionHit[]);
      if (!isLatest()) return;
      setHits(found);
      setIdx(0);
      setOpen('sugg');
    }, 180);
  };
  const pick = (h: RegionHit) => { latest.cancel(); setQ(''); setHits([]); setOpen(null); s.selectRegion(h.code, s.multi && h.level === 'EMD'); };
  const r = s.region;
  const parts = r && r.codes.length === 1 ? r.fullName.split(' ') : [];
  return (
    <div className={`subbar ${pickRegion ? '' : 'site-only'}`}>
      {pickRegion && <div className="sb-wrap">
        <label className="sb-search">
          <svg width="18" height="18" viewBox="0 0 18 18" aria-hidden="true"><circle cx="7.5" cy="7.5" r="5.5" fill="none" stroke="currentColor" strokeWidth="2" /><path d="M12 12l4.5 4.5" stroke="currentColor" strokeWidth="2" strokeLinecap="round" /></svg>
          <input value={q} placeholder="시군구 · 읍면동 이름으로 찾기" aria-label="행정구역 검색" autoComplete="off"
            onChange={e => search(e.target.value)} onFocus={() => hits.length && setOpen('sugg')}
            onKeyDown={e => {
              if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); setIdx(i => Math.max(0, Math.min(hits.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1)))); }
              if (e.key === 'Enter' && hits[idx]) pick(hits[idx]);
              if (e.key === 'Escape') setOpen(null);
            }} />
        </label>
        <div className={`drop-list ${open === 'sugg' ? 'on' : ''}`}>
          {hits.length ? <>
            <div className="hd">검색 결과</div>
            {hits.map((h, i) => (
              <button key={h.code} className={`${i === idx ? 'hl' : ''} ${r?.codes.includes(h.code) ? 'cur' : ''}`} onClick={() => pick(h)}>
                <span>{h.fullName}</span><small>{LEVEL_NAME[h.level]}</small>
              </button>
            ))}
          </> : <div className="empty">{NO_HIT}</div>}
        </div>
      </div>}
      {pickRegion && parts.length > 0 && <span className="pill-blue">{parts[0]}</span>}
      {pickRegion && r && r.codes.length === 1 && r.level !== 'SIDO' && <button className="pill-out" onClick={() => r.level === 'EMD' && r.parentCode && s.selectRegion(r.parentCode)}>{parts[1]}</button>}
      {pickRegion && r && r.codes.length === 1 && r.level === 'EMD' && <span className="pill-out">{parts.slice(2).join(' ')}</span>}
      {pickRegion && r && r.codes.length > 1 && <span className="pill-blue">{r.name}</span>}
      {pickRegion && <label className="sb-multi" data-hint="지도에서 읍면동을 선택하거나 해제합니다. Shift를 누른 채 선택해도 됩니다.">
        <input type="checkbox" aria-label="읍면동 여러 곳 선택" checked={s.multi} onChange={e => s.setMulti(e.target.checked)} /> 읍면동 여러 곳 선택</label>}
      <div className="sb-wrap sb-site">
        {report && <span className="site-context">지도에 표시할 사업장</span>}
        <button className="pill-out caret" data-hint={s.site?.name} data-hint-clip="" onClick={() => setOpen(open === 'sites' ? null : 'sites')}><span>{s.site ? s.site.name : '사업장 선택'}</span></button>
        <div className={`drop-list right ${open === 'sites' ? 'on' : ''}`}>
          <div className="hd">사업장 {s.sites.length}곳</div>
          {s.sitesLoad === 'failed' ? <div className="empty">사업장 목록을 불러오지 못했습니다</div>
            : s.sitesLoad === 'ok' && s.sites.length === 0 && <div className="empty">등록된 사업장이 없습니다</div>}
          {s.sites.map(x => (
            <button key={x.id} className={x.id === s.site?.id ? 'cur' : ''} onClick={() => { setOpen(null); s.chooseSite(x.id); }}>
              <span>{x.name}{s.me?.role !== 'CORP' ? ` · ${x.orgName}` : ''}</span><small>{siteStatusText(x)}</small>
            </button>
          ))}
        </div>
      </div>
      <MapChips />
    </div>
  );
}

/** 범례: 레이어 색은 위쪽 레이어 칩과 레이어 목록이 보여 주므로, 여기서는 육각 지도(진단의 3D 지도)를 켰을 때만 그 뜻을 보여 준다 */
export function Legend() {
  const s = useMapView();
  if (!s.hexLegend) return null;
  return <div className="legend hex-active" id="legend">
    <strong className="legend-title">{s.hexLegend.title}</strong>
    {s.hexLegend.rows.map((r, i) => <div key={i}><i style={r.dashed ? { border: '2px dashed #6d28d9' } : { background: r.color }} />{r.label}</div>)}
  </div>;
}
