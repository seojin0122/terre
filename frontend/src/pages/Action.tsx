import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { api, referenceApi, type Site } from '../lib/api';
import { actionApi } from '../lib/actionApi';
import { ACTION_GROUP_NAME, ACTION_SORTS, canUseActions, clearActionSelection, inquiryMessage, openActionIssues, resolveActionSelection, visibleActionGroups, type ActionGroup, type ActionSort } from '../lib/actionPanel';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { changeJourneySite, journeyUrl } from '../lib/journey';
import { defaultJourneySite, selectedJourneySite } from '../lib/journeySite';
import { ActionInquiry } from '../components/ActionInquiry';
import { LoadError } from '../components/LoadError';
import { PreparationGuide } from '../components/PreparationGuide';
import { usePageTitle } from './usePageTitle';
import '../styles/action.css';

export function Action() {
  usePageTitle('액션');
  const { me } = useAuth();
  const [sp, setSp] = useSearchParams();
  const list = useLoad(`action-sites:${me?.id}:${me?.org?.id}`, () => api.get<Site[]>('/sites'), '사업장 목록을 불러오지 못했습니다.');
  const sites = list.data ?? [];
  const site = me?.role === 'CORP' ? selectedJourneySite(sp, sites.filter(site => site.orgId === me.org?.id))
    : sp.has('site') ? sites.find(s => String(s.id) === sp.get('site') && (!sp.has('org') || String(s.orgId) === sp.get('org')))
    : sp.has('org') ? sites.find(s => String(s.orgId) === sp.get('org')) : sites[0];
  const selectingDefault = me?.role === 'CORP' && defaultJourneySite(sp, sites, me.org?.id) != null;
  const chooseSite = (id: number) => setSp(prev => {
    const selected = sites.find(s => s.id === id);
    return selected ? changeJourneySite(new URLSearchParams(prev), selected) : prev;
  });
  return <section className="page action-page">
    <h1 className="page-title">액션</h1><p className="page-desc">이슈에 맞는 활동을 검토하고 공시에 필요한 자료를 준비합니다.</p>
    {list.loading ? <p className="empty-note">사업장을 불러오는 중…</p> : list.error ? <LoadError message={list.error} retryLabel="다시 시도" onRetry={list.retry} />
      : !site ? <p className="empty-note">{selectingDefault ? '사업장을 선택하고 있습니다…' : sites.length ? '선택한 기업과 사업장을 확인할 수 없습니다. 지도에서 다시 골라 주세요.' : '사업장을 먼저 등록해 주세요.'} <Link className="linkbtn" to="/map">지도로</Link></p> : <>
        <label className="action-site">사업장<select className="sel" value={site.id} onChange={e => chooseSite(Number(e.target.value))}>
          {sites.map(s => <option key={s.id} value={s.id}>{me?.role === 'CORP' ? '' : `${s.orgName} / `}{s.name}</option>)}</select></label>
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
    <ol className="action-steps" aria-label="이슈에서 공시까지"><li>이슈 확인</li><li>활동 후보 선택</li><li>준비 자료 확인</li><li>공시 근거 입력</li></ol>
    {selected?.invalid && <p className="notebox" role="status">예전 진단에서 고른 것이거나 지금 볼 수 없는 이슈입니다. <button type="button" className="linkbtn" onClick={() => choose('')}>다시 고르기</button></p>}
    {selected?.issue && <section className="action-context"><h2>{selected.issue.name}</h2><span>{ACTION_GROUP_NAME[selected.issue.group]} / Potential · 사업장 진단</span>
      {selected.issue.evidence.length > 0 && <details><summary>이슈가 나온 근거 확인</summary><ul>{selected.issue.evidence.map((line, i) => <li key={i}>{line}</li>)}</ul></details>}</section>}
    <section className="action-results" aria-label="추천 활동 그룹">
      <label>이슈<select className="sel" value={selected?.issue?.code ?? ''} onChange={e => choose(e.target.value)}><option value="">모든 이슈</option>
        {openActionIssues(a).map(i => <option key={i.code} value={i.code}>{i.name}</option>)}
        {!!plan.data?.lockedIssues && <option disabled>잠긴 이슈 {plan.data.lockedIssues}개 (유료 이용)</option>}</select></label>
      <div className="action-buttons" role="group" aria-label="활동 정렬">{ACTION_SORTS.map(s => <button type="button" key={s.code} className="mini" aria-pressed={sort === s.code} onClick={() => setSort(s.code)}>{s.name}</button>)}</div>
      <p>완화 위계, 난이도, 기대효과를 보고 골라 주세요.</p>
      {plan.loading ? <p className="empty-note">활동 후보를 불러오는 중…</p> : plan.error ? <LoadError message={plan.error} retryLabel="다시 시도" onRetry={plan.retry} />
        : !shown.length ? <p className="empty-note">추천할 활동이 없습니다. 프로젝트 문의로 적용 가능 여부를 상담할 수 있습니다.</p>
        : <div className="action-groups">{shown.map(g => <ActionGroupCard key={`${g.issueCode}:${g.code}`} group={g} selected={selected?.issue?.code === g.issueCode ? activity?.code : undefined}
          onChoose={code => choose(g.issueCode, code)} onInquiry={corp ? () => contextualInquiry(g) : undefined} />)}</div>}
      {!selected?.issue && !!plan.data?.lockedGroups && <div className="action-locked" aria-label="잠긴 활동 그룹">잠긴 이슈 {plan.data.lockedIssues}개의 활동 그룹 {plan.data.lockedGroups}개는 유료 이용 시 확인할 수 있습니다.</div>}
      {plan.data?.source && <p className="hint">출처: {plan.data.source}</p>}
    </section>
    {activity && <section className="action-selection" ref={prep} tabIndex={-1} aria-label="선택 활동과 준비 자료"><h2>검토할 활동: {activity.name}</h2>
      <p>{activity.description}</p><p>적용 생태계: {activity.ecosystem ?? '기재 없음'} / 실행 가능 여부: {activity.execAvailable ?? '확인 필요'}</p>
      <p>여기서 고른 활동은 검토용이며, 실행 기록으로 남지 않습니다.</p>
      {corp && <button type="button" className="btn" onClick={() => contextualInquiry()}>선택한 이슈·활동으로 상담 준비</button>}
      {frameworks.loading ? <p>공시 기준을 불러오는 중…</p> : frameworks.error ? <LoadError message={frameworks.error} retryLabel="다시 시도" onRetry={frameworks.retry} /> : !fw ? <p>준비할 공시 기준이 없습니다.</p> : <>
        <label>준비할 공시 기준<select className="sel" value={fw.code} onChange={e => setSp(prev => { const next = new URLSearchParams(prev); next.set('framework', e.target.value); next.delete('evidence'); return next; })}>{frameworks.data?.map(f => <option key={f.code} value={f.code}>{f.name}</option>)}</select></label>
        {preparation.loading ? <p>공시 준비 항목을 불러오는 중…</p> : preparation.error ? <LoadError message={preparation.error} retryLabel="다시 시도" onRetry={preparation.retry} /> : preparation.data && <PreparationGuide key={`${fw.code}:${site.id}`} report={preparation.data} siteId={site.id}
          onOpenEvidence={row => navigate(journeyUrl('/report', { ...context, evidenceId: row.indicatorId }))} />}
        <Link className="linkbtn" to={journeyUrl('/report', context)}>공시 근거 목록 열기 →</Link>
      </>}
    </section>}
  </>;
  return <>
    {corp && <button type="button" className="btn primary" onClick={current ? () => contextualInquiry() : generalInquiry}>{current ? '프로젝트 문의하기' : '일반 프로젝트 상담 문의'}</button>}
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
  return <article className="action-group"><h3>{g.name}</h3><p>{g.issueName} 대응 / {ACTION_GROUP_NAME[g.issueGroup ?? ''] ?? g.issueGroupName ?? '그룹 정보 없음'}</p>
    {g.activities.length > 1 && <p className="hint">완화 위계: {g.steps.join(', ') || '기재 없음'} / 가장 쉬운 난이도: {g.difficulty ?? '기재 없음'} / 가장 큰 기대효과: {g.effect ?? '기재 없음'}</p>}
    <ul>{g.activities.map(x => <li key={x.code}><h4>{x.name}</h4><p>완화 위계: {x.mitigationStep ?? '기재 없음'} / 난이도: {x.difficulty ?? '기재 없음'} / 기대효과: {x.effect ?? '기재 없음'}</p>
      {x.ecosystem && <p className="hint">생태계: {x.ecosystem}</p>}{x.description && <p>{x.description}</p>}
      <button type="button" className="mini" aria-pressed={selected === x.code} onClick={() => onChoose(x.code)}>{selected === x.code ? '선택됨: 준비 자료 보는 중' : '이 활동 검토·준비 자료 보기'}</button>
    </li>)}</ul>{onInquiry && <button type="button" className="btn" onClick={onInquiry}>이 활동으로 문의하기</button>}
  </article>;
}
