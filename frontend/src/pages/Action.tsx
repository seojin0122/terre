import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { api, referenceApi, type Site } from '../lib/api';
import { actionApi } from '../lib/actionApi';
import { ACTION_GROUP_NAME, ACTION_SORTS, canUseActions, clearActionSelection, inquiryMessage, openActionIssues, resolveActionSelection, visibleActionGroups, type ActionGroup, type ActionSort } from '../lib/actionPanel';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { journeyUrl } from '../lib/journey';
import { defaultJourneySite, selectedJourneySite } from '../lib/journeySite';
import { ActionInquiry } from '../components/ActionInquiry';
import { LoadError } from '../components/LoadError';
import { PreparationGuide } from '../components/PreparationGuide';
import { usePageTitle } from './usePageTitle';
import '../styles/action.css';
import '../styles/action-parity.css';

export function Action() {
  usePageTitle('액션');
  const { me } = useAuth();
  const [sp] = useSearchParams();
  const list = useLoad(`action-sites:${me?.id}:${me?.org?.id}`, () => api.get<Site[]>('/sites'), '사업장 목록을 불러오지 못했습니다.');
  const sites = list.data ?? [];
  const site = me?.role === 'CORP' ? selectedJourneySite(sp, sites.filter(site => site.orgId === me.org?.id))
    : sp.has('site') ? sites.find(s => String(s.id) === sp.get('site') && (!sp.has('org') || String(s.orgId) === sp.get('org')))
    : sp.has('org') ? sites.find(s => String(s.orgId) === sp.get('org')) : sites[0];
  const selectingDefault = me?.role === 'CORP' && defaultJourneySite(sp, sites, me.org?.id) != null;
  return <section className="page action-page">
    {list.loading ? <p className="empty-note">사업장을 불러오는 중…</p> : list.error ? <LoadError message={list.error} retryLabel="다시 시도" onRetry={list.retry} />
      : !site ? <p className="empty-note">{selectingDefault ? '사업장을 선택하고 있습니다…' : sites.length ? '선택한 기업과 사업장을 확인할 수 없습니다. 지도에서 다시 골라 주세요.' : '사업장을 먼저 등록해 주세요.'} <Link className="linkbtn" to="/map">지도로</Link></p> : <>
        <ActionFor key={`${me?.id}:${site.id}:${site.orgId}`} site={site} />
      </>}
  </section>;
}

function ActionFor({ site }: { site: Site }) {
  const { me } = useAuth();
  const corp = me?.role === 'CORP';
  const [sp, setSp] = useSearchParams();
  const navigate = useNavigate();
  const [sort, setSort] = useState<ActionSort>('priority');
  const latest = useLoad(`action-latest:${site.id}`, () => actionApi.latest(site.id), '진단을 불러오지 못했습니다.');
  const a = latest.data;
  const current = canUseActions(a, site.id, site.orgId);
  const plan = useLoad(`action-plan:${a?.id}:${current}:${sort}`, () => a && current ? actionApi.plan(a.id, sort) : Promise.resolve(null), '활동 후보를 불러오지 못했습니다.');
  const groups = a && current && plan.data ? visibleActionGroups(a, plan.data) : [];
  const selected = a && current && plan.data ? resolveActionSelection(a, groups, sp, site.id, site.orgId) : null;
  const shown = selected?.issue ? groups.filter(g => g.issueCode === selected.issue!.code) : groups;
  const [inquiry, setInquiry] = useState<{ groups: ActionGroup[]; group?: string; message: string;
    assessmentId?: number; issueCode?: string; activityCode?: string; messageForGroup?: (group?: ActionGroup) => string } | null>(null);
  const prep = useRef<HTMLElement>(null);
  const frameworks = useLoad(`action-frameworks:${me?.id}:${me?.frameworks?.join(',')}`, async () => {
    const all = await referenceApi.frameworks();
    return all.filter(f => !corp || !me?.frameworks?.length || me.frameworks.includes(f.code));
  }, '공시 기준을 불러오지 못했습니다.');
  const fw = frameworks.data?.find(f => f.code === sp.get('framework')) ?? frameworks.data?.[0];
  const activity = selected?.activity;
  const context = { siteId: site.id, orgId: site.orgId, assessmentId: a?.id,
    issueCode: selected?.issue?.code, activityCode: activity?.code, framework: fw?.code };
  const selectedActivityCode = activity?.code;
  const preparation = useLoad(`action-preparation:${site.id}:${fw?.code}:${activity?.code}:${current}`, () =>
    current && activity && fw ? actionApi.preparation(fw.code, corp ? undefined : site.orgId) : Promise.resolve(null), '공시 준비 항목을 불러오지 못했습니다.');
  useEffect(() => { if (selectedActivityCode) { prep.current?.scrollIntoView({ block: 'start' }); prep.current?.focus({ preventScroll: true }); } }, [selectedActivityCode, selected?.issue?.code]);
  const baseParams = () => new URLSearchParams({ site: String(site.id), org: String(site.orgId) });
  const choose = (issue: string, activityCode?: string) => {
    if (!current || !a) return;
    setSp(prev => {
      const next = clearActionSelection(new URLSearchParams(prev));
      next.set('site', String(site.id)); next.set('org', String(site.orgId));
      if (issue) { next.set('assessment', String(a.id)); next.set('issue', issue); }
      if (activityCode) next.set('activity', activityCode);
      return next;
    });
  };
  const generalInquiry = () => setInquiry({ groups: [], message: inquiryMessage(site.name) });
  const contextualInquiry = (group?: ActionGroup) => {
    if (!a || !current) { generalInquiry(); return; }
    const issue = group ? openActionIssues(a).find(i => i.code === group.issueCode) : selected?.issue;
    const initialGroup = group?.code ?? selected?.group?.code;
    const initialActivity = group ? null : activity;
    setInquiry({ groups: shown, group: group?.code ?? selected?.group?.code,
      assessmentId: a.id, issueCode: issue?.code, activityCode: group ? undefined : activity?.code,
      messageForGroup: candidate => inquiryMessage(site.name, a,
        candidate ? openActionIssues(a).find(row => row.code === candidate.issueCode) : issue,
        candidate?.code === initialGroup && candidate?.issueCode === issue?.code ? initialActivity : null),
      message: inquiryMessage(site.name, a, issue, group ? null : activity) });
  };
  let body;
  if (latest.loading) body = <p className="empty-note">진단을 불러오는 중…</p>;
  else if (latest.error) body = <LoadError message={latest.error} retryLabel="다시 시도" onRetry={latest.retry} />;
  else if (!a) body = <p className="empty-note">진단을 먼저 해 주세요. <Link className="linkbtn" to={`/diagnosis?${baseParams()}`}>진단으로</Link></p>;
  else if (!current) body = <div className="notebox" role="status"><b>다시 진단하면 활동 후보가 보입니다.</b>
    <p>{a.staleReason || '지금 사업장 정보와 활동 후보를 확인하려면 다시 진단해 주세요.'}</p>
    <Link className="linkbtn" to={`/diagnosis?${baseParams()}`}>진단 확인·다시 진단하기</Link>
    {corp && <p>일반 프로젝트 상담은 지금도 문의할 수 있습니다.</p>}</div>;
  else body = <>
    <ol className="journey-steps" aria-label="이슈에서 공시까지"><li className={selected?.issue ? 'done' : 'current'}>1. 이슈 확인</li><li className={activity ? 'done' : selected?.issue ? 'current' : ''}>2. 활동 후보 선택</li><li className={activity ? 'current' : ''}>3. 준비 자료 확인</li><li>4. 공시 근거 입력</li></ol>
    {selected?.invalid && <p className="notebox" role="status">예전 진단에서 고른 것이거나 지금 볼 수 없는 이슈입니다. <button type="button" className="linkbtn" onClick={() => choose('')}>다시 고르기</button></p>}
    <section className="journey-context" aria-label="이슈와 활동의 연결"><b>{site.name}{selected?.issue ? ` · ${selected.issue.name}` : ' · 확인할 이슈를 선택하세요'}</b>
      {selected?.issue && <><div className="chips"><GroupBadge code={selected.issue.group} /><span className="vtag p">Potential · 사업장 진단</span></div>
        {selected.issue.evidence.length > 0 && <details><summary>이슈가 나온 근거 확인</summary><ul>{selected.issue.evidence.map((line, i) => <li key={i}>{line}</li>)}</ul></details>}</>}
      <Link className="linkbtn" to={`/diagnosis?${baseParams()}`}>지도와 사업장 진단 다시 보기 →</Link>
    </section>
    <section className="card" aria-label="추천 활동 그룹">
      <div className="sortbar"><label className="site-pick"><span>이슈</span><select className="sel" aria-label="이슈 고르기" value={selected?.issue?.code ?? ''} onChange={e => choose(e.target.value)}><option value="">모든 이슈 ({openActionIssues(a).length}개)</option>
        {openActionIssues(a).map(i => <option key={i.code} value={i.code}>{i.name}</option>)}
        {!!plan.data?.lockedIssues && <option disabled>잠긴 이슈 {plan.data.lockedIssues}개 (유료 이용)</option>}</select></label>
      <span>활동 그룹 {shown.length}개</span><div className="seg" role="group" aria-label="활동 정렬">{ACTION_SORTS.map(s => <button type="button" key={s.code} className={sort === s.code ? 'on' : ''} aria-pressed={sort === s.code} onClick={() => setSort(s.code)}>{s.name}</button>)}</div></div>
      <p className="rule-note">완화 위계 <span className="term" title="자연 영향을 줄이는 차례입니다: 회피(피하기) → 저감(줄이기) → 복원(되살리기) → 재생 → 전환, 그리고 이를 받치는 기반 활동입니다." aria-label="완화 위계 설명">?</span> · 난이도 · 기대효과를 보고 골라 주세요.</p>
      {plan.loading ? <p className="empty-note">활동 후보를 불러오는 중…</p> : plan.error ? <LoadError message={plan.error} retryLabel="다시 시도" onRetry={plan.retry} />
        : !shown.length ? <p className="empty-note">추천할 활동이 없습니다. 프로젝트 문의로 적용 가능 여부를 상담할 수 있습니다.</p>
        : <div className="grp-grid">{shown.map(g => <ActionGroupCard key={`${g.issueCode}:${g.code}`} group={g} selected={selected?.issue?.code === g.issueCode ? activity?.code : undefined}
          onChoose={code => choose(g.issueCode, code)} onInquiry={corp ? () => contextualInquiry(g) : undefined} />)}</div>}
      {!selected?.issue && !!plan.data?.lockedGroups && <div className="action-locked" aria-label="잠긴 활동 그룹">잠긴 이슈 {plan.data.lockedIssues}개의 활동 그룹 {plan.data.lockedGroups}개는 유료 이용 시 확인할 수 있습니다.</div>}
      {plan.data?.source && <span className="src" title={plan.data.source}><em className="p" title="업종 · 위치 기반 값, 추정값, 미검증 자기보고">Potential</em><em className="c-medium">신뢰도 보통</em><span className="s">{plan.data.source}</span></span>}
    </section>
    {activity && <section className="card preparation-section" ref={prep} tabIndex={-1} aria-label="선택 활동과 준비 자료"><div className="card-h"><h2>검토할 활동 · {activity.name}</h2></div>
      <p>{activity.description}</p><div className="kvs plain"><div className="kv"><span>적용 생태계</span><b>{activity.ecosystem ?? '기재 없음'}</b></div><div className="kv"><span>실행 가능 여부</span><b>{activity.execAvailable ?? '확인 필요'}</b></div></div>
      <p className="note">여기서 고른 활동은 검토용이며, 실행 기록으로 남지 않습니다.</p>
      {corp && <button type="button" className="ghost" onClick={() => contextualInquiry()}>선택한 이슈·활동으로 상담 준비</button>}
      {frameworks.loading ? <p>공시 기준을 불러오는 중…</p> : frameworks.error ? <LoadError message={frameworks.error} retryLabel="다시 시도" onRetry={frameworks.retry} /> : !fw ? <p>준비할 공시 기준이 없습니다.</p> : <>
        <div className="preparation-framework-picker"><label htmlFor="preparation-fw">준비할 공시 기준</label><select id="preparation-fw" className="sel" value={fw.code} onChange={e => setSp(prev => { const next = new URLSearchParams(prev); next.set('framework', e.target.value); next.delete('evidence'); return next; })}>{frameworks.data?.map(f => <option key={f.code} value={f.code}>{f.code === 'GRI101' ? 'GRI 101' : f.code}</option>)}</select></div>
        {preparation.loading ? <p>공시 준비 항목을 불러오는 중…</p> : preparation.error ? <LoadError message={preparation.error} retryLabel="다시 시도" onRetry={preparation.retry} /> : preparation.data && <PreparationGuide key={`${fw.code}:${site.id}`} report={preparation.data} siteId={site.id}
          onOpenEvidence={row => navigate(journeyUrl('/report', { ...context, evidenceId: row.indicatorId }))} />}
      </>}
    </section>}
    <div className="next-step"><span>공시를 위해 준비한 자료와 부족한 근거를 정리하세요.</span><Link className="primary sm" to={journeyUrl('/report', context)}>공시 근거 채우기 →</Link></div>
  </>;
  return <>
    <div className="page-h"><div><h1>액션</h1></div><div className="page-r">{corp && <button type="button" className="primary sm" onClick={current ? () => contextualInquiry() : generalInquiry}>{current ? '프로젝트 문의하기' : '일반 프로젝트 상담 문의'}</button>}</div></div>
    {body}
    {inquiry && <ActionInquiry key={`${a?.id}:${current}`} siteId={site.id} groups={current ? inquiry.groups : []} group={current ? inquiry.group : undefined}
      assessmentId={current ? inquiry.assessmentId : undefined} issueCode={current ? inquiry.issueCode : undefined} activityCode={current ? inquiry.activityCode : undefined}
      messageForGroup={current ? inquiry.messageForGroup : undefined}
      initialMessage={current ? inquiry.message : inquiryMessage(site.name)} contactName={me?.name ?? ''} email={me?.email ?? ''} onClose={() => setInquiry(null)} />}
  </>;
}

export function ActionGroupCard({ group: g, selected, onChoose, onInquiry }: {
  group: ActionGroup; selected?: string; onChoose: (code: string) => void; onInquiry?: () => void;
}) {
  return <article className="grp">
    <div className="grp-h"><div><b>{g.name}</b><div className="grp-meta"><span className="chip ev">{g.issueName} 대응</span><GroupBadge code={g.issueGroup} /></div></div></div>
    {g.activities.length > 1 && <div className="grp-i"><div className="chips">{g.steps.map(step => <span key={step} className="chip mstep">{step}</span>)}{g.difficulty && <span className="chip">가장 쉬운 난이도 {g.difficulty}</span>}{g.effect && <span className="chip">가장 큰 기대효과 {g.effect}</span>}</div></div>}
    {g.activities.map(x => <div key={x.code} className="grp-i"><div className="t"><span>{x.name}</span></div><div className="chips">
      {x.mitigationStep && <span className="chip mstep" aria-label={`완화 위계: ${x.mitigationStep}`}>{x.mitigationStep}</span>}
      {x.difficulty && <span className="chip" aria-label={`난이도: ${x.difficulty}`}>난이도 {x.difficulty}</span>}{x.effect && <span className="chip" aria-label={`기대효과: ${x.effect}`}>기대효과 {x.effect}</span>}</div>
      {x.ecosystem && <span className="eco">생태계 · {x.ecosystem}</span>}{x.description && <p className="desc">{x.description}</p>}
      <div className="activity-next"><button type="button" className={selected === x.code ? 'primary sm' : 'mini'} aria-pressed={selected === x.code} onClick={() => onChoose(x.code)}>{selected === x.code ? '선택됨 · 준비 자료 보는 중' : '이 활동 검토 · 준비 자료 보기'}</button></div>
    </div>)}{onInquiry && <div className="grp-f"><button type="button" className="ghost" onClick={onInquiry}>이 활동으로 문의하기</button></div>}
  </article>;
}

function GroupBadge({ code }: { code?: string | null }) {
  const tones: Record<string, string> = { FIRST: 'hi', CHECK: 'mid', REFERENCE: 'lo', INCALCULABLE: 'nd' };
  return <span className={`lvb ${code ? tones[code] ?? 'na' : 'none'}`}>{code ? ACTION_GROUP_NAME[code] ?? code : '예전 기준'}</span>;
}
