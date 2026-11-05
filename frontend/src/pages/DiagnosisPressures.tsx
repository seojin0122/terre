// 잠재 압력 13개(기능명세 13행): IPBES 동인별로 묶고 수준은 꼬리표로. 연관 없음 · 데이터 없음은 낮음과 다르게 보인다.
// 대조표 순서 그대로 두고, 서로 다른 압력끼리 순위(정렬 · 번호)를 매기지 않는다.

import { DIAGNOSIS_TEXT as T, PRESSURE_LEVEL_NAME } from '../copy/diagnosis';
import { api, type Assessment, type DiagnosisReference, type Pressure, type PressureLevel } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { IndustryMappingInfo } from '../analysis/site/IndustryMappingInfo';

/** 꼬리표 색(.lvb 의 vh · hi · mid · lo · vl · na · nd) */
const TONE: Record<PressureLevel, string> = { VH: 'vh', H: 'hi', M: 'mid', L: 'lo', VL: 'vl', NA: 'na', ND: 'nd' };
const LEVELS: PressureLevel[] = ['VH', 'H', 'M', 'L', 'VL', 'NA', 'ND'];
/** 진단 시각을 이 컴퓨터 시간대로 "2026-10-21 10:31" */
const when = (iso: string) => {
  const d = new Date(iso);
  const two = (n: number) => String(n).padStart(2, '0');
  return Number.isNaN(d.getTime()) ? iso : `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())} ${two(d.getHours())}:${two(d.getMinutes())}`;
};

function Level({ p }: { p: Pick<Pressure, 'level' | 'levelLabel'> }) {
  return <span className={`lvb ${TONE[p.level] ?? 'nd'}`}>{p.levelLabel ?? PRESSURE_LEVEL_NAME[p.level] ?? p.level}</span>;
}

export function DiagnosisPressures({ a, inBasis = false }: { a: Assessment; inBasis?: boolean }) {
  const ind = a.summary.industry;
  // 발전원은 코드로 오므로 이름을 찾아 보여 준다(못 찾으면 코드)
  const ref = useLoad(`energy:${ind.energySource ?? ''}`, () => (ind.energySource ? api.get<DiagnosisReference>('/reference/diagnosis') : Promise.resolve(null)), '');
  const energyName = ind.energySource ? (ref.data?.energySources.find(e => e.code === ind.energySource)?.name ?? ind.energySource) : null;

  const groups: { driver: string; rows: Pressure[] }[] = [];
  a.pressures.forEach(p => {
    const d = p.driver ?? '기타';
    const g = groups.find(x => x.driver === d);
    if (g) g.rows.push(p);
    else groups.push({ driver: d, rows: [p] });
  });

  return (
    <section className="card dg-card dg-result">
      <div className="card-h dg-head">
        <h2>{T.pressuresTitle(a.pressures.length)}</h2>
        {!inBasis && <small><time dateTime={a.createdAt}>{when(a.createdAt)}</time> {T.assessedAt}</small>}
      </div>
      {!inBasis && <p className="dg-ind">
        {T.industry} <b>{ind.code} · {ind.name}</b>
        {ind.isicCodes && <small> · 압력 산정 근거(ISIC Rev.4) {ind.isicCodes}</small>}
      </p>}
      {(ind.multiIsic || ind.multiActivity || energyName) && (
        <div className="chips">
          {ind.multiIsic && <span className="chip" title={T.multiIsicHelp}>{T.multiIsic}</span>}
          {ind.multiActivity && <span className="chip" title={T.multiActivityHelp}>{T.multiActivity}</span>}
          {energyName && <span className="chip">{T.energy} {energyName}</span>}
        </div>
      )}
      <div className="prs">
        {groups.map(g => (
          <div key={g.driver} className="prs-g">
            <b>{g.driver}</b>
            <ul>
              {g.rows.map(p => (
                <li key={p.code}>
                  <span>{p.name}</span>
                  <Level p={p} />
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      <div className="prs-legend" aria-label="압력 수준">
        {LEVELS.map(l => <Level key={l} p={{ level: l, levelLabel: null }} />)}
      </div>
      {!inBasis && <><p className="hint">{T.noRank}</p>
        <p className="hint">{T.legendNa}</p>
        <p className="hint">{T.legendNd}</p></>}
      {/* 압력마다의 출처(대조표 버전이 들어 있다). 없으면 대조표 버전 이름. 같은 것은 한 번만 */}
      <p className="src-line">
        {T.source}: {[...new Set(a.pressures.map(p => p.source).filter(Boolean))].join(' · ') || [...new Set(a.tableVersions.map(v => v.label))].join(' · ')}
      </p>
      <IndustryMappingInfo mapping={ind.industryMapping} historical />
    </section>
  );
}
