// 진단 결과를 보여 주는 부품(진단 · 액션 · 보고서 화면이 같이 쓴다):
// 그룹별 이슈 수, 압력 13개(동인별), 이슈(그룹 머리 아래, 압력 점 막대 · 펼치면 근거), 멸종위기 야생생물 관측 기록, 위치 민감도 근거, 업종 표시, 예전 기준 안내.
// 서로 다른 압력·이슈에는 순위 숫자를 붙이지 않고 그룹으로만 묶어 보여 준다.

import { useState, type ReactNode } from 'react';
import type { Assessment, GroupCounts, Issue, OpenIssue, Pressure } from '../lib/api';
import { coreKm, count, GROUP_NAME, km, LocBadge, PLevel, PLV_NAME, SHOWN_GROUPS, Term, VERIF } from '../lib/format';
import { LEGACY_DIAG, LEGACY_INDUSTRY, LEGACY_INDUSTRY_DESC, NO_ISSUE, SPECIES_GRADE_CHANGED } from '../copy/diagnosis';
import { LockNote, PaidBlur } from './Common';
import { Meter } from './Hero';
import { Icon } from './Icon';
import { canContinueJourney, isAssessmentCurrent } from '../lib/journey';
import { isSpeciesSentence, speciesEvidence, type SpeciesEvidence } from '../lib/speciesEvidence';

/** 과거 진단은 읽을 수 있지만 현재 입력과 결합하거나 새 실행 근거로 넘기지 않는다. */
export function AssessmentFreshnessNote({ a, action }: { a: Assessment; action?: ReactNode }) {
  // 등급 안내는 알리기만 한다. 진단 결과와 다음 단계는 그대로 쓸 수 있다
  if (canContinueJourney(a)) return a.speciesGradeChanged
    ? <div className="notebox" role="status" style={{ marginBottom: 16 }}><span>{SPECIES_GRADE_CHANGED}</span>{action}</div>
    : null;
  const current = isAssessmentCurrent(a);
  return <div className="notebox warn" role="status" style={{ marginBottom: 16 }}>
    <span><b>{current ? '활동 추천을 보려면 다시 진단하세요' : '현재 정보로 다시 진단하세요'}</b></span>{action}
  </div>;
}

/** 이 진단 뒤에 기준 자료가 바뀌었을 때: 결과는 당시 기준으로 남고, 새 기준을 쓰려면 다시 진단한다 */
export function ReferenceChangeNote({ a, action }: { a: Assessment; action?: ReactNode }) {
  const changes = a.referenceChanges ?? [];
  if (!changes.length) return null;
  const used = [...new Set(changes.map(c => c.usedLabel))].join(', '), active = [...new Set(changes.map(c => c.activeLabel))].join(', ');
  return <div className="notebox" role="status" style={{ marginBottom: 16 }}>
    <span><b>이 진단 뒤에 기준 자료가 바뀌었습니다.</b> 이 결과는 당시 기준({used})으로 보존됩니다. 지금 기준({active})을 쓰려면 다시 진단하세요.</span>{action}
  </div>;
}

/** 예전 기준(확인 우선 그룹 전)으로 만든 진단인지 */
export const isLegacy = (a: Assessment | null | undefined) => !!a && !a.summary.locationLevel;
/** 예전 업종 목록으로 고른 업종이라 다시 골라야 하는지 */
export const isLegacyIndustry = (s: { industryCode: string | null; industryScheme: string | null } | null | undefined) =>
  !!s?.industryCode && s.industryScheme !== 'KSIC11';

export function LegacyNote({ action }: { action?: ReactNode }) {
  return <div className="notebox"><span>{LEGACY_DIAG}</span>{action}</div>;
}

export function LegacyIndustryNote({ action }: { action?: ReactNode }) {
  return <div className="notebox warn"><span><b>{LEGACY_INDUSTRY}</b><br />{LEGACY_INDUSTRY_DESC}</span>{action}</div>;
}

/** 업종 표시: 복수 업종 대응 · 복수 활동 최댓값 · 발전원 */
export function IndustryBadges({ multiIsic, multiActivity, energy }: { multiIsic?: boolean; multiActivity?: boolean; energy?: string | null }) {
  if (!multiIsic && !multiActivity && !energy) return null;
  return (
    <span className="chips">
      {multiIsic && <span className="chip">압력 근거: 복수 업종 대응 <Term k="복수 업종 대응" /></span>}
      {multiActivity && <span className="chip">복수 활동 최댓값 <Term k="복수 활동 최댓값" /></span>}
      {energy && <span className="chip">발전원 {energy}</span>}
    </span>
  );
}

/** 그룹별 이슈 수(우선 확인 · 확인 · 참고 · 산정 불가) */
export function GroupSummary({ counts }: { counts: GroupCounts }) {
  const css: Record<string, string> = { FIRST: 'first', CHECK: 'check', REFERENCE: 'ref', INCALCULABLE: 'inc' };
  const name: Record<string, string> = { FIRST: '우선 확인', CHECK: '확인', REFERENCE: '참고', INCALCULABLE: '산정 불가' };
  return (
    <div className="gsum" role="list" aria-label="확인 우선 그룹별 이슈 수">
      {SHOWN_GROUPS.map(g => <div key={g} role="listitem" className={css[g]}><span>{name[g]}</span><b>{counts[g] ?? 0}</b></div>)}
    </div>
  );
}

/** 압력 13개: IPBES 동인별로 묶고, 수준은 칩으로. 연관 없음 · 데이터 없음은 낮음과 다르게 보인다 */
export function PressureGroups({ pressures }: { pressures: Pressure[] }) {
  const order: string[] = [];
  const by: Record<string, Pressure[]> = {};
  pressures.forEach(p => {
    const d = p.driver ?? '기타';
    if (!by[d]) { by[d] = []; order.push(d); }
    by[d].push(p);
  });
  return (
    <div className="prs">
      {order.map(d => (
        <div key={d} className="prs-g"><b>{d}</b>
          {by[d].map(p => <div key={p.code} className="prs-r"><span>{p.name}</span><PLevel code={p.level} label={p.levelLabel} /></div>)}
        </div>
      ))}
      <div className="prs-lg">
        {['VH', 'H', 'M', 'L', 'VL'].map(c => <PLevel key={c} code={c} />)}
        <PLevel code="NA" /><Term k="연관 없음" /><PLevel code="ND" /><Term k="데이터 없음(압력)" />
      </div>
    </div>
  );
}

/** 압력 수준을 점 다섯 개로(매우 높음 ●●●●● … 매우 낮음 ●○○○○). 연관 없음 · 데이터 없음은 점 없이 이름만 */
const PLV_DOTS: Record<string, number> = { VH: 5, H: 4, M: 3, L: 2, VL: 1 };
export function PressureMeter({ code, label }: { code: string | null | undefined; label?: string | null }) {
  if (!code) return <Meter n={0} max={5} label="데이터 없음" />;
  return <Meter n={PLV_DOTS[code] ?? 0} max={5} label={label ?? PLV_NAME[code] ?? code} tone={code === 'VH' || code === 'H' ? 'warn' : undefined} />;
}

/** 한 번에 보여 주는 종명 수. 더 많으면 접어 두고 전체 수를 함께 알린다 */
const SPECIES_SHOWN = 12;

/**
 * 멸종위기 야생생물 관측 기록: 고정 제목 · 종 수 · 종명 · 조회 범위를 나눠 보여 준다. 값은 모두 같은 진단의 요약에서 읽는다.
 * 종 수에는 위험 · 안전 색을 붙이지 않고, 종명은 누를 수 없는 글자로 둔다. 거리나 좌표는 보여 주지 않는다.
 * when: 저장된 진단이면 그 진단 시각. loading: 값을 다시 받는 중이면 이전 값을 보이지 않는다.
 */
export function SpeciesEvidencePanel({ ev, when, loading = false }: { ev: SpeciesEvidence; when?: string | null; loading?: boolean }) {
  const [all, setAll] = useState(false);
  const title = '멸종위기 야생생물 관측 기록';
  if (loading) return (
    <section className="spev" aria-label={title} aria-busy="true">
      <h3 className="spev-t">{title}</h3>
      <div className="sk w40" />
    </section>
  );
  const names = ev.state === 'records' ? ev.names : [];
  const shown = all ? names : names.slice(0, SPECIES_SHOWN);
  return (
    <section className="spev" aria-label={title}>
      <div className="spev-h">
        <h3 className="spev-t">{title}</h3>
        <small>조회 범위: 사업장 반경 {ev.radiusKm} km{when ? ` · ${when} 진단 기준` : ''}</small>
      </div>
      {ev.state === 'records' && <>
        <div className="spev-b">
          <p className="spev-n num"><b>{ev.count.toLocaleString()}</b><small>종</small></p>
          {shown.length > 0 && <ul className="spev-names">{shown.map(n => <li key={n}>{n}</li>)}</ul>}
          {names.length > SPECIES_SHOWN && <button type="button" className="linkbtn spev-more" aria-expanded={all} onClick={() => setAll(x => !x)}>{all ? '접기' : `전체 ${names.length}종 보기`}</button>}
        </div>
        {names.length < ev.count && <p className="spev-note">{names.length ? `전체 ${ev.count}종 중 ${names.length}종의 이름만 표시합니다.` : '이 진단에는 종명 목록이 저장되어 있지 않습니다.'}</p>}
        {ev.verified > 0 && <p className="spev-note">그중 {ev.verified}종은 컨설턴트가 검토 · 승인한 근거가 있습니다 (Verified <Term k="Verified" />)</p>}
      </>}
      {ev.state === 'none' && <p className="spev-state">기록 없음</p>}
      {ev.state === 'noData' && <p className="spev-state">데이터 없음</p>}
    </section>
  );
}

/** 이슈 근거 문장 목록. 관측 기록 문장은 나눠 보여 주는 패널로 바꾼다 */
export function IssueEvidence({ a, lines }: { a: Assessment; lines: string[] }) {
  const ev = speciesEvidence(a.summary);
  const rest = lines.filter(l => !isSpeciesSentence(l, ev));
  return <>
    {rest.length < lines.length && <SpeciesEvidencePanel ev={ev} />}
    {rest.length > 0 && <ul className="ev-lines">{rest.map((l, n) => <li key={n}>{l}</li>)}</ul>}
  </>;
}

/** 관측 기록 패널을 이슈 목록 위에 보여 주는 진단인지. 무료 이용은 이슈 근거가 잠겨 있어 위치 민감도 근거에서 보여 준다 */
export const speciesInIssues = (a: Assessment) =>
  a.issueLimit == null && a.issues.some(i => !i.locked && i.group != null && i.group !== 'NOT_RELEVANT');

/**
 * 이슈 한 줄: 이름 · 압력 점 막대. 누르면 근거 문장과 다음 단계가 펼쳐진다.
 * hide 는 목록 위에 한 번 적은 공통 근거라 줄마다 다시 쓰지 않는다. 신뢰도도 모두 같으면 목록 위에 한 번만 적는다(showVerif=false)
 * hideLine 은 관측 기록처럼 문장 대신 패널로 보여 주는 근거다
 */
export function IssueCard({ i, detailLocked = false, footer, hide = [], hideLine, showVerif = true }: { i: OpenIssue; detailLocked?: boolean; footer?: ReactNode; hide?: string[]; hideLine?: (line: string) => boolean; showVerif?: boolean }) {
  const v = i.verification ?? 'PREDICTED';
  const lines = (i.evidence ?? []).filter(e => !hide.includes(e) && !hideLine?.(e));
  return (
    <details className="iss">
      <summary>
        <span className="iss-n"><b>{i.name}</b>
          {i.noLocation && <small className="flag">위치 미반영 <Term k="위치 미반영" /></small>}
          {showVerif && <small className="vnote">{VERIF[v]} <Term k={VERIF[v]} /></small>}</span>
        <PressureMeter code={i.pressureLevel} label={i.pressureLevelLabel} />
        <Icon name="chevron" size={15} />
      </summary>
      <div className="iss-b">
        {lines.length > 0
          ? <ul className="ev-lines">{lines.map((e, n) => <li key={n}>{e}</li>)}</ul>
          : detailLocked && <PaidBlur what="근거와 신뢰도 세부" />}
        {footer && <div className="issue-next">{footer}</div>}
      </div>
    </details>
  );
}

/**
 * 이슈를 확인 우선 그룹 머리 아래에 모아 보여 준다. 해당 없음은 빼고, 잠긴 이슈도 그룹 자리에 잠금으로 둔다.
 * 모든 이슈에 똑같이 붙은 근거 문장과 같은 신뢰도는 목록 위에 한 번만 적는다. 관측 기록은 문장 대신 패널(species)로 목록 위에 한 번 보여 준다.
 * 예전 기준 진단(그룹 없음)이면 이름만 나열한다.
 */
export function IssueGroups({ issues, lockWhat = '나머지 이슈', detailLocked = false, issueAction, species, hideLine }: { issues: Issue[]; lockWhat?: string; detailLocked?: boolean; issueAction?: (issue: OpenIssue) => ReactNode; species?: ReactNode; hideLine?: (line: string) => boolean }) {
  if (issues.length && issues.every(i => i.group == null)) {
    const open = issues.filter((i): i is OpenIssue => !i.locked);
    return <ul className="ev-lines">{open.map(i => <li key={i.rank}>{i.name}</li>)}</ul>;
  }
  const shown = issues.filter(i => i.group != null && i.group !== 'NOT_RELEVANT');
  const locked = shown.filter(i => i.locked).length;
  if (!shown.length) return <p className="muted">{NO_ISSUE}</p>;
  const open = shown.filter((i): i is OpenIssue => !i.locked);
  const common = open.length > 1 ? (open[0].evidence ?? []).filter(line => !hideLine?.(line) && open.every(i => (i.evidence ?? []).includes(line))) : [];
  const verifs = new Set(open.map(i => i.verification ?? 'PREDICTED'));
  const oneVerif = verifs.size === 1 ? [...verifs][0] : null;
  return (
    <div className="igs">
      {!detailLocked && species}
      {(common.length > 0 || oneVerif) && <div className="ig-common">
        {common.map((line, n) => <p key={n}>{line}</p>)}
        {oneVerif && <p className="vnote">모두 {VERIF[oneVerif]} <Term k={VERIF[oneVerif]} /></p>}
      </div>}
      {SHOWN_GROUPS.map(g => {
        const items = shown.filter(i => i.group === g);
        if (!items.length) return null;
        return (
          <div key={g} className="ig">
            <div className="ig-h"><span className={`gname g-${g}`}><i />{GROUP_NAME[g]} <b className="num">{items.length}</b></span><small>압력</small></div>
            {items.map(i => i.locked
              ? <div key={i.rank} className="iss locked"><PaidBlur what="이슈 이름과 근거" lines={2} title /></div>
              : <IssueCard key={i.rank} i={i} detailLocked={detailLocked} hide={common} hideLine={hideLine} showVerif={!oneVerif} footer={issueAction?.(i)} />)}
          </div>
        );
      })}
      {/* 무료: 연 이슈도 근거 문장 · 신뢰도 세부는 잠금(기능명세 D17) */}
      {(locked > 0 || detailLocked) && <LockNote what={[locked > 0 ? `${locked === shown.length ? '이슈' : lockWhat} ${locked}건의 내용` : '',
        detailLocked ? '이슈별 근거와 신뢰도 세부' : ''].filter(Boolean).join(', ')} />}
    </div>
  );
}

/**
 * 위치 민감도: 배지 · 판정 근거 · 가까운 민감지역 · 기준 반경.
 * 관측 기록은 패널로 보여 주므로 같은 문장은 판정 근거에서 뺀다. species 는 이슈 목록 위에 패널이 없을 때 여기에 넣는 패널이다
 */
export function LocationDetail({ a, compact = false, species }: { a: Assessment; compact?: boolean; species?: ReactNode }) {
  const sm = a.summary;
  const ev = speciesEvidence(sm);
  const reasons = (sm.locationReasons ?? []).filter(t => !isSpeciesSentence(t, ev));
  // 목록을 남기지 않은 과거 진단은 '등록 자료 없음'과 다르다. 저장된 값을 바꾸지 않고 미기록으로 보인다
  const nearRecorded = Array.isArray(a.spatial.nearest);
  const near = a.spatial.nearest?.filter(n => n.kind !== 'NATIONAL_PARK_3KM')[0];
  const r = coreKm(a);
  // 보호지역 자료가 없던 진단: 서버는 0 · 아니요로 저장하지만, 모르는 것이므로 '데이터 없음'으로 보인다(기능명세 10행)
  const noLayer = sm.protectedLayerAvailable === false;
  return (
    <div>
      <div className="iss-t"><LocBadge level={sm.locationLevel} full /><small className="muted">기준 반경 {r} km</small></div>
      {species}
      {reasons.length > 0 && <ul className="reasons">{reasons.map((t, n) => <li key={n}>{t}</li>)}</ul>}
      {!compact && <div className="kvs plain" style={{ marginTop: 8 }}>
        <div className="kv"><span>가장 가까운 민감지역</span><b>{noLayer ? '데이터 없음' : !nearRecorded ? '당시 상세 미기록' : near ? `${near.name} ${km(near.distanceM)}` : `반경 ${r} km 내 등록 자료 없음`}</b></div>
        <div className="kv"><span>민감지역 안</span><b>{noLayer || sm.insideSensitive == null ? '데이터 없음' : sm.insideSensitive ? '예' : '아니요'}</b></div>
        <div className="kv"><span>반경 {r} km 민감지역</span><b>{noLayer ? '데이터 없음' : <>{count(sm.protectedWithinCore, '건')} <small>(지정 기준)</small></>}</b></div>
        <div className="kv"><span>반경 {r} km 보호종 기록</span><b>{ev.state === 'noData' ? '데이터 없음' : ev.state === 'none' && !sm.speciesWithinCore ? '기록 없음'
          : <>{count(sm.speciesWithinCore, '종')} <small>({ev.state === 'none' ? '멸종위기 기록 없음' : `멸종위기 ${count(sm.endangeredWithinCore, '종')}`}{sm.endangeredVerified ? ` · 검토 승인 ${sm.endangeredVerified}종` : ''} · 종 관측 기록)</small></>}</b></div>
      </div>}
    </div>
  );
}
