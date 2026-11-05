import { Term } from '../components/Term';
import type { Assessment } from '../lib/api';
import { ISSUE_GROUP_NAME } from '../copy/diagnosis';
import { ISSUE_GROUPS, readDiagnosisIssues } from '../lib/diagnosisIssues';

/** API가 보존한 진단 당시 값만 표시한다. 현재 주변 조회로 과거 결과를 채우지 않는다. */
export type DiagnosisAssessment = Assessment & {
  summary: Assessment['summary'] & {
    groupCounts?: Partial<Record<typeof ISSUE_GROUPS[number], number>> | null;
    locationLevel?: string | null;
    coreRadiusM?: number | null;
    protectedLayerAvailable?: boolean | null;
    locationReasons?: string[];
    insideSensitive?: boolean | null;
    protectedWithinCore?: number | null;
    speciesWithinCore?: number | null;
    endangeredWithinCore?: number | null;
    endangeredVerified?: number | null;
  };
  spatial?: { nearestSensitiveAreaM?: number | null;
    nearest?: { kind?: string | null; kindName?: string | null; name: string; distanceM: number; inside?: boolean | null }[] | null };
};

const diagnosisCoreKm = (a: DiagnosisAssessment) => ((a.summary.coreRadiusM ?? 5000) / 1000).toFixed(1);

function LocationBadge({ level }: { level?: string | null }) {
  const name = level === 'HIGH' ? '높음' : level === 'MID' ? '보통' : level === 'LOW' ? '낮음' : '데이터 없음';
  const tone = level === 'HIGH' ? 'hi' : level === 'MID' ? 'mid' : level === 'LOW' ? 'lo' : 'nd';
  return <span className={`lvb ${tone}`}>위치 민감도 {name}</span>;
}

export function DiagnosisSummary({ a }: { a: DiagnosisAssessment }) {
  const result = readDiagnosisIssues(a.issues);
  const tones = ['first', 'check', 'ref', 'inc'];
  return <section className="card" id="diagnosis-summary">
    <div className="card-h"><h2>{a.stale === false ? '진단 요약' : '저장된 진단 요약'} <Term name="확인 우선 그룹" /></h2>
      <small className="muted">{a.createdAt.slice(0, 16).replace('T', ' ')} 진단</small></div>
    <div className="gsum" role="list" aria-label="확인 우선 그룹별 이슈 수">
      {ISSUE_GROUPS.map((group, i) => <div role="listitem" key={group} className={tones[i]}>
        <span>{ISSUE_GROUP_NAME[group]}</span><b>{a.summary.groupCounts?.[group] ?? (result.invalidCount === 0 && (result.state === 'ready' || result.state === 'empty') ? result.groups.find(row => row.code === group)?.items.length ?? 0 : '—')}</b>
      </div>)}
    </div>
    <div className="summary-issues">{result.groups.map(group => {
      const names = group.items.filter(issue => !issue.locked).map(issue => issue.name);
      const locked = group.items.length - names.length;
      return <p key={group.code}><b>{ISSUE_GROUP_NAME[group.code]}</b> {names.join(' · ')}
        {locked > 0 && <span className="muted">{names.length > 0 ? ' · ' : ''}🔒 {locked}건</span>}</p>;
    })}</div>
    <div className="summary-location"><LocationBadge level={a.summary.locationLevel} /><small>반경 {diagnosisCoreKm(a)} km 기준</small></div>
  </section>;
}

export function DiagnosisLocation({ a }: { a: DiagnosisAssessment }) {
  const s = a.summary;
  const distance = a.spatial?.nearestSensitiveAreaM;
  const nearest = a.spatial?.nearest?.find(area => area.kind !== 'NATIONAL_PARK_3KM');
  const count = (value: number | null | undefined, unit: string) => value == null ? '데이터 없음' : `${value}${unit}`;
  const noLayer = s.protectedLayerAvailable === false;
  return <section className="card diagnosis-location">
    <div className="card-h"><h2>위치 민감도 <small>· 반경 {diagnosisCoreKm(a)} km 기준</small></h2></div>
    <LocationBadge level={s.locationLevel} />
    {!!s.locationReasons?.length && <ul className="ev-lines">{s.locationReasons.map((reason, index) => <li key={index}>{reason}</li>)}</ul>}
    <div className="kvs plain">
      <div className="kv"><span>가장 가까운 민감지역</span><b>{noLayer ? '데이터 없음' : nearest ? `${nearest.name} ${(nearest.distanceM / 1000).toLocaleString(undefined, { maximumFractionDigits: 2 })} km`
        : Array.isArray(a.spatial?.nearest) ? `반경 ${diagnosisCoreKm(a)} km 안에 없음`
          : distance == null ? '데이터 없음' : `${(distance / 1000).toLocaleString(undefined, { maximumFractionDigits: 2 })} km`}</b></div>
      <div className="kv"><span>민감지역 안</span><b>{noLayer || s.insideSensitive == null ? '데이터 없음' : s.insideSensitive ? '예' : '아니요'}</b></div>
      <div className="kv"><span>반경 {diagnosisCoreKm(a)} km 민감지역</span><b>{noLayer ? '데이터 없음' : <>{count(s.protectedWithinCore, '건')} <small>(지정 기준)</small></>}</b></div>
      {s.speciesWithinCore == null && s.endangeredWithinCore != null
        ? <div className="kv"><span>반경 {diagnosisCoreKm(a)} km 멸종위기종 기록</span><b>{count(s.endangeredWithinCore, '종')} <small>(종 관측 기록)</small></b></div>
        : <div className="kv"><span>반경 {diagnosisCoreKm(a)} km 보호종 기록</span><b>{count(s.speciesWithinCore, '종')} <small>(멸종위기 {count(s.endangeredWithinCore, '종')}{s.endangeredVerified ? ` · 검토 승인 ${s.endangeredVerified}종` : ''} · 종 관측 기록)</small></b></div>}
    </div>
    <p className="src-line">민감지역: 보호지역 기본 데이터(브이월드 · 국립공원공단) · 보호종: 종 관측 기록</p>
  </section>;
}
