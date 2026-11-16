// 기업 담당자 홈: 로그인하면 지도보다 먼저 보이는 화면. 내 정보와 핵심 숫자, 지도 → 진단 → 액션 → 보고서 흐름, 내 사업장을 보여 준다.
// 숫자는 모두 서버 값(사업장 목록 · 공시 준비 요약)으로 센다. 액션은 진행 여부를 저장하지 않으므로 '완료'를 붙이지 않는다.

import { useEffect, useState, type CSSProperties } from 'react';
import { Link } from 'react-router';
import { api, type Coverage, type Framework, type Site } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { fwShort, ROLE_NAME, siteIssueText, siteLocText, siteTone } from '../lib/format';
import { journeyUrl } from '../lib/journey';
import { Icon } from '../components/Icon';
import { useJobs } from '../components/JobsDock';
import { STATUS_TEXT, working } from '../lib/docai';
import { useReducedMotion } from '../lib/useReducedMotion';
import { DiagnosisEntryButton } from '../components/DiagnosisEntry';
import { notificationBusy } from '../lib/jobNotifications';

/** "2026-11-02 17:47:29+09" → "11월 2일" */
const dayText = (iso: string | null | undefined) => {
  const m = iso ? /^(\d{4})-(\d{2})-(\d{2})/.exec(iso) : null;
  return m ? `${+m[2]}월 ${+m[3]}일` : null;
};
const todayText = () => {
  const d = new Date();
  return `${d.getMonth() + 1}월 ${d.getDate()}일 ${'일월화수목금토'[d.getDay()]}요일`;
};

/** 숫자를 0 부터 실제 값까지 짧게 올린다. 움직임 줄이기를 켠 사용자에게는 바로 실제 값 */
function CountUp({ value }: { value: number }) {
  const reducedMotion = useReducedMotion();
  const [shown, setShown] = useState(() => reducedMotion ? value : 0);
  useEffect(() => {
    if (reducedMotion) return;
    let raf = 0;
    const start = performance.now();
    const tick = (t: number) => {
      const k = Math.min(1, (t - start) / 650);
      setShown(Math.round(value * (1 - Math.pow(1 - k, 3))));
      if (k < 1) raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [value, reducedMotion]);
  return <>{reducedMotion ? value : shown}</>;
}

interface Step { icon: string; title: string; tint: string; to: string; text: string; done: boolean; cta: string }

export function Home() {
  const { me } = useAuth();
  const { jobs } = useJobs();
  const sites = useLoad(() => api.get<Site[]>('/sites'));
  const fws = useLoad(() => api.get<Framework[]>('/frameworks'));
  // 공시 기준은 /frameworks 순서(TNFD 먼저)로, 내가 고른 것만
  const mine = (fws.data ?? []).filter(f => me?.frameworks.includes(f.code));
  const lead = mine[0]?.code ?? null;
  const cov = useLoad(async () => (lead ? api.get<Coverage>(`/reports/summary?framework=${encodeURIComponent(lead)}`) : null), [lead]);
  if (!me) return null;

  const list = sites.data ?? [];
  const current = list.filter(s => s.priorityFirst != null);
  const high = current.filter(s => s.locationLevel === 'HIGH').length;
  const first = current.reduce((a, s) => a + (s.priorityFirst ?? 0), 0);
  const before = list.filter(s => siteTone(s) === 'none').length;
  const old = list.filter(s => siteTone(s) === 'old').length;
  const latest = current.map(s => s.lastAssessedAt ?? '').sort().pop() || null;
  // 단계 단추가 열 사업장: 우선 확인 이슈가 가장 많은 곳, 없으면 첫 사업장
  const top = [...current].sort((a, b) => (b.priorityFirst ?? 0) - (a.priorityFirst ?? 0))[0] ?? list[0];
  const at = (path: string) => (top ? journeyUrl(path, { siteId: top.id, orgId: top.orgId }) : path);

  const steps: Step[] = [
    {
      icon: 'map', title: '지도', tint: 'var(--m-map)', to: at('/map'), done: list.length > 0,
      text: list.length ? `사업장 ${list.length}곳 등록` : '지도에서 사업장 위치를 등록합니다', cta: list.length ? '' : '사업장 등록',
    },
    {
      icon: 'activity', title: '진단', tint: 'var(--m-diag)', to: at('/diagnosis'), done: list.length > 0 && current.length === list.length,
      text: !list.length ? '사업장을 등록하면 진단할 수 있습니다'
        : current.length === list.length ? `${list.length}곳 모두 진단${latest ? ` · ${dayText(latest)}` : ''}`
        : [before ? `진단 전 ${before}곳` : '', old ? `다시 진단 필요 ${old}곳` : ''].filter(Boolean).join(' · '),
      cta: '진단하기',
    },
    {
      icon: 'sprout', title: '액션', tint: 'var(--m-act)', to: at('/action'), done: false,
      text: first ? `우선 확인 이슈 ${first}건에 맞는 활동 보기` : current.length ? '이슈에 맞는 활동 보기' : '진단하면 이슈에 맞는 활동을 추천합니다',
      cta: '활동 보기',
    },
    {
      icon: 'report', title: '보고서', tint: 'var(--m-rep)', to: `/report${lead ? `?fw=${encodeURIComponent(lead)}` : ''}`, done: false,
      text: cov.data ? `${fwShort(cov.data.framework)} ${cov.data.total}개 중 ${cov.data.fulfilled}개 충족` : lead ? '공시 준비 현황을 불러오는 중입니다' : '공시 기준별 준비 현황',
      cta: '근거 채우기',
    },
  ];

  return (
    <div className="page home">
      <p className="home-date">{todayText()}</p>
      <section className="home-profile" aria-label="내 정보">
        <div className="home-av" aria-hidden="true">{me.name.slice(0, 1)}</div>
        <div className="home-who">
          <h1>{me.name}</h1>
          <p>{me.org.name ?? 'Terre'} · {me.userType ?? ROLE_NAME[me.role]}</p>
          {mine.length > 0 && <small>따르는 공시 기준 · {mine.map(f => fwShort(f.code)).join(' · ')}</small>}
        </div>
        {sites.error
          ? <div className="notebox warn" role="alert"><span>사업장 목록을 불러오지 못했습니다.</span><button className="mini" onClick={() => sites.reload()}>다시 불러오기</button></div>
          : <div className="home-kpis">
            <Kpi label="사업장" value={list.length} unit="곳" ready={!sites.loading} />
            <Kpi label="위치 민감도 높음" value={high} unit="곳" ready={!sites.loading} warn />
            <Kpi label="우선 확인 이슈" value={first} unit="건" ready={!sites.loading} warn />
          </div>}
      </section>

      {jobs.filter(j => notificationBusy(j) || !j.seen).slice(0, 2).map(j => {
        const run = notificationBusy(j);
        const ai = working(j.status);
        const pct = j.pageCount ? Math.round((j.pagesDone / j.pageCount) * 100) : 0;
        const title = run ? ai ? '문서 분석 중' : '원문 대조 중' : j.candidates > 0 ? '문서 분석이 끝났어요 · 확인을 기다려요' : '문서 분석이 끝났어요';
        const status = run ? ai ? j.pageCount ? `${j.pagesDone}/${j.pageCount}쪽` : '파일 확인 중' : '글자 읽기와 원문 대조를 기다리고 있습니다' : `${STATUS_TEXT[j.status]} · 후보 ${j.candidates}개`;
        return (
          <Link key={j.id} to={`/analyses/${j.id}`} className="home-job">
            <span className="sq"><Icon name="sparkle" size={20} /></span>
            <span className="t"><b>{title}</b>
              <small>{j.siteName} · {j.title} · {status}</small></span>
            <span className="bar" aria-hidden="true"><i style={{ width: `${run ? pct : 100}%` }} /></span>
            <span className="go">보기 ›</span>
          </Link>
        );
      })}

      <section className="home-flow" aria-label="진행 단계">
        {steps.map((s, k) => (
          <div key={s.title} className="home-step-cell">
            {s.title === '진단' && top
              ? <DiagnosisEntryButton site={top} className="home-step" style={{ '--c': s.tint, textAlign: 'left', border: 0 } as CSSProperties}>
                  <StepContent step={s} index={k} />
                </DiagnosisEntryButton>
              : <Link to={s.to} className="home-step" style={{ '--c': s.tint } as CSSProperties}>
                  <StepContent step={s} index={k} />
                </Link>}
            {k < steps.length - 1 && <span className="home-step-arrow" aria-hidden="true" />}
          </div>
        ))}
      </section>

      {list.length > 0 && (
        <section aria-label="내 사업장">
          <div className="home-h"><h2>내 사업장</h2><small>등록 순</small></div>
          <div className="home-site-grid">
            {list.map(s => (
              <Link key={s.id} to={journeyUrl('/map', { siteId: s.id, orgId: s.orgId })} state={{ focusSite: s.id }} className="home-site">
                <b>{s.name}</b>
                <small>{s.regionName?.split(' ').slice(-2).join(' ') ?? '행정동 경계 밖'}{siteLocText(s) ? ` · ${siteLocText(s)}` : ''}</small>
                <span className={`tone t-${siteTone(s)}`}><i />{siteIssueText(s)}</span>
              </Link>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}

function StepContent({ step: s, index }: { step: Step; index: number }) {
  return <>
    <div className="home-step-top"><span className="sq"><Icon name={s.icon} size={24} /></span><span className="no">{String(index + 1).padStart(2, '0')}</span></div>
    <b>{s.title}</b><p>{s.text}</p>
    {s.done ? <span className="ok"><Icon name="check" size={14} />완료</span> : <span className="go">{s.cta || '열기'} ›</span>}
  </>;
}

function Kpi({ label, value, unit, ready, warn = false }: { label: string; value: number; unit: string; ready: boolean; warn?: boolean }) {
  return (
    <div className="home-kpi">
      <b className={warn && value > 0 ? 'warn' : ''} aria-label={ready ? `${label} ${value}${unit}` : `${label} 불러오는 중`}>
        {ready ? <CountUp value={value} /> : '-'}
      </b>
      <span>{label}</span>
    </div>
  );
}
