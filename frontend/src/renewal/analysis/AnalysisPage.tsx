// 지도 위 단계 화면(시안 · TNFD LEAP 순서): 화면 전체 지도(기능명세 6행) + 위에 뜬 검색 · 레이어 + 오른쪽 요약 카드(8행 '오른쪽에 요약').
// 01 지도(현황, 6~11행) · 02 진단은 지도 위 오른쪽 카드로, 03 액션 · 04 보고서는 표와 글이 많아 지도 위를 덮는 넓은 화면으로 연다.
// 단계는 왼쪽 메뉴(4행)로만 오간다(같은 메뉴를 두 번 두지 않는다).

import { useEffect, useRef, useState } from 'react';
import { Link, Outlet, useLocation, useNavigate, useSearchParams } from 'react-router';
import { api, type RegionHit } from '../lib/api';
import { attachMap, detachMap, type MapCtl } from '../lib/map';
import { siteStatusText } from '../lib/format';
import { journeySearch } from '../lib/journey';
import { latestOnly } from '../lib/latestOnly';
import { MapProvider, NARROW, pad, setPanelWide, useMapView } from './scene';
import { setPanelFolded } from './panelFold';
import { LocateView } from './panels/LocateView';
import { MapChips } from './MapChips';
import { NO_HIT } from '../components/RegionSearch';
import { Icon } from '../components/Icon';
import { useAuth } from '../lib/auth';
import { AdminCustomerBar } from '../components/AdminCustomerPicker';
import { loadCamera, saveCamera, type CameraScreen } from '../lib/viewState';

const STEPS = ['/map', '/diagnosis', '/action', '/report'];

/** 진단 화면이 지도 카드 아래 단추를 조절할 때 쓴다 */
export interface DiagnosisOutlet { setPastOpen: (open: boolean) => void }

export function AnalysisPage() {
  const { me } = useAuth();
  const loc = useLocation();
  const step = Math.max(0, STEPS.indexOf(loc.pathname));
  // 진단은 넓은 카드, 액션 · 보고서는 넓은 화면. 지도 맞춤(pad)이 같은 렌더에서 쓰도록 바로 알린다
  setPanelWide(step > 0);
  const page = step >= 2;
  const host = useRef<HTMLDivElement>(null);
  const [map, setMap] = useState<MapCtl | null>(null);
  // 진단 이력에서 이전 진단을 여는 동안에는 다음 단계로 넘기지 않는다
  const [pastOpen, setPastOpen] = useState(false);
  // 지도 · 진단 카드는 지도를 덮으므로 접어 둘 수 있다. 액션 · 보고서는 지도 대신 쓰는 넓은 화면이라 접지 않는다
  const [folded, setFolded] = useState(false);
  const foldable = !page;
  useEffect(() => {
    if (!host.current) return;
    setMap(attachMap(host.current));
    return () => detachMap();
  }, []);
  return (
    <div className={`scene embedded ${page ? 'page-mode' : ''}`}>
      <div ref={host} />
      {map && <MapProvider key={`${me?.id}:${me?.role}`} map={map}>
        {!page && <SubBar pickRegion={step === 0} />}
        <aside className={`panel ${step > 0 ? 'wide' : ''} ${page ? 'page-panel' : ''} ${foldable && folded ? 'folded' : ''}`} id="panel"
          aria-label={step === 0 ? '지역 · 사업장 요약' : '진단 결과'}>
          {me?.role === 'ADMIN' && <AdminCustomerBar />}
          {step === 0 ? <LocateView /> : <Outlet context={{ setPastOpen } satisfies DiagnosisOutlet} />}
          {step === 1 && !pastOpen && <NextStep />}
        </aside>
        {foldable && <PanelFold folded={folded} onToggle={() => setFolded(f => !f)} />}
        <FoldSync folded={foldable && folded} step={step} unfold={() => setFolded(false)} />
        {!page && <Legend />}<StepSync step={step} /><CameraSync step={step} />
      </MapProvider>}
    </div>
  );
}

/**
 * 오른쪽 카드 접기 단추. 카드 왼쪽 가장자리에 붙어 있고, 접으면 화면 오른쪽 끝에 '패널 열기'로 남는다.
 * 좁은 화면(아래쪽 카드)에서는 CSS 가 숨긴다
 */
export function PanelFold({ folded, onToggle }: { folded: boolean; onToggle: () => void }) {
  const name = folded ? '패널 열기' : '패널 접기';
  return (
    <button type="button" className={`panel-fold ${folded ? 'folded' : ''}`} aria-controls="panel" aria-expanded={!folded}
      aria-label={name} data-hint={folded ? undefined : name} onClick={onToggle}>
      <Icon name="chevron" size={16} />{folded && <span>{name}</span>}
    </button>
  );
}

/**
 * 카드를 접고 펴면 보던 곳이 화면 가운데에 남도록 지도를 카드 폭의 절반만큼 민다.
 * 접어 둔 채 다른 사업장 · 지역을 고르거나 단계를 옮기면 그 결과가 카드에 나오므로 카드를 다시 편다.
 * 이때는 지도가 고른 곳으로 따로 움직이므로 밀지 않는다.
 * StepSync · 지도 상태보다 먼저 실행되어야 같은 차례의 지도 맞춤(pad)이 편 카드 기준으로 계산된다
 */
function FoldSync({ folded, step, unfold }: { folded: boolean; step: number; unfold: () => void }) {
  const { map, site, region } = useMapView();
  const picked = `${step}:${site?.id ?? ''}:${region?.codes.join(',') ?? ''}`;
  const previous = useRef({ folded, picked });
  useEffect(() => {
    const before = previous.current;
    previous.current = { folded, picked };
    if (before.picked !== picked) {
      setPanelFolded(false);
      previous.current = { folded: false, picked };
      unfold();
      return;
    }
    // 처음 들어올 때나 StrictMode 재실행은 건너뛰고, 실제로 접고 펼 때만 위치를 맞춘다
    if (before.folded === folded) return;
    setPanelFolded(folded);
    const w = document.getElementById('panel')?.offsetWidth ?? 0;
    if (innerWidth > NARROW && w) map?.panX(folded ? -w / 2 : w / 2);
  }, [folded, picked, map]); // eslint-disable-line react-hooks/exhaustive-deps
  // 접은 채 다른 메뉴로 나가도, 돌아왔을 때의 지도 맞춤이 접힌 카드 기준으로 남지 않게 지운다
  useEffect(() => () => setPanelFolded(false), []);
  return null;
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
  const initialCustomer = useRef<string | null>(null);
  // 고른 고객사가 있으면 그 기업의 첫 사업장만 띄운다. 다른 기업의 사업장으로 고객사를 바꾸지 않는다
  const org = sp.get('org');
  const first = org ? s.sites.find(x => String(x.orgId) === org) : s.sites[0];
  useEffect(() => {
    if (step > 0 && !sp.get('site') && first) setSp(p => { p.set('site', String(first.id)); p.set('org', String(first.orgId)); return p; }, { replace: true });
  }, [step, sp, first, setSp]);
  useEffect(() => {
    if (s.me?.role !== 'ADMIN' || !org || s.sitesLoad !== 'ok' || initialCustomer.current === org) return;
    initialCustomer.current = org;
    // 고객사를 처음 열 때만 첫 사업장으로 이동한다. 그 뒤 지도로 다른 지역을 살피는 선택은 유지한다.
    if (!sp.get('site') && first) setSp(p => { p.set('site', String(first.id)); return p; }, { replace: true });
  }, [s.me?.role, s.sitesLoad, org, sp, first, setSp]);
  useEffect(() => { s.map?.setRegionPick(step === 0); }, [s.map, step]);
  return null;
}

/**
 * 지도 위치는 화면마다 따로 기억한다(지도 메뉴 · 진단은 같은 지도를 쓰지만 서로 덮어쓰지 않는다).
 * - 지도 메뉴에 들어오면: 지도 메뉴에서 마지막으로 보던 위치, 없으면 전체 지도. 홈에서 사업장을 명시적으로 고른 경우에는 그 사업장으로 맞춘다
 * - 진단에 들어오면: 진단에서 그 사업장을 보던 위치, 없으면 그 사업장이 잘 보이게
 * - 들어올 때 한 번만 정한다(다시 그리기 · 자료 다시 받기 · 카드 접기에는 되돌리지 않는다)
 * - 진단 중 사업장이 바뀌면 새 사업장으로, 지도 메뉴에서는 사용자가 직접 고른 사업장일 때만 그리로 옮긴다
 * 기억은 계정(관리자는 조회 고객사)마다 따로 둔다
 */
function CameraSync({ step }: { step: number }) {
  const s = useMapView();
  const [sp] = useSearchParams();
  const location = useLocation();
  const navigate = useNavigate();
  // 메뉴 이동의 사업장 기억과 홈 사업장 카드의 명시적인 위치 이동을 구분한다.
  const focusSite = location.state?.focusSite;
  const screen: CameraScreen | null = step === 0 ? 'map' : step === 1 ? 'diagnosis' : null;
  const userId = s.me?.id;
  const scope = s.me?.role === 'ADMIN' ? sp.get('org') : null;
  const entry = screen && userId != null ? `${screen}|${userId}|${scope ?? ''}` : null;
  const applied = useRef<string | null>(null);
  const shownSite = useRef<number | null>(null);
  const siteId = s.site?.id ?? null;
  useEffect(() => {
    if (!entry) { applied.current = null; return; }
    if (!s.map || !screen || userId == null || applied.current === entry) return;
    // 진단은 사업장을 보는 화면이라 사업장이 정해진 뒤에 맞춘다
    if (screen === 'diagnosis' && !s.site) return;
    if (screen === 'map' && focusSite != null && s.site?.id !== focusSite && s.sitesLoad === 'loading') return;
    applied.current = entry;
    const saved = loadCamera(userId, scope, screen);
    if (screen === 'map') {
      if (s.site && focusSite === s.site.id) {
        s.map.flyToSite(s.site, pad());
        // 홈의 명시 선택은 한 번만 적용한다. 새로고침·뒤로 오기는 이후 사용자가 보던 위치를 기억한다.
        const state = { ...location.state };
        delete state.focusSite;
        navigate({ pathname: location.pathname, search: location.search, hash: location.hash }, { replace: true, state });
      }
      else if (saved) s.map.restoreCamera(saved); else s.map.overview(pad());
    } else if (s.site) {
      if (saved && saved.siteId === s.site.id) s.map.restoreCamera(saved); else s.map.flyToSite(s.site, pad());
    }
    shownSite.current = siteId;
  }, [entry, s.map, siteId, s.sitesLoad, focusSite]); // eslint-disable-line react-hooks/exhaustive-deps
  // 들어온 뒤 사업장이 바뀌면
  useEffect(() => {
    if (!s.map || !s.site || !entry || applied.current !== entry || shownSite.current === s.site.id) return;
    shownSite.current = s.site.id;
    if (screen === 'diagnosis' || s.takeExplicitPick(s.site.id)) s.map.flyToSite(s.site, pad());
  }, [siteId]); // eslint-disable-line react-hooks/exhaustive-deps
  // 멈출 때마다 지금 화면의 위치로 기억한다(진단은 보던 사업장과 함께)
  const latestSite = useRef(siteId);
  useEffect(() => { latestSite.current = siteId; }, [siteId]);
  useEffect(() => {
    if (!s.map || !screen || userId == null) return;
    const map = s.map;
    return map.onMoveEnd(() => {
      if (applied.current !== entry) return;
      saveCamera(userId, scope, screen, { ...map.camera(), siteId: screen === 'diagnosis' ? latestSite.current : null });
    });
  }, [s.map, screen, userId, scope, entry]);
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
      <div className="cam-btns" role="group" aria-label="지도 위치">
        <button type="button" className="pill-out" onClick={() => s.map?.overview(pad(), true)}>전체 지도 보기</button>
        {s.site && <button type="button" className="pill-out" onClick={s.focusSite}>선택한 사업장 보기</button>}
      </div>
      <div className="sb-wrap sb-site">
        {report && <span className="site-context">지도에 표시할 사업장</span>}
        <button className="pill-out caret" data-hint={s.site?.name} data-hint-clip="" aria-label={s.site ? `작업 중인 사업장 ${s.site.name} · 바꾸기` : '사업장 선택'}
          onClick={() => setOpen(open === 'sites' ? null : 'sites')}>{s.site && <small className="pill-label">작업 사업장</small>}<span>{s.site ? s.site.name : '사업장 선택'}</span></button>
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
