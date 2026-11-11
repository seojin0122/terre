// 보고서(기업 전체 또는 사업장 하나): 공시 프레임워크 선택 · 근거 준비 수준(기능명세 20행), 근거항목별 충족 · 기업 입력 · 설명 완료(16행 · 대조표 07),
// TNFD LEAP 요약 표(21행), 이해상충 고지(24행), PDF · Excel 내보내기(25행, 유료).

import { DocPickerModal } from '../components/DocRequest';
import { useEffect, useId, useRef, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, ApiError, PRIVATE_EVIDENCE, type ActionGroup, type Assessment, type CrosswalkRow, type Customer, type EvState, type EvStatus, type ExportRow, type Framework, type IndicatorRow, type ReportScope, type ReportSummary, type Site } from '../lib/api';
import { useAuth } from '../lib/auth';
import { byFw, DownloadIcon, EV_CSS, EV_NAME, EV_SOURCE, EXPLAIN_NAME, fwShort, LockIcon, Src, STATUS_CSS, STATUS_NAME, Term } from '../lib/format';
import { infoHint } from '../lib/term';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { PageHead } from '../layout/Shell';
import { ExplainModal, FrameworksModal, InputModal, PlanModal } from '../components/Modals';
import { KIND_NAME, referenceText, relatedMaterials, type MaterialSummary } from '../lib/materials';
import { Empty, Loading, LockNote, Spinner } from '../components/Common';
import { AssessmentFreshnessNote } from '../components/Diagnosis';
import { DocumentEntry } from '../components/DocumentEntry';
import { FileAnalysisHistory } from '../components/FileAnalysisHistory';
import { documentReportUrl, evidenceDocumentUrl } from '../lib/evidenceDocuments';
import { canContinueJourney, journeyUrl } from '../lib/journey';
import { displayDateTime } from '../lib/dateTime';
import { CONFLICT_NOTICE } from '../copy/legal';
import { Hero } from '../components/Hero';
import { Icon } from '../components/Icon';
import '../styles/report.css';

interface ExportJob { id: number; status: string; format: string; message?: string | null }
const STATES: EvState[] = ['SECURED', 'OBTAINABLE', 'CORP_INPUT'];
const STATUSES: EvStatus[] = ['FULFILLED', 'EXPLAINED', 'OPEN'];
const FLOW_KEYS = ['assessment', 'issue', 'activity', 'evidence'] as const;

interface ReportFlow {
  site: Site; assessmentId: number;
  issueCode: string; issueName: string; activityCode?: string; activityName?: string;
}

/** 근거항목 한 칸 = 하나. 충족 → 설명 완료 → 미충족 순으로 채운다. 칸을 누르면 그 근거항목으로, 범례를 누르면 그 상태의 목록으로 */
export function EvidenceBoard({ rows, pickedId, onPickRow, onPick }: { rows: IndicatorRow[]; pickedId?: number; onPickRow: (x: IndicatorRow) => void; onPick: (k: EvStatus) => void }) {
  const sorted = STATUSES.flatMap(k => rows.filter(x => x.status === k));
  const n = (k: EvStatus) => rows.filter(x => x.status === k).length;
  return (
    <>
      <div className="ev-board" role="list" aria-label="근거항목별 준비 상태">{sorted.map((x, i) => (
        <button key={x.indicatorId} role="listitem" className={`ev-cell ${STATUS_CSS[x.status]} ${pickedId === x.indicatorId ? 'picked' : ''}`} style={{ animationDelay: `${Math.min(i, 60) * 25}ms` }}
          aria-current={pickedId === x.indicatorId ? 'true' : undefined}
          data-hint={x.name} data-hint-title={`${x.disclosureCode} · ${STATUS_NAME[x.status]}`} aria-label={`${x.disclosureCode} ${x.name} ${STATUS_NAME[x.status]}`}
          onClick={() => onPickRow(x)} />
      ))}</div>
      <div className="ev-legend">{STATUSES.map(k => <button key={k} onClick={() => onPick(k)}><i className={`ev-cell ${STATUS_CSS[k]}`} />{STATUS_NAME[k]} <b className="num">{n(k)}</b></button>)}</div>
    </>
  );
}

function positiveId(value: string | null) {
  if (!value || !/^[1-9]\d*$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

/** 주소의 보고서 범위. 없으면 기업 전체, 읽을 수 없는 값은 다른 범위로 바꾸지 않고 잘못된 값으로 알린다. 지도의 site 와 별개다 */
export function reportScopeOf(value: string | null) {
  const siteId = positiveId(value);
  return { siteId, invalid: value != null && siteId == null, query: siteId ? `scopeSiteId=${siteId}` : '' };
}

/** 사업장 보고서에서 사업장에 속하지 않은 근거는 기업 공통으로 밝힌다. 기업 전체 보고서는 사업장 이름만 붙인다 */
export function evidenceOwner(e: { siteId: number | null; siteName: string | null }, siteView: boolean) {
  return siteView && e.siteId == null ? '기업 공통' : e.siteName;
}

function clearFlow(params: URLSearchParams) {
  FLOW_KEYS.forEach(key => params.delete(key));
  return params;
}

function reportUrl(params: URLSearchParams) {
  const query = params.toString();
  return `/report${query ? '?' + query : ''}`;
}

export function Report() {
  const { me } = useAuth();
  const [sp] = useSearchParams();
  // 고객사나 공시 기준을 바꾸면 이전 조회·필터·펼침 상태를 함께 비운다.
  const scope = me?.role === 'CORP' ? me.org.id : sp.get('org');
  const flowKey = JSON.stringify(['org', 'scopeSite', 'site', 'fw', ...FLOW_KEYS].map(key => sp.get(key)));
  return <ReportContent key={`${me?.id}:${me?.role}:${me?.org.plan}:${me?.paywall}:${scope}:${flowKey}`} />;
}

function ReportContent() {
  const { me, setMe } = useAuth();
  const ui = useUI();
  const [sp, setSp] = useSearchParams();
  const corp = me?.role === 'CORP';
  const org = sp.get('org');
  const orgQ = !corp && org ? `orgId=${org}` : '';
  const fws = useLoad(() => api.get<Framework[]>('/frameworks'));
  const customers = useLoad(() => (corp ? Promise.resolve([] as Customer[]) : api.get<Customer[]>('/projects/customers')));
  // 온보딩에서 고른 공시 기준을 그대로 쓰고, 고르지 않았으면 모든 기준
  const all = (fws.data ?? []).filter(f => f.indicator_count > 0).map(f => f.code).sort(byFw);
  const mine = corp && me?.frameworks.length ? [...me.frameworks].sort(byFw) : all;
  const fw = sp.get('fw') && mine.includes(sp.get('fw')!) ? sp.get('fw')! : mine[0] ?? 'TNFD';
  const crossView = sp.get('view') === 'crosswalk';
  const documentView = sp.get('view') === 'documents';
  const exportView = sp.get('view') === 'exports';
  const showView = (view: string) => setSp(p => { p.delete('evidence'); p.set('view', view); return p; });
  const scopeParam = sp.get('scopeSite');
  const reportScope = reportScopeOf(scopeParam);
  const rep = useLoad(async () => ((corp || org) && !reportScope.invalid
    ? { framework: fw, orgQ, scopeSiteId: reportScope.siteId, report: await api.get<ReportSummary>(`/reports/summary?framework=${fw}${orgQ ? '&' + orgQ : ''}${reportScope.query ? '&' + reportScope.query : ''}`) }
    : null), [fw, orgQ, reportScope.query, reportScope.invalid]);
  const sites = useLoad(() => (corp || org ? api.get<Site[]>(`/sites${orgQ ? '?' + orgQ : ''}`) : Promise.resolve(null)), [orgQ]);
  const [cls, setCls] = useState<'all' | EvState>('all');
  const [status, setStatus] = useState<'all' | EvStatus>('all');
  const [picked, setPicked] = useState<{ id: number; jump: boolean; open: boolean } | null>(null);
  const evidenceRef = useRef<HTMLElement>(null);
  const r = !rep.error && rep.data?.framework === fw && rep.data.orgQ === orgQ && rep.data.scopeSiteId === reportScope.siteId ? rep.data.report : null;
  const siteView = reportScope.siteId != null;
  const scopeFailed = reportScope.invalid || (siteView && !!rep.error && !rep.loading);
  const showScope = (value: string) => setSp(p => {
    clearFlow(p);
    if (value) p.set('scopeSite', value); else p.delete('scopeSite');
    return p;
  });
  const orgId = corp ? me?.org.id : Number(org);
  const scopeSites = !sites.error && !sites.loading && sites.data && orgId != null
    ? sites.data.filter(s => s.orgId === orgId) : null;
  const siteId = positiveId(sp.get('site'));
  const assessmentId = positiveId(sp.get('assessment'));
  const issueCode = sp.get('issue');
  const activityCode = sp.get('activity');
  const hasFlow = ['assessment', 'issue', 'activity'].some(key => sp.has(key));
  const selectedSite = scopeSites?.find(s => s.id === siteId);
  const frameworkAllowed = !!fws.data && (!sp.has('fw') || mine.includes(sp.get('fw')!));
  const flowKey = JSON.stringify([orgId, org, siteId, assessmentId, issueCode, activityCode, fw]);
  const canReadFlow = !!(hasFlow && selectedSite && assessmentId && issueCode && frameworkAllowed
    && (!org || positiveId(org) === orgId));
  // 주소는 찾을 대상만 지정한다. 소속·최신 진단·열린 이슈·활동 후보를 서버 응답으로 다시 확인한다.
  const flow = useLoad(async () => {
    if (!canReadFlow || !selectedSite) return null;
    const assessment = await api.get<Assessment | undefined>(`/sites/${selectedSite.id}/assessments/latest`);
    if (!assessment || assessment.site.id !== selectedSite.id || assessment.site.orgId !== orgId) {
      return { key: flowKey, context: null, assessment: null };
    }
    if (assessment.id !== assessmentId || !canContinueJourney(assessment)) {
      return { key: flowKey, context: null, assessment };
    }
    const issue = assessment.issues.find(i => !i.locked && i.code === issueCode && i.group !== 'NOT_RELEVANT');
    if (!issue || issue.locked) return { key: flowKey, context: null, assessment };
    if (!activityCode) return { key: flowKey, assessment, context: {
      site: selectedSite, assessmentId: assessment.id, issueCode: issue.code, issueName: issue.name,
    } as ReportFlow };
    const actions = await api.get<{ groups: ActionGroup[] }>(`/assessments/${assessment.id}/actions?sort=priority`);
    const activity = actions.groups.filter(g => g.issueCode === issue.code)
      .flatMap(g => g.activities).find(a => a.code === activityCode);
    const context: ReportFlow | null = activity ? {
      site: selectedSite, assessmentId: assessment.id,
      issueCode: issue.code, issueName: issue.name, activityCode: activity.code, activityName: activity.name,
    } : null;
    return { key: flowKey, context, assessment };
  }, [flowKey, canReadFlow]);
  const flowContext = canReadFlow && !flow.loading && !flow.error && flow.data?.key === flowKey ? flow.data.context : null;
  const flowAssessment = canReadFlow && !flow.loading && !flow.error && flow.data?.key === flowKey ? flow.data.assessment : null;
  const flowLoading = hasFlow && (sites.loading || fws.loading
    || (canReadFlow && (flow.loading || (!flow.error && flow.data?.key !== flowKey))));
  const evidenceId = positiveId(sp.get('evidence'));
  const selectedEvidence = frameworkAllowed && (!hasFlow || !!flowContext) ? r?.indicators.find(x => x.indicatorId === evidenceId) : undefined;
  const highlightSiteId = flowContext?.site.id ?? (!hasFlow ? selectedSite?.id : undefined);
  const actionParams = flowContext ? new URLSearchParams({
    site: String(flowContext.site.id), org: String(flowContext.site.orgId), assessment: String(flowContext.assessmentId),
    issue: flowContext.issueCode, ...(flowContext.activityCode ? { activity: flowContext.activityCode } : {}), fw,
  }) : null;
  useEffect(() => {
    if (fws.data && sp.has('fw') && !mine.includes(sp.get('fw')!)) {
      setSp(p => { clearFlow(p); p.set('fw', fw); return p; }, { replace: true });
    }
  }, [fws.data, fw, mine.join('|'), sp, setSp]);
  useEffect(() => {
    if (selectedEvidence && crossView) setSp(p => { p.delete('view'); return p; }, { replace: true });
  }, [selectedEvidence?.indicatorId, crossView, setSp]);
  const orgName = (corp ? me?.org.name : customers.data?.find(c => String(c.id) === org)?.name)
    ?? scopeSites?.[0]?.orgName ?? '선택한 기업';
  const locked = corp && !!me?.paywall && me?.org.plan !== 'PRO';
  const orgPicker = !corp && (
    <label className="site-pick"><span>고객사</span>
      <select className="sel" value={org ?? ''} onChange={e => setSp(p => { clearFlow(p); p.set('org', e.target.value); p.delete('site'); p.delete('scopeSite'); return p; })}>
        <option value="">고객사 선택</option>
        {(customers.data ?? []).map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
      </select></label>
  );
  if (!corp && !org) return (
    <div className="page report-page"><PageHead title="보고서" right={orgPicker} />
      <section className="card"><Empty icon="chart" title="고객사를 선택하세요" desc="선택한 고객사의 보고서를 확인합니다." /></section>
      <ConflictNotice /></div>
  );
  const list = r ? r.indicators.filter(x => (cls === 'all' || x.state === cls) && (status === 'all' || x.status === status)) : [];
  const groups = byDisclosure(list);
  const filtered = cls !== 'all' || status !== 'all';
  const reset = () => { setCls('all'); setStatus('all'); };
  const pct = (n: number) => (r && r.total ? `${Math.round((n / r.total) * 100)}%` : '산정할 항목 없음');
  const showIndicator = (x: IndicatorRow) => {
    // 걸어 둔 필터에 가려진 항목이면 그 필터만 푼다
    if (cls !== 'all' && x.state !== cls) setCls('all');
    if (status !== 'all' && x.status !== status) setStatus('all');
    setPicked({ id: x.indicatorId, jump: true, open: true });
  };
  const showStatus = (k: EvStatus) => {
    setPicked(null); setCls('all'); setStatus(k);
    evidenceRef.current?.focus({ preventScroll: true });
    evidenceRef.current?.scrollIntoView({ block: 'start' });
  };
  return (
    <div className="page report-page">
      <PageHead crumb={orgName} title="보고서" right={orgPicker} />
      {flowAssessment && !canContinueJourney(flowAssessment) && <AssessmentFreshnessNote a={flowAssessment}
        action={<Link className="ghost sm" to={journeyUrl('/diagnosis', { siteId: flowAssessment.site.id, orgId: flowAssessment.site.orgId })}>진단 결과 확인</Link>} />}
      {hasFlow && <section className={`report-flow ${flowContext ? '' : 'report-flow-unavailable'}`} aria-label="지금 보고 있는 이슈와 활동">
        {flowLoading ? <p role="status">활동 연결을 확인하고 있습니다…</p> : flowContext ? <>
          <b>검토 대상</b>
          <p className="report-flow-path">{flowContext.site.name} <span aria-hidden="true">→</span> {flowContext.issueName}{flowContext.activityName && <> <span aria-hidden="true">→</span> {flowContext.activityName} <small>활동 후보</small></>}</p>
          <Link className="linkbtn" to={`/action?${actionParams}`}>활동과 준비 자료로 돌아가기</Link>
        </> : <>
          <b>{flowAssessment && !canContinueJourney(flowAssessment) ? '이 진단의 활동 선택을 연결할 수 없습니다' : '선택한 이슈 또는 활동을 확인할 수 없습니다'}</b>
          <p>{flowAssessment && !canContinueJourney(flowAssessment) ? '현재 정보로 다시 진단한 뒤 이슈와 활동을 선택하세요.' : '진단 결과와 열람 범위를 확인한 뒤 다시 선택하세요.'}</p>
          <Link className="linkbtn" to={reportUrl(clearFlow(new URLSearchParams(sp)))}>선택 해제 후 보고서 보기</Link>
        </>}
      </section>}
      {/* 범위: 지도에 표시할 사업장(?site=)과 따로 ?scopeSite= 로 고른다. 화면 · PDF · Excel 이 같은 범위를 쓴다 */}
      <section className="report-scope" aria-label="보고서와 내보내기 범위">
        <div className="report-scope-l">
          <label className="report-scope-pick"><b>보고서 범위</b>
            <select className="sel" value={scopeParam ?? ''} onChange={e => showScope(e.target.value)}>
              <option value="">기업 전체</option>
              {scopeSites?.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
              {scopeParam != null && !scopeSites?.some(s => String(s.id) === scopeParam) && <option value={scopeParam}>{r?.scope.siteName ?? '선택한 사업장'}</option>}
            </select></label>
          {scopeSites ? <span className="report-scope-note">{siteView ? '기업 공통 근거 포함' : `사업장 ${scopeSites.length}곳 종합`}</span>
            : sites.error || !sites.loading ? <span role="alert">사업장 목록을 확인하지 못했습니다. <button className="linkbtn" onClick={sites.reload}>다시 확인</button></span>
            : <span role="status">사업장 목록을 확인하고 있습니다…</span>}
        </div>
        <ExportButtons key={`${orgQ}:${fw}:${scopeParam}`} fw={fw} orgQ={orgQ} scopeSiteId={reportScope.siteId} locked={locked} ready={!!r}
          scope={r?.scope ?? null} onNoSites={() => { rep.reload(); sites.reload(); }} />
      </section>
      {r?.scope.currentAssessment === false && <div className="notebox" role="note"><span>이 사업장은 현재 정보로 진단한 결과가 없어 진단으로 채우는 근거가 비어 있습니다.{' '}
        <Link className="linkbtn" to={journeyUrl('/diagnosis', { siteId: r.scope.siteId!, orgId: orgId! })}>진단으로 이동</Link></span></div>}
      <div className="tabs">{mine.map(x => <button key={x} className={x === fw && !crossView && !documentView && !exportView ? 'on' : ''} onClick={() => { setSp(p => { if (x !== fw) clearFlow(p); p.set('fw', x); p.delete('view'); return p; }); reset(); }}>{fwShort(x)}</button>)}
        <button className={crossView ? 'on' : ''} onClick={() => showView('crosswalk')}>지표 대응표</button>
        {corp && <button className={documentView ? 'on' : ''} onClick={() => showView('documents')}>문서 근거 찾기</button>}
        <button className={exportView ? 'on' : ''} onClick={() => showView('exports')}>내보낸 보고서</button>
        {corp && fws.data && <button className="linkbtn" onClick={() => ui.openModal(<FrameworksModal all={fws.data!} onDone={setMe} />)}>공시 기준 변경</button>}</div>
      {scopeFailed ? <Empty icon="chat" title="이 범위의 보고서를 볼 수 없습니다"
        desc={reportScope.invalid ? '사업장 번호를 확인할 수 없습니다.' : rep.error ?? ''}
        action={<><button className="mini" onClick={() => showScope('')}>기업 전체 보기</button>{!reportScope.invalid && <button className="mini ghost" onClick={rep.reload}>다시 불러오기</button>}</>} />
        : crossView ? <CrosswalkView orgQ={orgQ} scopeQuery={reportScope.query} corp={corp} onChange={rep.reload} />
        : exportView ? <ExportHistory orgQ={orgQ} />
        : documentView ? <DocumentEntry corp={corp} siteId={reportScope.siteId ?? siteId} siteName={r?.scope.siteName} />
        : !r ? (rep.loading ? <Loading cards={1} />
        // 비공개 문서 근거가 있어 이 계정에 보이지 않는 보고서: 실패가 아니라 열람 제한이라 다시 불러오기를 두지 않는다
        : rep.errorCode === PRIVATE_EVIDENCE ? <Empty icon="file" title="이 계정으로는 보고서를 볼 수 없습니다" desc={rep.error ?? ''} />
        : <Empty icon="chat" title="보고서를 불러오지 못했습니다" desc={rep.error ?? ''} action={<button className="mini" onClick={rep.reload}>다시 불러오기</button>} />) : <>
        <section className="report-summary" aria-label="공시 준비 요약">
          {r.total ? <Hero big={r.fulfilled} unit={`/${r.total}개 충족`} tone="good"
            say={<>{siteView && r.scope.siteName ? `${r.scope.siteName} · ` : ''}{fwShort(fw)} 근거 준비 현황</>}
            sub={<>대응률 {r.pct}% <Term k="대응률" /></>}>
            <EvidenceBoard rows={r.indicators} pickedId={picked?.id} onPickRow={showIndicator} onPick={showStatus} />
          </Hero> : <Hero big="—" say="이 공시 기준에는 산정할 근거항목이 없습니다." />}
          {/* 기능명세 20행: 근거를 ①이미 확보 ②활동 · 모니터링으로 확보 가능 ③기업 직접 입력으로 나눈 비율 */}
          {r.total > 0 && <div className="report-classes">
            <span>근거 분류 <Term k="근거 분류" /></span>
            <div className="stack" aria-hidden="true">{STATES.map(c => <i key={c} className={`c-${EV_CSS[c]}`} style={{ width: `${(r.counts[c] / r.total) * 100}%` }} />)}</div>
            <ul>{STATES.map(c => <li key={c} {...infoHint(EV_SOURCE[c], EV_NAME[c])}><i className={`c-${EV_CSS[c]}`} />{EV_NAME[c]} <b>{pct(r.counts[c])}</b><small>{r.counts[c]}개</small></li>)}</ul>
          </div>}
        </section>

        <section className="card report-evidence" ref={evidenceRef} tabIndex={-1} aria-label="공시 항목별 근거">
          <div className="card-h"><h2>공시 항목별 근거 <small>· {list.length}개</small></h2>{filtered && <button className="linkbtn" onClick={reset}>필터 초기화</button>}</div>
          {sp.has('evidence') && !selectedEvidence && <p className="report-evidence-unavailable" role="status">선택한 근거항목을 이 공시 기준에서 확인할 수 없습니다.{' '}
            <Link className="linkbtn" to={reportUrl((() => { const params = new URLSearchParams(sp); params.delete('evidence'); return params; })())}>항목 선택 해제</Link></p>}
          <div className="report-filters">
            <div className="seg" role="group" aria-label="충족 상태로 근거 필터">
              <button className={status === 'all' ? 'on' : ''} aria-pressed={status === 'all'} onClick={() => setStatus('all')}>전체</button>
              {STATUSES.map(k => <button key={k} className={status === k ? 'on' : ''} aria-pressed={status === k} onClick={() => setStatus(k)}>{STATUS_NAME[k]}</button>)}
            </div>
            <select className="sel" aria-label="근거 분류로 좁히기" value={cls} onChange={e => setCls(e.target.value as 'all' | EvState)}>
              <option value="all">근거 분류 전체</option>
              {STATES.map(c => <option key={c} value={c}>{EV_NAME[c]} · {r.counts[c]}개</option>)}
            </select>
            <Term k="근거 분류" />
          </div>
          {groups.length > 0 && <div className="ind-cols" aria-hidden="true"><span>근거항목</span><span>근거 분류</span><span>입력</span><span>상태</span></div>}
          {groups.length === 0 && <Empty icon="file" title="선택한 조건에 맞는 근거항목이 없습니다" desc="필터를 변경하거나 초기화하세요." />}
          {groups.map(g => {
            const item = (x: IndicatorRow, kicker?: { code: string; name: string; orig: string | null }) => <IndicatorItem key={x.indicatorId} x={x} kicker={kicker} fw={fwShort(fw)} fwCode={fw} scopeSiteId={reportScope.siteId ?? null} siteView={siteView} canInput={corp} canExplain={corp || !!orgQ} orgQ={orgQ} onSaved={rep.reload}
              preparing={selectedEvidence?.indicatorId === x.indicatorId} preparingSiteId={highlightSiteId} focusReady={!flowLoading}
              picked={picked?.id === x.indicatorId} pickOpen={picked?.id === x.indicatorId && picked.open} jump={picked?.id === x.indicatorId && picked.jump}
              onJumped={() => setPicked(p => p && { ...p, jump: false })} onPickClose={() => setPicked(p => p && { ...p, open: false })} />;
            // 근거항목이 하나인 공시 항목은 묶음 머리를 따로 두지 않고 그 줄 안에 적는다(한 항목이 두 줄로 보이지 않게)
            if (g.items.length === 1) return <div key={g.code} className="disc single"><div className="ind-table">{item(g.items[0], g)}</div></div>;
            // 여러 개인 공시 항목은 펼친 채로 두고 접을 수 있게 한다. 지금 고른 · 준비 중인 근거가 있으면 늘 펼친다
            const focus = g.items.some(x => x.indicatorId === picked?.id || x.indicatorId === selectedEvidence?.indicatorId);
            return <DisclosureGroup key={g.code} g={g} focus={focus}>{g.items.map(x => item(x))}</DisclosureGroup>;
          })}
        </section>
        <details className="report-leap" open>
          <summary>TNFD LEAP 요약</summary>
          <p className="note">{r.leap.basis} <Term k="LEAP" /></p>
          <dl>{r.leap.stages.map(st => <div key={st.code}>
            <dt><b>{st.code}</b> {st.name}</dt>
            <dd><span>TNFD 공시 항목</span>{st.disclosures.length ? st.disclosures.join(', ') : '연결된 항목 없음'}</dd>
            <dd><span>준비 상태</span>{st.total ? `${st.fulfilled} / ${st.total}개 충족` : '집계할 항목 없음'}</dd>
            <dd><span>확인된 값</span>{st.value ?? '데이터 없음'}</dd>
          </div>)}</dl>
          {fw !== 'TNFD' && <p className="note">이 요약은 TNFD LEAP 단계로 구성했습니다. {fwShort(fw)}의 항목 구성과는 차이가 있습니다.</p>}
        </details>
        {locked && <LockNote what="PDF 보고서 · Excel 근거표 내보내기" />}
      </>}
      <ConflictNotice />
    </div>
  );
}

/**
 * 이해상충 고지(기능명세 24행): 보고서 화면에 늘 보인다(이용약관 제4조의2와 같은 문구).
 * 화면에는 "이해상충 고지" 이름표 없이 사실 문장만 둔다(처음 보는 사람이 막히지 않게). 이름은 읽어 주기용 aria-label 과 약관 조 제목에 남긴다
 */
function ConflictNotice() {
  return <div className="notebox conflict" role="note" aria-label="이해상충 고지"><span>{CONFLICT_NOTICE}</span></div>;
}

/** 근거항목이 여러 개인 공시 항목 묶음. 처음에는 펼쳐 두고(모두 채워야 하는 목록이라 숨기지 않는다) 사용자가 접을 수 있다 */
function DisclosureGroup({ g, focus, children }: { g: { code: string; name: string; orig: string | null; items: IndicatorRow[] }; focus: boolean; children: ReactNode }) {
  const [open, setOpen] = useState(true);
  const shown = open || focus;
  const bodyId = useId();
  return (
    <div className={`disc ${shown ? '' : 'folded'}`}>
      <button className="disc-h" aria-expanded={shown} aria-controls={bodyId} onClick={() => setOpen(!shown)}>
        <b>{g.code}</b><span {...infoHint(g.orig, '공시 항목 원문')}>{g.name}</span>
        <span className="muted num">{g.items.filter(x => x.fulfilled).length}/{g.items.length}</span>
        <Icon name="chevron" size={14} />
      </button>
      {shown && <div className="ind-table" id={bodyId}>{children}</div>}
    </div>
  );
}

/** 근거항목을 공시 항목(공시 번호)으로 묶는다. 받은 순서(대조표 순서)를 지킨다 */
function byDisclosure(items: IndicatorRow[]) {
  const out: { code: string; name: string; orig: string | null; items: IndicatorRow[] }[] = [];
  for (const x of items) {
    const code = x.disclosureCode ?? x.code;
    let g = out.find(o => o.code === code);
    if (!g) { g = { code, name: x.disclosureName ?? x.name, orig: x.disclosureNameOrig, items: [] }; out.push(g); }
    g.items.push(x);
  }
  return out;
}

const INPUT_NAME: Record<string, string> = { text: '글 입력', number: '숫자 입력', file: '근거 파일' };

function IndicatorItem({ x, kicker, fw, fwCode, scopeSiteId, siteView, canInput, canExplain, orgQ, onSaved, preparing, preparingSiteId, focusReady, picked, pickOpen, jump, onJumped, onPickClose }:
  { x: IndicatorRow; kicker?: { code: string; name: string; orig: string | null }; fw: string; fwCode: string; scopeSiteId: number | null; siteView: boolean; canInput: boolean; canExplain: boolean; orgQ: string; onSaved: () => void; preparing: boolean; preparingSiteId?: number; focusReady: boolean; picked: boolean; pickOpen: boolean; jump: boolean; onJumped: () => void; onPickClose: () => void }) {
  const ui = useUI();
  const [open, setOpen] = useState(preparing);
  // 칸을 눌러 펼친 줄은 다음 칸으로 넘어가면 접힌다(직접 펼친 줄은 그대로). 같은 순간에 접고 펼쳐야 옮긴 자리가 밀리지 않는다
  const shown = open || pickOpen || (preparing && focusReady);
  const bodyId = useId();
  const cardRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!preparing || !focusReady) return;
    const frame = requestAnimationFrame(() => {
      buttonRef.current?.focus({ preventScroll: true });
      cardRef.current?.scrollIntoView({ block: 'start' });
    });
    return () => cancelAnimationFrame(frame);
  }, [preparing, focusReady]);
  // 위쪽 칸을 눌러 왔을 때 한 번만 옮긴다. 필터를 바꿨다 돌아와 줄이 다시 그려져도 움직이지 않는다
  useEffect(() => {
    if (!jump) return;
    const frame = requestAnimationFrame(() => {
      buttonRef.current?.focus({ preventScroll: true });
      const card = cardRef.current, group = card?.closest('.disc');
      // 공시 제목이 함께 보이게 묶음 머리에서 멈춘다. 같은 묶음의 앞 줄이 길면 그 줄로 바로 간다
      const nearHead = card && group && card.getBoundingClientRect().top - group.getBoundingClientRect().top < innerHeight / 2;
      (nearHead ? group : card)?.scrollIntoView({ block: 'start' });
      onJumped();
    });
    return () => cancelAnimationFrame(frame);
  }, [jump]);
  return (
    <div ref={cardRef} className={`ind2 ${shown ? 'open' : ''} ${preparing ? 'report-preparing' : ''} ${picked ? 'picked' : ''}`}>
      <button ref={buttonRef} className="ind2-h" aria-expanded={shown} aria-controls={bodyId} onClick={() => { if (pickOpen) onPickClose(); setOpen(!shown); }}>
        <span className="nm">{kicker && <span className="kicker" {...infoHint(kicker.orig, '공시 항목 원문')}><b>{kicker.code}</b>{kicker.name}</span>}{x.name}
          {x.siteScoped && !siteView && <small>사업장 {x.sites.filter(s => s.fulfilled).length}/{x.sites.length}</small>}
          {siteView && !x.siteScoped && (x.rule === 'corp' || x.rule === 'monitor') && <small>기업 공통</small>}
          {preparing && <small className="report-preparing-label">준비 중인 근거</small>}</span>
        <span className="ic">{EV_NAME[x.state]}</span>
        <span className="it">{x.rule === 'corp' && x.inputType ? INPUT_NAME[x.inputType] ?? '' : ''}</span>
        <span className={`sd ${STATUS_CSS[x.status]}`}><i />{STATUS_NAME[x.status]}</span>
        <Icon name="chevron" size={15} />
      </button>
      {shown && <div className="ind2-b" id={bodyId}>
        {x.hint && x.hint !== '입력 완료' && <p className="ind-hint">{x.hint}</p>}
        {x.guide && <div className="guide"><b>입력 안내</b>{x.guide}</div>}
        <div className="kvs plain">
          <div className="kv"><span>근거 분류</span><b>{EV_NAME[x.state]} <small>· {EV_SOURCE[x.state]}</small></b></div>
          {x.rule === 'corp' && x.inputType && INPUT_NAME[x.inputType] && <div className="kv"><span>입력 방식</span><b>{INPUT_NAME[x.inputType]}</b></div>}
          {x.supplyChannel && <div className="kv"><span>근거 확보 경로</span><b>{x.supplyChannel}</b></div>}
          {x.leapStage && <div className="kv"><span>TNFD LEAP 단계</span><b>{x.leapStage}</b></div>}
        </div>
        {x.siteScoped ? <>
          <p className="note">{siteView ? '사업장별 입력 항목입니다. 이 사업장의 근거로 판정합니다.' : '사업장별 입력 항목입니다. 모든 사업장의 근거가 충족되면 기업 전체가 충족으로 표시됩니다.'}</p>
          {x.sites.length === 0 && <p className="muted">사업장을 등록하면 사업장마다 입력할 수 있습니다.</p>}
          {x.sites.map(st => (
            <div key={st.siteId} className={`site-state ${preparing && preparingSiteId === st.siteId ? 'report-preparing-site' : ''}`}>
              <div className="ss-h"><b>{st.siteName}</b>{preparing && preparingSiteId === st.siteId && <span className="report-preparing-label">검토 중인 사업장</span>}<span className={`st ${STATUS_CSS[st.status]}`}>{STATUS_NAME[st.status]}</span></div>
              {x.evidence.filter(e => e.siteId === st.siteId).map(e => <EvidenceLine key={e.id} e={e} siteView={siteView} indicatorId={x.indicatorId} framework={fwCode} />)}
              {st.explanation && !st.fulfilled && <ExplanationBox ex={st.explanation} />}
              {(canInput || (canExplain && !st.fulfilled)) && <div className="btns left">
                {canInput && <button className="mini" onClick={() => ui.openModal(<InputModal row={x} framework={fw} site={st} onSaved={onSaved} />)}>{st.fulfilled ? '근거 수정' : '근거 입력'}</button>}
                {canInput && x.rule === 'corp' && !st.fulfilled && <button className="mini ai-btn" onClick={() => ui.openModal(<DocPickerModal siteId={st.siteId} siteName={st.siteName} framework={fwCode} />)}><Icon name="sparkle" size={13} />문서에서 근거 찾기</button>}
                {canExplain && !st.fulfilled && <button className="mini ghost" onClick={() => ui.openModal(<ExplainModal row={x} framework={fw} orgQ={orgQ} site={st} onSaved={onSaved} />)}>{st.explanation ? '설명 수정' : '사유 또는 추정값 입력'}</button>}
              </div>}
            </div>
          ))}
        </> : <>
          {x.explanation && !x.fulfilled && <ExplanationBox ex={x.explanation} common={siteView} />}
          {x.evidence.length === 0 && !x.explanation && <p className="muted">등록된 근거가 없습니다.</p>}
          {x.evidence.map(e => <EvidenceLine key={e.id} e={e} siteView={siteView} indicatorId={x.indicatorId} framework={fwCode} />)}
          {siteView && ((canInput && x.rule === 'corp') || (canExplain && !x.fulfilled)) && <p className="note">여기에 입력한 근거와 사유는 기업 전체에 함께 적용됩니다.</p>}
          {(canInput && x.rule === 'corp') || (canExplain && !x.fulfilled) ? <div className="btns left">
            {canInput && x.rule === 'corp' && <button className="mini" onClick={() => ui.openModal(<InputModal row={x} framework={fw} onSaved={onSaved} />)}>{x.fulfilled ? '근거 수정' : '근거 입력'}</button>}
            {canInput && x.rule === 'corp' && !x.fulfilled && <button className="mini ai-btn" onClick={() => ui.openModal(<DocPickerModal siteId={scopeSiteId} framework={fwCode} />)}><Icon name="sparkle" size={13} />문서에서 근거 찾기</button>}
            {canExplain && !x.fulfilled && <button className="mini ghost" onClick={() => ui.openModal(<ExplainModal row={x} framework={fw} orgQ={orgQ} onSaved={onSaved} />)}>{x.explanation ? '설명 수정' : '사유 또는 추정값 입력'}</button>}
          </div> : null}
        </>}
        <MaterialHint code={x.code} />
      </div>}
    </div>
  );
}

/** 이 공시 항목에 참고가 되는 사업장 자료. 판정 규칙이 정해지기 전이라 대응률에 넣지 않는다 */
function MaterialHint({ code }: { code: string }) {
  const { me } = useAuth();
  const list = useLoad(() => (me?.role === 'CORP' ? api.get<MaterialSummary[]>('/site-materials') : Promise.resolve([] as MaterialSummary[])), [me?.role]);
  const related = relatedMaterials(code, list.data ?? []);
  if (!related.length) return null;
  return (
    <p className="note material-hint">참고할 사업장 자료가 있습니다. 대응률에는 반영되지 않습니다.
      {related.map(m => <span key={m.id}> <Link className="linkbtn" to={`/materials?site=${m.siteId}&org=${m.orgId}&kind=${m.kind}`}>{m.siteName} · {KIND_NAME[m.kind]} · {referenceText(m)}</Link></span>)}</p>
  );
}

export function EvidenceLine({ e, siteView, indicatorId, framework }: { e: IndicatorRow['evidence'][number]; siteView: boolean; indicatorId: number; framework: string }) {
  const ui = useUI();
  const { me } = useAuth();
  const owner = evidenceOwner(e, siteView);
  const documentUrl = me?.role === 'CORP' ? evidenceDocumentUrl(e) : null;
  const attachedUrl = me?.role === 'CORP' && e.uploadId != null
    ? `/evidence/files/${e.uploadId}?${documentReportUrl({ framework, indicatorId, siteId: e.siteId }).split('?')[1]}` : null;
  return (
    <div className="evd">
      <div>{e.valueText ?? (e.fileName ? '(파일만 첨부)' : '')}
        {e.fileName && <> · 파일: {e.uploadId ? <a href={`/api/v1/renewal/uploads/${e.uploadId}/file`} onClick={event => { event.preventDefault(); api.download(`/uploads/${e.uploadId}/file`, e.fileName ?? 'download').catch(ui.fail); }}>{e.fileName}</a> : e.fileName}</>}</div>
      <Src source={`${owner ? owner + ' · ' : ''}${e.sourceLabel ?? ''}`} confidence={e.confidence} verification={e.verification} />
      {documentUrl && <Link className="linkbtn" to={documentUrl}>근거 문서 보기{e.pageRef ? ` · ${e.pageRef}` : ''}</Link>}
      {!documentUrl && attachedUrl && <Link className="linkbtn" to={attachedUrl}>첨부 문서 보기</Link>}
      {e.uploadId != null && e.fileName && <FileAnalysisHistory uploadId={e.uploadId} fileName={e.fileName}
        indicatorId={indicatorId} siteId={e.siteId} siteName={e.siteName} />}
    </div>
  );
}

function ExplanationBox({ ex, common }: { ex: NonNullable<IndicatorRow['explanation']>; common?: boolean }) {
  return (
    <div className="explain"><b>설명 완료 · {EXPLAIN_NAME[ex.kind] ?? ex.kind}{common ? ' · 기업 공통' : ''}</b>
      {ex.kind === 'ESTIMATE' && <span>추정값: <b>{ex.estimateValue}</b></span>}
      {ex.kind === 'ESTIMATE' && ex.method ? <><span>산출 방법: {ex.method}</span><span>가정: {ex.assumption}</span></>
        : <span>{ex.kind === 'ESTIMATE' ? `산출 방법 · 가정: ${ex.reason}` : ex.reason}</span>}
      {ex.plan && <small>개선 계획: {ex.plan}</small>}</div>
  );
}

function ExportButtons({ fw, orgQ, scopeSiteId, locked, ready, scope, onNoSites }: { fw: string; orgQ: string; scopeSiteId: number | null; locked: boolean; ready: boolean; scope: ReportScope | null; onNoSites: () => void }) {
  const ui = useUI();
  const { me } = useAuth();
  const [busy, setBusy] = useState<string | null>(null);
  // 서버가 사업장 삭제를 먼저 확인했으면 현재 조회 결과만 막는다. 새 조회나 재진입의 결과로 다시 판단한다.
  const [rejectedScope, setRejectedScope] = useState<ReportScope | null>(null);
  const noSites = scope?.siteCount === 0 || (rejectedScope != null && (scope == null || rejectedScope === scope));
  const noteId = useId();
  const active = useRef(false);
  useEffect(() => { active.current = true; return () => { active.current = false; }; }, []);
  const run = async (fmt: 'PDF' | 'XLSX') => {
    if (busy || !ready || noSites) return;
    setBusy(fmt);
    try {
      const job = await api.post<ExportJob>(`/reports/exports${orgQ ? '?' + orgQ : ''}`, { framework: fw, format: fmt, ...(scopeSiteId ? { scopeSiteId } : {}) });
      for (let i = 0; i < 60; i++) {
        if (!active.current) return;
        const s = await api.get<ExportJob>(`/reports/exports/${job.id}`);
        if (!active.current) return;
        if (s.status === 'DONE') { await api.download(`/reports/exports/${job.id}/file`, `Terre_${fw}.${fmt.toLowerCase()}`); ui.toast('내보낸 시점의 데이터로 파일을 만들었습니다'); return; }
        if (s.status === 'FAILED') { ui.toast(s.message ?? '파일을 만들지 못했습니다'); return; }
        await new Promise(r => setTimeout(r, 1000));
      }
      if (active.current) ui.toast('파일 생성이 지연되고 있습니다. 끝나면 내보낸 보고서에서 받을 수 있습니다.');
    } catch (e) {
      if (!active.current) return;
      if (e instanceof ApiError && e.status === 409 && e.code === 'REPORT_EXPORT_NO_SITE') {
        setRejectedScope(scope); onNoSites(); return;
      }
      // 화면이 들고 있는 내 정보(/me)가 오래됐어도 서버 판단을 따른다: 402 면 유료 안내
      if (e instanceof ApiError && e.status === 402) ui.openModal(<PlanModal />); else ui.fail(e);
    } finally { if (active.current) setBusy(null); }
  };
  return (
    <div className="report-export">
      <div className="exports inline">
        <button className="dl" disabled={!!busy || !ready || noSites} aria-describedby={noSites ? noteId : undefined} onClick={() => run('PDF')}>{busy === 'PDF' ? <><Spinner /> 만드는 중…</> : 'PDF 보고서 내려받기'} {locked ? <span className="paid"><LockIcon />유료</span> : <DownloadIcon />}</button>
        <button className="dl" disabled={!!busy || !ready || noSites} aria-describedby={noSites ? noteId : undefined} onClick={() => run('XLSX')}>{busy === 'XLSX' ? <><Spinner /> 만드는 중…</> : 'Excel 근거표 내려받기'} {locked ? <span className="paid"><LockIcon />유료</span> : <DownloadIcon />}</button>
      </div>
      {noSites && <p className="note" id={noteId} role="status">등록된 사업장이 없어 새 보고서를 만들 수 없습니다.{' '}
        {me?.role === 'CORP' ? <Link className="linkbtn" to="/map">지도에서 사업장 등록</Link> : '해당 기업 담당자에게 사업장 등록을 요청하세요.'}</p>}
    </div>
  );
}

/** 내보낸 보고서: 최근 20건. 파일은 만든 시점의 값으로 고정되어 있어 지금 보고서와 달라도 그대로 받는다 */
function ExportHistory({ orgQ }: { orgQ: string }) {
  const ui = useUI();
  const { data, error, reload } = useLoad(() => api.get<ExportRow[]>(`/reports/exports${orgQ ? '?' + orgQ : ''}`), [orgQ]);
  const download = async (row: ExportRow) => {
    try { await api.download(`/reports/exports/${row.id}/file`, `Terre_${row.framework}.${row.format.toLowerCase()}`); }
    catch (e) { if (e instanceof ApiError && e.status === 402) ui.openModal(<PlanModal />); else ui.fail(e); }
  };
  const statusName = (s: string) => (s === 'DONE' ? '완료' : s === 'FAILED' ? '실패' : '만드는 중');
  return (
    <section className="card">
      <div className="card-h"><h2>내보낸 보고서 <small>· 최근 20건</small></h2><button className="linkbtn" onClick={reload}>새로 고침</button></div>
      <p className="note" style={{ marginTop: 0 }}>파일은 만든 시점의 값으로 고정됩니다. 이후 근거나 기준 자료가 바뀌어도 내용이 달라지지 않습니다.</p>
      {!data ? <Loading error={error} cards={1} /> : data.length === 0 ? <Empty icon="file" title="내보낸 보고서가 없습니다" desc="보고서 위쪽에서 PDF나 Excel을 만들면 여기에 남습니다." /> :
        <table className="tbl"><thead><tr><th>만든 시각</th><th>공시 기준</th><th>범위</th><th>형식</th><th>상태</th><th /></tr></thead>
          <tbody>{data.map(x => <tr key={x.id}>
            <td className="num">{displayDateTime(x.createdAt)}</td><td>{fwShort(x.framework)}</td>
            <td>{x.scopeType === 'SITE' ? x.scopeSiteName ?? '사업장' : x.scopeType === 'ORGANIZATION' ? '기업 전체' : '범위 저장 전 보고서'}</td>
            <td>{x.format === 'XLSX' ? 'Excel' : x.format}</td>
            <td>{statusName(x.status)}{x.status === 'FAILED' && x.message && <small className="muted"><br />{x.message}</small>}</td>
            <td className="r">{x.status === 'DONE' && <button className="linkbtn" onClick={() => void download(x)}>내려받기</button>}</td>
          </tr>)}</tbody></table>}
    </section>
  );
}

/**
 * 프레임워크 간 지표 대응표(기능명세 23행): 대조표 07 의 공식 대응(TNFD–GRI, TNFD–ESRS)을 근거항목끼리 잇고 충족 상태를 함께 보인다.
 * 한 근거항목에 기업이 넣은 근거는 이어진 기업 입력 근거항목에 그대로 넣을 수 있다(재사용)
 */
function CrosswalkView({ orgQ, scopeQuery, corp, onChange }: { orgQ: string; scopeQuery: string; corp: boolean; onChange: () => void }) {
  const ui = useUI();
  const query = [orgQ, scopeQuery].filter(Boolean).join('&');
  const { data, error, reload } = useLoad(() => api.get<CrosswalkRow[]>(`/reports/crosswalk${query ? `?${query}` : ''}`), [query]);
  if (!data) return <Loading error={error} />;
  const reuse = async (row: CrosswalkRow, targets: CrosswalkRow['links']) => {
    try {
      const res = await api.post<{ indicatorId: number; code: string; ok: boolean; message: string }[]>(
        `/evidence/indicators/${row.indicatorId}/reuse${orgQ ? `?${orgQ}` : ''}`, { targetIds: targets.map(t => t.indicatorId) });
      const ok = res.filter(x => x.ok).length;
      ui.toast(`${ok}개 근거항목에 반영했습니다.${ok < res.length ? ` 반영하지 못한 항목 ${res.length - ok}개: ${res.filter(x => !x.ok).map(x => x.message)[0]}` : ''}`);
      reload(); onChange();
    } catch (e) { ui.fail(e); }
  };
  const groups = [...new Set(data.map(d => d.framework))];
  return (
    <section className="card">
      <div className="card-h"><h2>공시 기준별 지표 대응표 <small>· 공식 TNFD–GRI 및 TNFD–ESRS 대응표 기준</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>공시 기준 사이에 연결되는 근거항목을 확인합니다. 근거항목이 등록되지 않은 대응(예: ESRS 2 GOV-1)은 참조용으로 표시합니다.
        기업이 직접 입력한 근거는 입력 방식에 맞는 기업 공통 항목에 복사할 수 있습니다. 사업장별 근거항목은 복사 대상에서 제외됩니다.</p>
      {groups.map(g => (
        <div key={g} className="cw-group"><div className="lbl">{fwShort(g)}</div>
          {data.filter(d => d.framework === g).map(d => {
            const targets = d.links.filter(l => l.rule === 'corp' && !l.siteScoped && l.status !== 'FULFILLED');
            return (
              <div key={d.indicatorId} className="cw-row">
                <div className="cw-head"><span><b>{d.disclosureCode}</b> {d.name}</span>{d.status && <span className={`st ${STATUS_CSS[d.status]}`}>{STATUS_NAME[d.status]}</span>}</div>
                {d.links.map(l => (
                  <div key={l.indicatorId} className="cw-link"><span className="cw-fw">{fwShort(l.framework)}</span><b>{l.disclosureCode}</b> {l.name}
                    {l.status && <span className={`st ${STATUS_CSS[l.status]}`}>{STATUS_NAME[l.status]}</span>}</div>))}
                {d.crosswalk && <small className="muted">대조표의 대응: {d.crosswalk}</small>}
                {d.unresolved.length > 0 && <small className="muted">근거항목 미등록: {d.unresolved.join(', ')}</small>}
                {corp && d.hasInput && d.rule === 'corp' && targets.length > 0 &&
                  <div><button className="mini" onClick={() => reuse(d, targets)}>연결된 {targets.length}개 항목에 근거 복사</button></div>}
              </div>
            );
          })}</div>))}
    </section>
  );
}
