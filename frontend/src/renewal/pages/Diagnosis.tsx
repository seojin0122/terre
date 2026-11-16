// 진단: 사업 활동 정보 입력(기능명세 12행) → 잠재 압력 13개(13행) → 확인 우선 그룹과 이슈(15행, 관리자 설정에 따른 열람 범위 17행)
// → 공시 프레임워크별 대응률(16행, 사업장 기준 · 기업 단위). 서로 다른 압력 · 이슈에는 순위 숫자를 붙이지 않는다.

import { useEffect, useState } from 'react';
import { useUnsavedChanges } from '../lib/unsaved';
import { useLeaveGuard } from '../components/LeaveGuard';
import { Link, useLocation, useOutletContext } from 'react-router';
import { api, PRIVATE_EVIDENCE, siteBody, type Assessment, type AssessmentHistoryRow, type Coverage, type GroupCounts, type IndustryHit, type SiteDetail } from '../lib/api';
import { useAuth } from '../lib/auth';
import { coreKm, fwShort, GROUP_NAME, LOC_NAME, Src, tableLabels, Term } from '../lib/format';
import { infoHint } from '../lib/term';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { PageHead } from '../layout/Shell';
import { useInPanel } from '../lib/panel';
import { KIND_NAME, referenceText, type MaterialSummary } from '../lib/materials';
import { Empty, Loading, Spinner } from '../components/Common';
import { SitePicker, useSites } from '../components/SitePicker';
import { AssessmentFreshnessNote, ReferenceChangeNote, IndustryBadges, isLegacyIndustry, IssueGroups, LegacyIndustryNote, LocationDetail, PressureGroups, speciesInIssues, SpeciesEvidencePanel } from '../components/Diagnosis';
import { Hero, SplitBar } from '../components/Hero';
import { IndustryPicker, industryOf } from '../components/IndustryPicker';
import { IndustryMappingInfo } from '../components/IndustryMappingInfo';
import { HexCard } from '../components/HexCard';
import { RULE_NOTE, ruleDetail } from '../copy/diagnosis';
import { useOptionalMapView } from '../analysis/scene';
import type { DiagnosisOutlet } from '../analysis/AnalysisPage';
import { canContinueJourney, isAssessmentCurrent, journeyUrl, pastViewState } from '../lib/journey';
import { isSpeciesSentence, speciesEvidence } from '../lib/speciesEvidence';
import { scaleInput, scaleToM2, type ScaleUnit } from '../lib/siteScale';
import { displayDateTime } from '../lib/dateTime';
import { readDiagnosisEntry } from '../lib/diagnosisEntry';
import '../styles/journey.css';

export function Diagnosis() {
  const { list, sites, site, choose } = useSites();
  const mapView = useOptionalMapView();
  if (!list.data) return <Loading cards={2} error={list.error} />;
  if (!site) return (
    <div className="page"><PageHead title="진단" />
      <section className="card"><Empty icon="site" title="등록된 사업장이 없습니다" desc="지도에서 사업장을 등록한 뒤 진단할 수 있습니다."
        action={<Link className="primary sm" to="/map">지도 보기</Link>} /></section></div>
  );
  return <DiagnosisFor key={site.id} siteId={site.id} picker={<SitePicker sites={sites} site={site} onChoose={choose} />} onChanged={() => { list.reload(); mapView?.reloadSites(); }} />;
}

function DiagnosisFor({ siteId, picker, onChanged }: { siteId: number; picker: React.ReactNode; onChanged: () => void }) {
  const { me } = useAuth();
  const entry = readDiagnosisEntry(useLocation().state, siteId);
  // 이전 진단 보기는 주소를 바꾸지 않고 사업 활동 입력 카드를 내린다. 저장하지 않은 입력이 있으면 먼저 묻는다
  const leaveGuard = useLeaveGuard();
  const corp = me?.role === 'CORP';
  const detail = useLoad(() => api.get<SiteDetail>(`/sites/${siteId}`), [siteId]);
  const latest = useLoad(() => api.get<Assessment | undefined>(`/sites/${siteId}/assessments/latest`), [siteId]);
  const history = useLoad(() => api.get<AssessmentHistoryRow[]>(`/sites/${siteId}/assessments`), [siteId]);
  // 이력에서 고른 이전 진단. 읽기만 하고 다음 단계로 넘기지 않는다
  const [viewId, setViewId] = useState<number | null>(entry?.mode === 'past' ? entry.assessmentId ?? null : null);
  const [startingNew, setStartingNew] = useState(entry?.mode === 'new');
  const past = useLoad(() => (viewId == null ? Promise.resolve(null) : api.get<Assessment>(`/assessments/${viewId}`)), [viewId]);
  // 고른 순간부터 이전 진단 보기다. 조회가 늦거나 실패해도 최신 진단을 대신 보여 주거나 고칠 수 있게 두지 않는다
  const viewingPast = viewId != null;
  const pastState = pastViewState(viewId, past);
  const outlet = useOutletContext<DiagnosisOutlet | undefined>();
  useEffect(() => {
    outlet?.setPastOpen(viewingPast);
    return () => outlet?.setPastOpen(false);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [viewingPast]);
  const siteCov = useLoad(() => api.get<Coverage[]>(`/reports/coverage?siteId=${siteId}`), [siteId]);
  // 진단 요청 중 여부. 입력을 저장하면 사업 활동 카드가 새로 그려지므로 카드 밖에 두어 진단이 끝날 때까지 버튼을 잠근다
  const [diagnosing, setDiagnosing] = useState(false);
  const inPanel = useInPanel();
  // 진단을 받지 못했으면 '진단 전'이나 이전에 받은 값으로 보이지 않게 실패로 따로 보여 준다
  const latestFailed = !latest.loading && !!latest.error;
  const s = detail.data, a = viewingPast ? (pastState === 'ready' ? past.data : null) : latestFailed ? null : latest.data ?? null;
  const orgQ = !corp && s ? `?orgId=${s.orgId}` : '';
  const orgCov = useLoad(() => (s ? api.get<Coverage[]>(`/reports/coverage${orgQ}`) : Promise.resolve([] as Coverage[])), [s?.orgId]);
  const reloadAll = () => { setViewId(null); setStartingNew(false); detail.reload(); latest.reload(); history.reload(); siteCov.reload(); orgCov.reload(); onChanged(); };
  if (!s || (latest.loading && !latest.data)) return <Loading cards={2} error={detail.error} />;
  const hasResult = !!a?.summary.groupCounts;
  const current = !viewingPast && isAssessmentCurrent(a);
  const canContinue = !viewingPast && canContinueJourney(a);
  const needsRefresh = !viewingPast && !!a && !canContinue;
  const jump = (id: string) => document.getElementById(id)?.scrollIntoView({ block: 'start' });
  const species = a ? speciesEvidence(a.summary) : null;
  const speciesPanel = a && species && <SpeciesEvidencePanel key={a.id} ev={species} when={current ? null : displayDateTime(a.createdAt)} loading={latest.loading} />;
  const onInputSaved = (inputChanged: boolean) => {
    // 저장 이후 진단 요청이 실패해도 이전 결과를 현재 입력의 진단으로 남기지 않는다.
    if (inputChanged) latest.setData(previous => previous ? { ...previous, stale: true, staleReason: '진단한 뒤 사업장 정보가 바뀌었습니다.' } : previous);
    detail.reload(); onChanged();
  };
  return (
    <div className="page diagnosis-page">
      <PageHead crumb={s.name} title="진단" right={inPanel ? undefined : picker} />
      {(hasResult || inPanel) && <nav className="section-nav" aria-label="진단 내용 바로가기">
        {hasResult && <button onClick={() => jump('diagnosis-summary')}>요약</button>}
        {inPanel && <button onClick={() => jump('diagnosis-map')}>3D 지도</button>}
        {hasResult && <button onClick={() => jump('diagnosis-issues')}>이슈</button>}
        {hasResult && <button onClick={() => jump('diagnosis-basis')}>진단 근거</button>}
        {!viewingPast && <button onClick={() => jump('diagnosis-coverage')}>공시 준비</button>}
        {!!history.data?.length && <button onClick={() => jump('diagnosis-history')}>이력</button>}
      </nav>}
      {pastState === 'loading' && <section className="card" role="status"><Empty icon="chart" title="이전 진단을 불러오는 중입니다" desc="" action={<><Spinner /><button className="mini ghost" onClick={() => setViewId(null)}>최신 진단으로</button></>} /></section>}
      {pastState === 'failed' && <section className="card" role="alert"><Empty icon="chat" title="이전 진단을 불러오지 못했습니다" desc={past.error ?? ''} action={<><button className="mini" onClick={past.reload}>다시 불러오기</button><button className="mini ghost" onClick={() => setViewId(null)}>최신 진단으로</button></>} /></section>}
      {viewingPast && a && <div className="notebox" role="status" style={{ marginBottom: 16 }}><span><b>{displayDateTime(a.createdAt)}에 저장한 이전 진단입니다.</b> 당시 기준 {tableLabels(a.tableVersions)}</span>
        <button className="ghost sm" onClick={() => setViewId(null)}>최신 진단으로</button></div>}
      {!viewingPast && a && <AssessmentFreshnessNote a={a} action={corp ? <button className="ghost sm" onClick={() => jump('diagnosis-input')}>사업 활동 정보 확인</button> : undefined} />}
      {!viewingPast && a && <ReferenceChangeNote a={a} action={corp ? <button className="ghost sm" onClick={() => jump('diagnosis-input')}>다시 진단하러 가기</button> : undefined} />}
      {!viewingPast && latestFailed && <section className="card" role="alert"><Empty icon="chat" title="진단 결과를 불러오지 못했습니다" desc={latest.error} action={<button className="mini" onClick={latest.reload}>다시 불러오기</button>} /></section>}
      {!viewingPast && startingNew && corp && <p className="note" role="status">새 진단을 준비합니다. 사업 활동 정보를 확인한 뒤 저장하고 다시 진단하세요.</p>}
      {!viewingPast && <ActivityCard key={`${JSON.stringify(s)}:${hasResult || latestFailed}:${needsRefresh}`} s={s} editable={corp} hasResult={hasResult || latestFailed} needsRefresh={needsRefresh} initiallyExpanded={startingNew} busy={diagnosing} setBusy={setDiagnosing} onSaved={onInputSaved} onDone={reloadAll} />}
      {hasResult && a ?
        <section className="card hero-card" id="diagnosis-summary">
          <DiagHero counts={a.summary.groupCounts!} when={displayDateTime(a.createdAt)} current={current} level={a.summary.locationLevel} r={coreKm(a)} />
        </section>
        : pastState === 'ready' ? <section className="card"><Empty icon="chart" title="이 진단에는 표시할 결과가 없습니다" desc="" /></section>
        : !viewingPast && !latestFailed && <section className="card"><Empty icon="chart" title="진단 전" desc={corp ? '사업 활동 정보를 확인한 뒤 "저장하고 진단"을 누르세요.' : '고객사가 진단하면 결과를 확인할 수 있습니다.'} /></section>}
      {inPanel && !viewingPast && <div id="diagnosis-map"><HexCard key={`${s.id}:${s.lat}:${s.lng}`} siteId={s.id} assessment={a ?? undefined} /></div>}
      {hasResult && a && <section className="card" id="diagnosis-issues">
          <div className="card-h"><h2>확인할 이슈</h2></div>
              <IssueGroups issues={a.issues} detailLocked={a.issueLimit != null} species={speciesPanel} hideLine={line => isSpeciesSentence(line, species!)} issueAction={canContinue ? i => <Link className="linkbtn" to={journeyUrl('/action', { siteId: s.id, orgId: s.orgId, assessmentId: a.id, issueCode: i.code })}>활동 보기 →</Link> : undefined} />
              {a.legend?.rule && <details className="credit"><summary>그룹을 나누는 기준</summary><p>{RULE_NOTE} {ruleDetail(a.legend.rule)}</p></details>}
        </section>}
      {hasResult && a && <details className="card fold-card" id="diagnosis-basis">
        <summary><strong>{current ? '진단 근거 자세히 보기' : '저장된 진단 근거 자세히 보기'}</strong><span>업종의 잠재 압력 · 위치 민감도</span></summary>
        <div className="grid2 fold-body">
        <section className="card">
          <div className="card-h"><h2>잠재 압력 13개 <Term k="압력" /></h2>
            <IndustryBadges multiIsic={a.summary.industry?.multiIsic} multiActivity={a.summary.industry?.multiActivity} energy={a.summary.industry?.energySource} /></div>
          <PressureGroups pressures={a.pressures} />
          {a.summary.industry?.industryMapping && <IndustryMappingInfo mapping={a.summary.industry.industryMapping} historical />}
          <Src source={a.pressures[0]?.source ?? tableLabels(a.tableVersions)} confidence="MEDIUM" verification="PREDICTED" />
        </section>
        <section className="card">
          <div className="card-h"><h2>위치 민감도 <Term k="위치 민감도" /><small> · 반경 {coreKm(a)} km 기준</small></h2></div>
          <LocationDetail a={a} species={speciesInIssues(a) ? undefined : speciesPanel} />
          <Src source="민감지역: 보호지역 기본 데이터(브이월드 · 국립공원공단) · 보호종: 종 관측 기록" confidence="MEDIUM" verification="PREDICTED" />
        </section>
      </div></details>}
      {!viewingPast && <section className="card" id="diagnosis-coverage">
        <div className="card-h"><h2>공시 준비 · 대응률 <Term k="대응률" /></h2>
          {(!a || canContinue) && <Link className="linkbtn" to={`/report?site=${s.id}&org=${s.orgId}`}>근거 채우기 →</Link>}</div>
        {a && !current ? <p className="note">다시 진단하면 공시 준비 상태가 보입니다.</p> : <div className="grid2 tight">
          <CoverageBars title={`${s.name} 기준`} rows={siteCov.data} error={siteCov.error} errorCode={siteCov.errorCode} />
          <CoverageBars title={`${s.orgName} 전체(사업장 모두)`} rows={orgCov.data} error={orgCov.error} errorCode={orgCov.errorCode} />
        </div>}
      </section>}
      {corp && !viewingPast && <SiteMaterialNote siteId={s.id} orgId={s.orgId} />}
      {!!history.data?.length && <details className="card fold-card" id="diagnosis-history">
        <summary><strong>진단 이력 {history.data.length}건</strong><span>다시 진단해도 이전 결과는 남습니다</span></summary>
        <HistoryTable rows={history.data} latestId={latest.data?.id ?? null} viewId={viewId} onView={id => leaveGuard(() => { setViewId(id === latest.data?.id ? null : id); document.querySelector('.diagnosis-page')?.scrollIntoView({ block: 'start' }); })} />
      </details>}
    </div>
  );
}

/** 진단 이력: 언제, 어떤 기준으로, 결과가 어땠는지. 저장된 값만 보여 준다 */
/** 이 사업장에 연결한 자료. 진단 계산에 쓰지 않는 참고 자료라 결과와 나눠 둔다 */
function SiteMaterialNote({ siteId, orgId }: { siteId: number; orgId: number }) {
  const list = useLoad(() => api.get<MaterialSummary[]>(`/sites/${siteId}/materials`), [siteId]);
  if (!list.data?.length) return null;
  return (
    <section className="card" id="diagnosis-materials">
      <div className="card-h"><h2>이 사업장의 자료 <small>· 참고</small></h2><Link className="linkbtn" to={`/materials?site=${siteId}&org=${orgId}`}>자료 보기 →</Link></div>
      <p className="note" style={{ marginTop: 0 }}>진단 결과에는 반영하지 않습니다.</p>
      <ul className="ev-lines">{list.data.map(m => <li key={m.id}>{KIND_NAME[m.kind]} · {referenceText(m)}</li>)}</ul>
    </section>
  );
}

function HistoryTable({ rows, latestId, viewId, onView }: { rows: AssessmentHistoryRow[]; latestId: number | null; viewId: number | null; onView: (id: number) => void }) {
  return (
    <div className="fold-body hist-rows">
      {rows.map(h => {
        const latest = h.id === latestId;
        const counts = h.groupCounts
          ? `${GROUP_NAME.FIRST} ${h.groupCounts.FIRST ?? 0} · ${GROUP_NAME.CHECK} ${h.groupCounts.CHECK ?? 0} · ${GROUP_NAME.REFERENCE} ${h.groupCounts.REFERENCE ?? 0}` : '결과 없음';
        return (
          <div key={h.id} className={`hist-row ${h.id === (viewId ?? latestId) ? 'on' : ''}`}>
            <div><b className="num">{displayDateTime(h.createdAt)}</b>
              <small>{latest ? '최신' : '이전'}{!h.referenceCurrent && ' · 이전 기준'}{!h.inputCurrent && ' · 이전 입력'}</small></div>
            <div>{counts}<small>위치 민감도 {LOC_NAME[h.locationLevel ?? 'ND'] ?? '-'} · {[...new Set(h.tableLabels)].join(', ') || '기준 자료 정보 없음'}</small></div>
            <button className="linkbtn" onClick={() => onView(h.id)}>{latest ? '최신 보기' : '보기'}</button>
          </div>);
      })}
    </div>
  );
}

/** 진단 요약의 답: 우선 확인 이슈 수를 크게(숫자는 한 번만), 그룹별 수를 한 줄 막대로(크기만 비교하고 순위는 매기지 않는다) */
function DiagHero({ counts, when, current, level, r }: { counts: GroupCounts; when: string; current: boolean; level?: string | null; r: number }) {
  const first = counts.FIRST ?? 0;
  return (
    <Hero big={first} unit="건" tone={first ? 'warn' : 'plain'}
      say={<>우선 확인 이슈 <Term k="확인 우선 그룹" /></>}
      sub={<>위치 민감도: {LOC_NAME[level ?? 'ND'] ?? '-'} / 반경: {r} km / {when} {current ? '진단' : '저장된 진단'}</>}>
      <SplitBar parts={[
        { label: GROUP_NAME.FIRST, n: counts.FIRST ?? 0, cls: 'g-first' }, { label: GROUP_NAME.CHECK, n: counts.CHECK ?? 0, cls: 'g-check' },
        { label: GROUP_NAME.REFERENCE, n: counts.REFERENCE ?? 0, cls: 'g-ref' },
        ...(counts.INCALCULABLE ? [{ label: GROUP_NAME.INCALCULABLE, n: counts.INCALCULABLE, cls: 'g-inc' }] : []),
      ]} />
    </Hero>
  );
}

/** 프레임워크마다 대응률 막대(설명 완료는 따로 적는다) */
function CoverageBars({ title, rows, error, errorCode }: { title: string; rows: Coverage[] | null | undefined; error?: string | null; errorCode?: string }) {
  return (
    <div>
      <div className="lbl">{title}</div>
      {/* 재조회 실패는 이전에 받은 숫자보다 먼저 보인다. 비공개 근거는 열람 제한 이유로 안내한다. */}
      {error ? <p className="note" role="status">{errorCode === PRIVATE_EVIDENCE ? error : `대응률을 불러오지 못했습니다. ${error}`}</p>
      : !rows ? <div className="sk" /> : <div className="bars">{rows.map(c => (
        <div key={c.framework} className="pill" {...infoHint(`근거항목 ${c.total}개 중 ${c.fulfilled}개 충족${c.explained ? ` · 설명 완료 ${c.explained}개` : ''}`, c.name ?? c.framework)}>
          <b>{fwShort(c.framework)}</b><span className="tr"><i style={{ width: `${c.pct}%` }} /></span><em>{c.pct}%</em>
          <small className="muted">{c.fulfilled}/{c.total}{c.explained ? ` · 설명 완료 ${c.explained}` : ''}</small>
        </div>
      ))}</div>}
    </div>
  );
}

/** 사업 활동 정보: 업종(KSIC 11차, 발전업은 발전원), 주요 공정 · 사업장 규모 · 주요 원료 → 저장하고 진단 */
export function ActivityCard({ s, editable, hasResult, needsRefresh, initiallyExpanded = false, busy, setBusy, onSaved, onDone }: {
  s: SiteDetail; editable: boolean; hasResult: boolean; needsRefresh: boolean;
  initiallyExpanded?: boolean;
  /** 진단 요청 중. 이 카드가 새로 그려져도 유지되도록 부모가 가진다 */
  busy: boolean; setBusy: (busy: boolean) => void;
  onSaved: (inputChanged: boolean) => void; onDone: () => void;
}) {
  const ui = useUI();
  const [ind, setInd] = useState<IndustryHit | null>(industryOf(s));
  const [energy, setEnergy] = useState<string | null>(s.energySource);
  const [f, setF] = useState({ processText: s.processText ?? '', materialText: s.materialText ?? '' });
  const [scale, setScale] = useState(scaleInput(s.scaleM2, 'm2'));
  const [scaleUnit, setScaleUnit] = useState<ScaleUnit>('m2');
  const [expanded, setExpanded] = useState(initiallyExpanded || !hasResult || needsRefresh);
  const run = async () => {
    if (busy) return;
    if (!ind) return ui.toast('업종을 선택하세요.');
    if (ind.energyMode === 'select' && !energy) return ui.toast('발전원을 선택하세요.');
    setBusy(true);
    try {
      const scaleM2 = scaleToM2(scale, scaleUnit);
      const processText = f.processText.trim() || null;
      const materialText = f.materialText.trim() || null;
      const inputChanged = ind.code !== s.industryCode || (ind.energyMode === 'select' && energy !== s.energySource)
        || processText !== s.processText || materialText !== s.materialText || scaleM2 !== s.scaleM2;
      await api.put(`/sites/${s.id}`, siteBody(s, {
        industryCode: ind.code, energySource: ind.energyMode === 'select' ? energy : null,
        processText, scaleM2, materialText,
      }));
      onSaved(inputChanged);
      await api.post(`/sites/${s.id}/assessments`);
      ui.toast('진단을 완료했습니다.');
      setExpanded(false);
      document.querySelector('.panel-b.in-panel')?.scrollTo({ top: 0 });
      onDone();
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  const field = (k: keyof typeof f, label: string, ph: string, max: number) => (
    <div className="field"><label htmlFor={`act-${k}`}>{label}</label>
      <input className="inp" id={`act-${k}`} maxLength={max} placeholder={ph} value={f[k]} disabled={!editable} onChange={e => setF(x => ({ ...x, [k]: e.target.value }))} /></div>
  );
  const changeScaleUnit = (unit: ScaleUnit) => {
    try {
      setScale(scaleInput(scaleToM2(scale, scaleUnit), unit));
      setScaleUnit(unit);
    } catch (e) { ui.fail(e); }
  };
  let scalePreview: number | null = null;
  try { scalePreview = scaleToM2(scale, scaleUnit); } catch { /* 입력 중인 값은 저장할 때 검증한다. */ }
  // 저장하지 않은 입력: 메뉴 이동 · 사업장 바꾸기 전에 묻는다(단위만 바꾼 것은 같은 값이라 변경으로 보지 않는다)
  const unsaved = editable && ((ind?.code ?? null) !== (s.industryCode ?? null)
    || (ind?.energyMode === 'select' && energy !== s.energySource)
    || f.processText.trim() !== (s.processText ?? '') || f.materialText.trim() !== (s.materialText ?? '')
    || (scalePreview === null ? scale.trim() !== '' || s.scaleM2 != null : scalePreview !== s.scaleM2));
  useUnsavedChanges(unsaved);
  return (
    <details className="card fold-card activity-card" id="diagnosis-input" open={expanded} onToggle={e => setExpanded(e.currentTarget.open)}>
      <summary><strong>사업 활동 정보</strong><span>{hasResult ? '업종 · 공정 · 규모 · 원료' : '진단에 사용할 업종과 활동 정보'}</span></summary>
      <div className="fold-body form-stack">
      <div className="kvs plain">
        <div className="kv"><span>위치</span><b>{s.regionName ?? '행정동 경계 밖'}</b></div>
        <div className="kv"><span>사업장 면적</span><b>{s.areaHa != null ? `${s.areaHa.toLocaleString()} ha (${(s.areaHa / 100).toLocaleString(undefined, { maximumFractionDigits: 3 })} km²)` : '입력 전'}{s.hasBoundary ? ' · 영역 지정됨' : ''}</b></div>
        {s.activityNote && <div className="kv"><span>활동 내용</span><b>{s.activityNote}</b></div>}
      </div>
      {isLegacyIndustry(s) && !ind && <LegacyIndustryNote action={<small>예전 업종: {s.industryName}</small>} />}
      <IndustryPicker id="diagInd" value={ind} energy={energy} onEnergy={setEnergy} disabled={!editable}
        onChange={v => { setInd(v); if (v?.code !== ind?.code) setEnergy(null); }} />
      {field('processText', '주요 공정', '예: 나프타 분해', 500)}
      <div className="row2">
        <div className="field">
          <label htmlFor="act-scale">사업 활동 규모 <small>선택</small></label>
          <div className="row2">
            <input className="inp num" id="act-scale" inputMode="decimal" maxLength={40} placeholder="예: 1000"
              value={scale} disabled={!editable} onChange={e => setScale(e.target.value)} />
            <select className="inp" aria-label="사업 활동 규모 입력 단위" value={scaleUnit} disabled={!editable}
              onChange={e => changeScaleUnit(e.target.value as ScaleUnit)}>
              <option value="m2">㎡</option><option value="pyeong">평</option>
            </select>
          </div>
          <small className="hint">{scalePreview == null ? '입력한 규모는 ㎡로 저장합니다.' : `저장할 규모: ${scalePreview.toLocaleString(undefined, { maximumFractionDigits: 4 })} ㎡`}</small>
          {s.scaleText && <small className="hint">이전 규모 기록: {s.scaleText}<br />면적으로 자동 환산하지 않습니다.</small>}
        </div>
        {field('materialText', '주요 원료', '예: 나프타 · LPG', 500)}
      </div>
      {editable && <div className="card-f"><button className="primary" disabled={busy || !ind} onClick={run}>
        {busy ? <><Spinner /> 진단 중…</> : hasResult ? '저장하고 다시 진단' : '저장하고 진단'}</button></div>}
      </div>
    </details>
  );
}
