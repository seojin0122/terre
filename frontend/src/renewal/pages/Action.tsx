// 액션: 진단에서 나온 이슈에 맞는 활동 그룹(이슈-활동 대조표)과 난이도 · 기대효과 · 완화 위계(기능명세 18행),
// 난이도 · 효과 기준 정렬과 프로젝트 문의(19행). 왼쪽 목록(이슈 머리 아래 활동 줄)에서 고르면 오른쪽에 설명 · 준비 자료.
// 금액은 보여 주지 않고, 비용 · 기간은 상담에서 안내한다.

import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { api, PRIVATE_EVIDENCE, type ActionGroup, type ActionSort, type Assessment, type Framework, type ReportSummary } from '../lib/api';
import { useAuth } from '../lib/auth';
import { byFw, fwShort, GROUP_NAME, Src, Term, VERIF } from '../lib/format';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { PageHead } from '../layout/Shell';
import { Empty, Loading, PaidBlur } from '../components/Common';
import { SitePicker, useSites } from '../components/SitePicker';
import { AssessmentFreshnessNote, IssueEvidence } from '../components/Diagnosis';
import { InquiryModal } from '../components/Modals';
import { PreparationGuide } from '../components/PreparationGuide';
import { Hero, Meter } from '../components/Hero';
import { Icon } from '../components/Icon';
import { canContinueJourney, clearJourney, journeyUrl, resolveJourney } from '../lib/journey';
import { displayDateTime } from '../lib/dateTime';
import '../styles/journey.css';

const SORTS: [ActionSort, string][] = [['priority', '확인 우선 그룹순'], ['effect', '기대효과 큰 순'], ['difficulty', '난이도 낮은 순']];
/** 난이도 · 기대효과를 점 세 개로 */
const LV3: Record<string, number> = { 낮음: 1, 보통: 2, 높음: 3 };
/** 출처 글에서 같은 조각이 이어 나오면 한 번만 쓴다(예: "dev-v0.6 · dev-v0.6") */
const uniqueParts = (text: string) => text.split(' · ').filter((x, i, arr) => arr.indexOf(x) === i).join(' · ');

export function Action() {
  const { list, sites, site, choose } = useSites();
  if (!list.data) return <Loading cards={1} error={list.error} />;
  if (!site) return (
    <div className="page"><PageHead title="액션" />
      <section className="card"><Empty icon="site" title="사업장 등록이 필요합니다" desc="사업장을 등록하고 진단하면 이슈에 맞는 활동을 확인할 수 있습니다."
        action={<Link className="primary sm" to="/map">지도에서 사업장 등록</Link>} /></section></div>
  );
  return <ActionFor key={site.id} siteId={site.id} siteName={site.name} orgId={site.orgId} picker={<SitePicker sites={sites} site={site} onChoose={choose} />} />;
}

function ActionFor({ siteId, siteName, orgId, picker }: { siteId: number; siteName: string; orgId: number; picker: React.ReactNode }) {
  const { me } = useAuth();
  const ui = useUI();
  const corp = me?.role === 'CORP';
  const [sort, setSort] = useState<ActionSort>('priority');
  const [sp, setSp] = useSearchParams();
  const navigate = useNavigate();
  const preparation = useRef<HTMLElement>(null);
  const latest = useLoad(() => api.get<Assessment | undefined>(`/sites/${siteId}/assessments/latest`), [siteId]);
  const a = latest.data ?? null;
  const canContinue = canContinueJourney(a);
  const generalInquiry = () => ui.openModal(<InquiryModal siteId={siteId}
    initialMessage={`사업장: ${siteName}\n\n프로젝트 진행과 필요한 자료를 상담하고 싶습니다.`} />);
  const plan = useLoad(async () => a && canContinue ? { assessmentId: a.id, value: await api.get<{ groups: ActionGroup[]; source: string; lockedGroups: number | null; lockedIssues: number | null }>(`/assessments/${a.id}/actions?sort=${sort}`) } : null, [a?.id, canContinue, sort]);
  const planData = canContinue && !plan.error && plan.data?.assessmentId === a?.id ? plan.data?.value : null;
  const all = planData?.groups ?? [];
  const selection = a && planData ? resolveJourney(a, all, sp) : null;
  const issue = selection?.issue?.code ?? '';
  const activity = selection?.activity;
  const fws = useLoad(() => api.get<Framework[]>('/frameworks'));
  const available = (fws.data ?? []).map(f => f.code).filter(f => !corp || !me?.frameworks.length || me.frameworks.includes(f)).sort(byFw);
  const fw = available.includes(sp.get('fw') ?? '') ? sp.get('fw')! : available[0];
  const report = useLoad(async () => activity && fw ? { framework: fw, value: await api.get<ReportSummary>(`/reports/summary?framework=${fw}${corp ? '' : `&orgId=${orgId}`}`) } : null, [activity?.code, fw, orgId]);
  const reportData = activity && fw && !report.loading && !report.error && report.data?.framework === fw ? report.data.value : null;
  // 목록을 좁히는 이슈는 고른 활동과 따로 둔다(활동을 눌러도 목록이 줄지 않게). 진단에서 이슈를 들고 오면 그 이슈로 시작한다
  const [only, setOnly] = useState('');
  const [filterContext, setFilterContext] = useState({ issue, activity: activity?.code });
  if (filterContext.issue !== issue || filterContext.activity !== activity?.code) {
    setFilterContext({ issue, activity: activity?.code });
    if (issue && !activity) setOnly(issue);
  }
  useEffect(() => {
    // 넓은 화면은 오른쪽 상세가 늘 보이므로 움직이지 않고, 좁은 화면(상세가 목록 아래)만 상세로 내려간다
    const el = preparation.current;
    if (!activity || !el) return;
    el.focus({ preventScroll: true });
    const top = el.getBoundingClientRect().top;
    if (top < 0 || top > innerHeight - 120) el.scrollIntoView({ block: 'start' });
  }, [activity?.code, issue]);
  if (latest.loading && !a) return <Loading cards={1} />;
  if (latest.error) return <Empty title="진단을 불러오지 못했습니다" desc={latest.error} action={<button className="mini" onClick={latest.reload}>다시 불러오기</button>} />;
  if (!a || !a.summary.groupCounts) return (
    <div className="page"><PageHead crumb={siteName} title="액션" right={<>{picker}{corp && <button className="primary sm" onClick={generalInquiry}>프로젝트 문의</button>}</>} />
      <section className="card"><Empty icon="chart" title="사업장 진단이 필요합니다" desc="진단 결과에 연결된 활동 후보를 확인할 수 있습니다."
        action={<Link className="primary sm" to={journeyUrl('/diagnosis', { siteId, orgId })}>진단 화면 보기</Link>} /></section></div>
  );
  if (!canContinue) return (
    <div className="page action-page"><PageHead crumb={siteName} title="액션" right={<>{picker}{corp && <button className="primary sm" onClick={generalInquiry}>프로젝트 문의</button>}</>} />
      <AssessmentFreshnessNote a={a} action={<Link className="ghost sm" to={journeyUrl('/diagnosis', { siteId, orgId })}>진단 결과 확인</Link>} />
      <section className="card"><Empty icon="chart" title="다시 진단하면 활동 후보가 보입니다"
        desc={corp ? '다시 진단하기 전에도 "프로젝트 문의"로 상담할 수 있습니다.' : undefined} /></section>
    </div>
  );
  // 고를 수 있는 이슈: 활동 추천이 있는 이슈(무료 이용이면 열린 이슈만 온다), 확인 우선 그룹 순서
  const issues = a.issues.filter(i => !i.locked && i.group !== 'NOT_RELEVANT');
  const groups = only ? all.filter(g => g.issueCode === only) : all;
  // 기본 정렬이면 이슈 머리 아래에 묶고(이슈 이름은 머리에 한 번), 다른 정렬은 이슈를 넘어 한 줄로 세운다
  const byIssue = sort === 'priority' && !only;
  const rows = groups.flatMap(g => g.activities.map(x => ({ g, x })));
  // 서버는 활동 그룹 단위로 정렬해 준다. 한 줄로 펼친 뒤에는 활동마다 같은 기준으로 다시 세운다(같으면 받은 순서)
  if (sort === 'difficulty') rows.sort((p, q) => (LV3[p.x.difficulty ?? ''] ?? 9) - (LV3[q.x.difficulty ?? ''] ?? 9));
  else if (sort === 'effect') rows.sort((p, q) => (LV3[q.x.effect ?? ''] ?? 0) - (LV3[p.x.effect ?? ''] ?? 0));
  const issueOrder = [...new Set(groups.map(g => g.issueCode))];
  const context = { siteId, orgId, assessmentId: a.id, issueCode: issue || undefined, activityCode: activity?.code, framework: fw };
  const choose = (issueCode: string, activityCode?: string) => {
    if (!canContinueJourney(a)) return;
    setSp(p => {
    clearJourney(p); p.set('site', String(siteId)); p.set('org', String(orgId));
    if (issueCode) { p.set('assessment', String(a.id)); p.set('issue', issueCode); }
    if (activityCode) p.set('activity', activityCode);
    return p;
    });
  };
  const inquiry = () => {
    if (!canContinueJourney(a)) return;
    ui.openModal(<InquiryModal group={selection?.group?.code} groups={groups} siteId={siteId}
    initialMessage={selection?.issue ? `검토 중인 사업장: ${a.site.name}\n진단: ${displayDateTime(a.createdAt)} / #${a.id}\n이슈: ${selection.issue.name}${activity ? `\n활동 후보: ${activity.name}` : ''}\n\n이 사업장에 적용할 수 있는지와 필요한 자료를 상담하고 싶습니다.` : undefined} />);
  };
  const row = ({ g, x }: { g: ActionGroup; x: ActionGroup['activities'][number] }, showIssue: boolean) => {
    const on = activity?.code === x.code && issue === g.issueCode;
    return (
      <button key={`${g.issueCode}-${g.code}-${x.code}`} className={`act-row ${on ? 'on' : ''}`} aria-pressed={on} onClick={() => choose(g.issueCode, x.code)}>
        <span className="an"><b>{x.name}</b><small>{g.name}{showIssue ? ` · ${g.issueName}` : ''}</small></span>
        <span className="am">{x.mitigationStep ?? '-'}</span>
        <Meter n={LV3[x.difficulty ?? ''] ?? 0} max={3} label={x.difficulty ?? '-'} />
        <Meter n={LV3[x.effect ?? ''] ?? 0} max={3} label={x.effect ?? '-'} tone="good" />
      </button>
    );
  };
  const g0 = selection?.group;
  const verif = VERIF[selection?.issue?.verification ?? 'PREDICTED'];
  return (
    <div className="page action-page">
      <PageHead crumb={a.site.name} title="액션" right={<>{picker}{corp && <button className="primary sm" onClick={inquiry}>프로젝트 문의</button>}</>} />
      {planData && <Hero big={all.length} unit="개" tone={all.length ? 'good' : 'plain'}
        say={all.length ? '진단에 연결된 활동 그룹' : '현재 진단에 연결된 활동이 없습니다.'}
        sub={<>연결된 이슈 {new Set(all.map(g => g.issueCode)).size}건. <Link className="linkbtn" to={journeyUrl('/diagnosis', issue ? context : { siteId, orgId })}>진단 보기</Link></>} />}
      {selection?.invalid && <div className="notebox" role="status">이전 진단에서 선택했거나 현재 열람할 수 없는 이슈입니다. <button className="linkbtn" onClick={() => choose('')}>선택 해제</button></div>}
      <div className="act-tools">
        <select className="sel" value={only} onChange={e => setOnly(e.target.value)} aria-label="이슈로 좁히기">
          <option value="">모든 이슈 ({issues.length})</option>
          {issues.map(i => !i.locked && <option key={i.code} value={i.code}>{i.name}</option>)}
          {(planData?.lockedIssues ?? 0) > 0 && <option disabled>잠긴 이슈 {planData?.lockedIssues}개 (유료 이용)</option>}
        </select>
        <div className="seg" role="group" aria-label="정렬">{SORTS.map(([k, n]) => <button key={k} className={sort === k ? 'on' : ''} onClick={() => setSort(k)}>{n}</button>)}</div>
      </div>
      {plan.error ? <Empty title="활동 후보를 불러오지 못했습니다" desc={plan.error} action={<button className="mini" onClick={plan.reload}>다시 불러오기</button>} /> : plan.loading && !planData ? <div className="sk" /> : groups.length === 0
        ? <Empty title="선택한 조건에 연결된 활동이 없습니다" desc={corp ? '진단 결과를 확인하거나 "프로젝트 문의"로 상담하세요.' : '진단 결과와 선택한 이슈를 확인하세요.'} />
        : <div className="act-split">
          <div className="act-list">
            <div className="act-cols"><span>활동</span><span>완화 위계 <Term k="완화 위계" /></span><span>난이도</span><span>기대효과</span></div>
            {byIssue ? issueOrder.map(code => {
              const head = groups.find(g => g.issueCode === code)!;
              return (
                <section key={code} className="act-issue" aria-label={head.issueName}>
                  <div className="act-ih"><span className={`gname g-${head.issueGroup ?? 'none'}`}><i />{head.issueName}</span><small>{head.issueGroup ? GROUP_NAME[head.issueGroup] : ''}</small></div>
                  {rows.filter(r => r.g.issueCode === code).map(r => row(r, false))}
                </section>
              );
            }) : rows.map(r => row(r, !only))}
            {/* 무료: 잠긴 이슈의 활동 그룹은 흐린 자리표시로(기능명세 17행) */}
            {!only && (planData?.lockedGroups ?? 0) > 0 && <div className="act-locked"><PaidBlur kind="action" title
              what={`잠긴 이슈 ${planData?.lockedIssues}개의 활동 그룹 ${planData?.lockedGroups}개`} /></div>}
          </div>
          <aside className="act-detail" ref={preparation} tabIndex={-1} aria-label="선택 활동과 준비 자료">
            {activity && g0 ? <>
              <div className="ad-h"><small>{g0.name} · {g0.issueName}</small><h2>{activity.name}</h2></div>
              {activity.description && <p className="ad-desc">{activity.description}</p>}
              <dl className="ad-dl">
                <div><dt>완화 위계</dt><dd>{activity.mitigationStep ?? '기재 없음'}</dd></div>
                <div><dt>난이도</dt><dd><Meter n={LV3[activity.difficulty ?? ''] ?? 0} max={3} label={activity.difficulty ?? '기재 없음'} /></dd></div>
                <div><dt>기대효과</dt><dd><Meter n={LV3[activity.effect ?? ''] ?? 0} max={3} label={activity.effect ?? '기재 없음'} tone="good" /></dd></div>
                <div><dt>적용 생태계</dt><dd>{activity.ecosystem ?? '기재 없음'}</dd></div>
                <div><dt>실행 가능 여부</dt><dd>{activity.execAvailable ?? '확인 필요'}</dd></div>
                {selection?.issue && <div><dt>이슈</dt><dd><span className={`gname g-${selection.issue.group ?? 'none'}`}><i />{selection.issue.name} · {GROUP_NAME[selection.issue.group ?? ''] ?? ''}</span> <small className="vnote">{verif} <Term k={verif} /></small></dd></div>}
              </dl>
              {selection?.issue?.evidence?.length ? <details className="more"><summary>이슈 판정 근거<Icon name="chevron" size={15} /></summary>
                <div className="in"><IssueEvidence a={a} lines={selection.issue.evidence} /></div></details> : null}
              <div className="ad-acts">{corp && <button className="ghost" onClick={inquiry}>선택한 활동 문의</button>}<small>선택한 활동은 실행 실적으로 기록되지 않습니다. 공시 근거는 보고서에서 확인하세요.</small></div>
              <div className="ad-prep">
                <div className="ad-prep-h"><h3>준비 자료</h3>
                  <select id="preparation-fw" className="sel" aria-label="준비할 공시 기준" value={fw ?? ''} onChange={e => setSp(p => { p.set('fw', e.target.value); p.delete('evidence'); return p; })}>{available.map(f => <option key={f} value={f}>{fwShort(f)}</option>)}</select></div>
                {reportData ? <PreparationGuide key={`${fw}:${siteId}`} report={reportData} siteId={siteId} onOpenEvidence={r => navigate(journeyUrl('/report', { ...context, evidenceId: r.indicatorId }))} />
                  : report.errorCode === PRIVATE_EVIDENCE ? <Empty icon="file" title="이 계정으로는 공시 준비 항목을 볼 수 없습니다" desc={report.error ?? ''} />
                  : report.error || fws.error ? <Empty title="공시 준비 항목을 불러오지 못했습니다" desc={report.error ?? fws.error ?? ''} action={<button className="mini" onClick={() => { report.reload(); fws.reload(); }}>다시 불러오기</button>} /> : <Loading cards={1} />}
              </div>
            </> : <div className="act-empty"><b>활동을 선택하세요</b><span>설명과 난이도, 공시 준비 자료를 확인할 수 있습니다.</span></div>}
          </aside>
        </div>}
      <div className="act-foot">
        {planData?.source && <Src source={uniqueParts(planData.source)} confidence="MEDIUM" verification="PREDICTED" />}
        <Link className="primary sm" to={journeyUrl('/report', issue ? context : { siteId, orgId, framework: fw })}>공시 근거 보기 →</Link>
      </div>
    </div>
  );
}
