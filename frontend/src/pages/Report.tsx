// 보고서(04 단계). 지도 오른쪽 패널 안에 열린다. 위에서부터
//   공시 기준 탭 · 근거 준비 수준(#54) → 공시 항목별 근거 목록 · 상태 필터(#55) · 근거 입력 · 못 채운 이유 적기(#82)
//   → TNFD LEAP 요약(#66) → 이해상충 고지(#40). 내보내기(#66)는 공시 기준 탭 바로 위
// 고른 공시 기준은 주소 ?framework= 에 둔다. 새로 고쳐도 남고, 아래 구역(#55)도 같은 값을 쓴다.
// 탭은 첫 설정에서 고른 공시 기준. 고른 게 없으면 전체 공시 기준을 보여 준다(기능명세 20행: 보고서에서 대상 프레임워크를 고른다).
// 기업 담당자는 탭 옆 "공시 기준 바꾸기"(#102)로 기준을 바꾼다. 컨설턴트는 보기만 한다.

import { useEffect, useRef, useState, type KeyboardEvent } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, referenceApi, reportApi, type Framework, type Site } from '../lib/api';
import { clearJourney, journeyUrl } from '../lib/journey';
import { hasReportJourney, loadReportJourney, positiveJourneyId, reportEvidenceSelection, reportJourneyQuery, type ReportJourney } from '../lib/reportJourney';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { ConflictNotice } from '../components/ConflictNotice';
import { LoadError } from '../components/LoadError';
import { REPORT_TEXT as T } from '../copy/report';
import { ReportEvidenceList } from './ReportEvidenceList';
import { ReportItemAction } from './ReportItemAction';
import { ReportExport } from './ReportExport';
import { FrameworkPickerModal } from './ReportFrameworkPicker';
import { ReportLeap } from './ReportLeap';
import { ReportReadiness } from './ReportReadiness';
import { ReportCrosswalk } from './ReportCrosswalk';
import { usePageTitle } from './usePageTitle';
import '../styles/report.css';
import '../styles/report-reference.css';

export function Report() {
  usePageTitle(T.title);
  const { me } = useAuth();
  const [sp] = useSearchParams();
  const org = me?.role === 'CORP' ? me.org?.id : sp.get('org');
  // 계정·고객사가 바뀌면 이전 입력 창과 지연 응답도 함께 버린다.
  return <ReportContent key={`${me?.id}:${me?.role}:${org}`} />;
}

function ReportContent() {
  const { me } = useAuth();
  const [sp, setSp] = useSearchParams();
  // TODO(API 협의): 컨설턴트는 지도 화면에서 고른 고객사(?org=) 기준. 기업 담당자는 서버가 자기 기업으로 본다
  const corp = me?.role === 'CORP';
  const org = corp ? null : positiveJourneyId(sp.get('org'));
  const orgId = corp ? me?.org?.id ?? null : org;
  const list = useLoad(`frameworks:${org}`, () => orgId == null ? Promise.resolve({ frameworks: [], all: false }) : loadTabs(org), T.loadError);
  const sites = useLoad(`report-sites:${orgId}`, () => orgId == null ? Promise.resolve([] as Site[]) : api.get<Site[]>('/sites'), '사업장을 불러오지 못했습니다.');
  // TODO(API 협의): 근거 · 못 채운 이유 입력은 기업 담당자만. 컨설턴트는 보기만 한다(#102 와 같은 방식)
  const canInput = me?.role === 'CORP';
  const crossView = sp.get('view') === 'crosswalk';
  // 저장할 때마다 늘린다. 요약 · 목록이 같은 범위(기업, 컨설턴트면 ?org=)로 서버 값을 다시 받는다
  const [rev, setRev] = useState(0);
  // 공시 기준을 바꾼 뒤의 탭 목록. 기업 담당자만 바꾸고, 기업 담당자의 org 는 늘 null 이라 기업이 섞이지 않는다
  // 위 useLoad 를 다시 받으면(loading) 아래 화면이 다시 그려져 진행 중인 내보내기가 지워지므로, 기존 탭을 둔 채 따로 다시 받는다
  const [changed, setChanged] = useState<Tabs | null>(null);
  const [picking, setPicking] = useState(false);
  // 저장을 여러 번 하면 마지막 저장의 다시 받기만 반영한다
  const reloadSeq = useRef(0);
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => { live.current = false; };
  }, []);

  const frameworks = (changed ?? list.data)?.frameworks ?? [];
  const all = !!(changed ?? list.data)?.all;
  // 주소에 없거나 목록에 없는 값이면 첫 번째 탭
  const current = frameworks.find(f => f.code === sp.get('framework')) ?? frameworks[0];
  const frameworkAllowed = !!current && (!sp.has('framework') || frameworks.some(f => f.code === sp.get('framework')));
  const hasFlow = hasReportJourney(sp);
  const flowQuery = reportJourneyQuery(sp);
  const flowKey = JSON.stringify([orgId, flowQuery, !!sites.data, sites.error, frameworkAllowed]);
  const flow = useLoad(`report-flow:${flowKey}`, () => sites.data && !sites.error
    ? loadReportJourney(new URLSearchParams(flowQuery), sites.data, orgId, frameworkAllowed)
    : Promise.resolve(null), '활동 연결을 확인하지 못했습니다.');
  const flowLoading = hasFlow && (list.loading || sites.loading || flow.loading);
  const flowContext = !flowLoading && !flow.error ? flow.data?.context ?? null : null;
  const flowAssessment = !flowLoading && !flow.error ? flow.data?.assessment : null;
  const staleFlow = !!flowAssessment && (flowAssessment.stale !== false || flowAssessment.actionSnapshotAvailable !== true);
  const selectedEvidenceId = !flowLoading && !flow.error ? reportEvidenceSelection(sp, frameworkAllowed, flowContext) : null;
  const clearFlow = () => setSp(prev => clearJourney(new URLSearchParams(prev)), { replace: true });

  const pick = (code: string) =>
    setSp(prev => {
      const next = new URLSearchParams(prev);
      if (code !== prev.get('framework')) clearJourney(next);
      next.set('framework', code);
      next.delete('view');
      return next;
    }, { replace: true });

  const onChanged = (saved: Framework[]) => {
    if (!live.current) return;
    setPicking(false);
    const apply = (next: Tabs) => {
      if (!live.current) return;
      setChanged(next);
      // 보던 탭이 빠졌으면 주소도 새 첫 번째 탭으로 맞춘다(나중에 그 기준을 다시 고르면 갑자기 그 탭으로 가지 않게)
      // 다시 받은 목록이 늦게 와도 그 사이 고른 탭을 덮지 않게, 바꾸는 순간의 주소로 판단한다
      const first = next.frameworks[0]?.code;
      if (first) setSp(prev => {
        if (next.frameworks.some(f => f.code === prev.get('framework'))) return prev;
        const url = new URLSearchParams(prev);
        clearJourney(url);
        url.set('framework', first);
        return url;
      }, { replace: true });
    };
    // 받는 동안에는 저장 응답(바뀐 목록)을 먼저 보인다
    apply({ frameworks: saved, all: false });
    // 요약 · 근거 목록 · LEAP 요약도 새 기준으로 다시 받는다
    setRev(r => r + 1);
    // 탭 목록도 서버에서 다시 받는다. 못 받으면 저장 응답 목록을 그대로 둔다(저장은 이미 성공)
    const seq = ++reloadSeq.current;
    loadTabs(org)
      .then(next => live.current && seq === reloadSeq.current && apply(next))
      .catch(() => {});
  };

  return (
    <section className="page report report-page">
      <div className="page-h"><div><h1>{T.title}</h1></div></div>

      {hasFlow && <ReportJourneyCard loading={flowLoading} error={flow.error ?? sites.error} context={flowContext} framework={current?.code}
        stale={staleFlow} onClear={clearFlow} onRetry={() => { sites.retry(); flow.retry(); }} />}
      {staleFlow && flowAssessment?.site && <p className="notebox warn" role="status">
        다시 진단한 뒤 이슈와 활동을 골라 주세요.{' '}
        <Link className="linkbtn" to={journeyUrl('/diagnosis', { siteId: flowAssessment.site.id, orgId: flowAssessment.site.orgId })}>진단 확인·다시 진단하기</Link>
      </p>}
      {!frameworkAllowed && !list.loading && current && <p className="notebox" role="status">
        고른 공시 기준을 찾을 수 없어 {current.name} 기준을 보여 드립니다.{' '}
        <button type="button" className="linkbtn" onClick={() => pick(current.code)}>선택을 풀고 이 기준 보기</button>
      </p>}

      {orgId == null ? (
        <p className="empty-note">고객사를 먼저 골라 주세요. <Link className="linkbtn" to="/map">지도로</Link></p>
      ) : list.loading ? (
        <div className="empty-note">{T.frameworksLoading}</div>
      ) : list.error ? (
        <LoadError message={list.error} retryLabel={T.retry} onRetry={list.retry} />
      ) : !current ? (
        <div className="empty-note">{T.noFrameworks}</div>
      ) : (
        <>
          {all && <p className="report-meta">{T.allFrameworks}</p>}
          <section className="report-scope" aria-label="보고서와 내보내기 범위">
            <div className="report-scope-heading"><b>{me?.role === 'CORP' ? me.org?.name : sites.data?.find(site => site.orgId === orgId)?.orgName ?? '선택한 기업'}</b><span>기업 전체</span></div>
            <p>지도에서 고른 사업장과 상관없이 모든 사업장을 합친 보고서입니다.</p>
            {sites.loading ? <p role="status">포함된 사업장을 확인하고 있습니다…</p> : sites.error ? <p role="alert">포함 사업장 목록을 확인하지 못했습니다.{' '}
              <button type="button" className="linkbtn" onClick={sites.retry}>다시 확인</button></p> : <details className="report-site-list">
              <summary>포함 사업장 {sites.data?.filter(site => site.orgId === orgId).length ?? 0}곳 · 목록 확인</summary>
              <ul>{sites.data?.filter(site => site.orgId === orgId).map(site => <li key={site.id}>{site.name}</li>)}</ul>
            </details>}
            <ReportExport key={`export:${org}`} framework={current} org={org} />
          </section>
          {/* #66 내보내기(S-16 ①): 보고서 위쪽. 고른 공시 기준 · 범위가 바뀌면 진행을 새로 시작한다 */}
          {/* 기업이 바뀔 때만 새로 그린다. 공시 기준 탭을 바꿔도 진행 중인 내보내기 번호는 기준 · 범위 · 형식별로 남는다 */}
          <div className="report-tabs-row">
            <FrameworkTabs frameworks={frameworks} current={current.code} onPick={pick} crossView={crossView}
              onCross={() => setSp(prev => { const next = new URLSearchParams(prev); next.delete('evidence'); next.set('view', 'crosswalk'); return next; }, { replace: true })}
              onChange={canInput ? () => setPicking(true) : undefined} />
          </div>
          {picking && (
            <FrameworkPickerModal selected={all ? [] : frameworks.map(f => f.code)}
              onClose={() => setPicking(false)} onSaved={onChanged} />
          )}
          <div id="report-tabpanel" role="tabpanel" aria-label={crossView ? '프레임워크 간 지표 대응표' : current.name} className="report-body">
            {crossView ? <ReportCrosswalk key={`crosswalk:${org}`} org={org} corp={canInput} onChange={() => setRev(r => r + 1)} /> : <>
            <ReportReadiness framework={current.code} org={org} rev={rev} />
            <ReportEvidenceList key={`items:${orgId}:${current.code}:${sp.get('site')}:${sp.get('assessment')}:${sp.get('issue')}:${sp.get('activity')}`}
              framework={current.code} org={org} rev={rev} preparingEvidence={selectedEvidenceId} focusReady={!flowLoading}
              evidenceRequested={sp.has('evidence') && frameworkAllowed && (!hasFlow || !!flowContext)}
              renderAction={canInput || me?.role === 'CONSULTANT' ? (it, site, all) => <ReportItemAction item={it} scope={{ org, site }}
                onSaved={() => setRev(r => r + 1)} role={me?.role} items={all} orgName={corp ? me?.org?.name : null} /> : undefined} />
            {/* #66 TNFD LEAP 요약(S-20): 보고서 하단, 이해상충 고지 바로 위 */}
            <ReportLeap org={org} rev={rev} />
            </>}
          </div>
        </>
      )}

      {/* #40 완료 조건: 보고서 화면에는 이해상충 고지가 늘 보인다 */}
      <ConflictNotice />
    </section>
  );
}

/** 선택 이름은 서버에서 확인된 context만 표시한다. */
export function ReportJourneyCard({ loading, error, context, stale, onClear, onRetry, framework }: {
  loading: boolean; error?: string; context: ReportJourney | null; stale: boolean; onClear: () => void; onRetry: () => void; framework?: string;
}) {
  return <section className={`report-journey report-flow${context ? '' : ' report-flow-unavailable'}`} aria-label="지금 보고 있는 이슈와 활동">
    {loading ? <p role="status">활동 연결을 확인하고 있습니다…</p> : error ? <>
      <LoadError message={error} retryLabel={T.retry} onRetry={onRetry} />
      <button type="button" className="linkbtn" onClick={onClear}>선택을 풀고 보고서 보기</button>
    </> : context ? <>
      <b>지금 검토 중</b>
      <p className="report-flow-path">{context.site.name} <span aria-hidden="true">→</span> {context.issueName}{context.activityName && <> <span aria-hidden="true">→</span> {context.activityName} <small>활동 후보</small></>}</p>
      <Link className="linkbtn" to={journeyUrl('/action', { siteId: context.site.id, orgId: context.site.orgId,
        assessmentId: context.assessmentId, issueCode: context.issueCode, activityCode: context.activityCode, framework })}>활동·준비 자료로 돌아가기</Link>
    </> : <>
      <b>{stale ? '예전 진단에서 고른 활동을 풀었습니다' : '고른 활동을 찾을 수 없습니다'}</b>
      <p>{stale ? '다시 진단한 뒤 이슈와 활동을 골라 주세요.' : '진단을 새로 했거나 볼 수 있는 범위가 바뀌었을 수 있습니다.'}</p>
      <button type="button" className="linkbtn" onClick={onClear}>선택을 풀고 보고서 보기</button>
    </>}
  </section>;
}

/** 탭 목록: 기업이 고른 공시 기준. 하나도 없으면 전체 공시 기준(all=true) */
// TODO(API 협의): 고른 게 없을 때 전체 목록을 서버가 /report/frameworks 에서 줄지, 지금처럼 화면이 /frameworks 로 채울지
type Tabs = { frameworks: Framework[]; all: boolean };
async function loadTabs(org: number | null): Promise<Tabs> {
  const mine = await reportApi.frameworks({ org });
  return mine.length ? { frameworks: mine, all: false } : { frameworks: await referenceApi.frameworks(), all: true };
}

/** 공시 기준 탭. 왼쪽 · 오른쪽 화살표로도 옮긴다 */
function FrameworkTabs({ frameworks, current, onPick, crossView, onCross, onChange }: { frameworks: Framework[]; current: string; onPick: (code: string) => void; crossView: boolean; onCross: () => void; onChange?: () => void }) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  const onKey = (e: KeyboardEvent, i: number) => {
    const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
    if (!step) return;
    e.preventDefault();
    const next = (i + step + frameworks.length) % frameworks.length;
    onPick(frameworks[next].code);
    refs.current[next]?.focus();
  };
  return (
    <div className="report-tabs tabs" role="tablist" aria-label={T.tabsLabel}>
      {frameworks.map((f, i) => {
        const on = f.code === current && !crossView;
        return (
          <button key={f.code} ref={el => { refs.current[i] = el; }} type="button" role="tab"
            aria-label={f.name} aria-selected={on} aria-controls="report-tabpanel" tabIndex={on ? 0 : -1}
            onClick={() => onPick(f.code)} onKeyDown={e => onKey(e, i)}>
            {({ TNFD: 'TNFD', GRI101: 'GRI 101', ESRS_E4: 'ESRS E4', CDSB: 'CDSB' } as Record<string, string>)[f.code] ?? f.name}
          </button>
        );
      })}
      <button type="button" role="tab" aria-selected={crossView} aria-controls="report-tabpanel" onClick={onCross}>지표 대응표</button>
      {onChange && <button type="button" className="linkbtn report-change" onClick={onChange}>{T.changeFrameworks}</button>}
    </div>
  );
}
