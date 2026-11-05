// TNFD LEAP 요약(#66, 기능명세 F-20 · 화면명세서 S-20): 보고서 하단, 이해상충 고지 바로 위.
// TNFD 근거항목을 L · E · A · P 단계로 묶어 단계마다 관련 공시 항목, 준비 상태(충족 / 전체), 확인된 값(충족된 근거의 값)을 보여 준다.
// 데이터는 TNFD 의 GET /report/items 를 화면에서 묶는다. 근거 목록 · 요약과 같은 서버 판정(status)을 그대로 세므로 숫자가 서로 맞는다.
// 고른 탭과 상관없이 늘 TNFD 기준이다("TNFD 권고안 기준 요약" 제목을 늘 보인다).

import { reportApi, type ReportItem } from '../lib/api';
import { useKeep } from '../lib/useKeep';
import { useLoad } from '../lib/useLoad';
import { includesLeapStage, leapEvidenceRows } from '../lib/reportLeap';
import { LoadError } from '../components/LoadError';
import { LEAP_STAGES, REPORT_TEXT as T } from '../copy/report';
import { evidenceValue } from './reportValue';

// TODO(API 협의): LEAP 요약을 #71 이 따로(GET /report/leap 같은 계약) 줄지. 단계 전체의 확인된 값
//   (예: 사업장 수 · 면적 합계)은 근거항목만으로 만들 수 없어서, 그때는 서버 값으로 바꾼다
const LEAP_FRAMEWORK = 'TNFD';
/** 확인된 값을 단계마다 몇 개까지 보여 줄지. 넘으면 "외 N개" */
const MAX_VALUES = 3;

/** rev 가 바뀌면(근거 · 이유를 저장하면) 다시 받는다. 다시 받는 동안에는 받아 둔 값을 그대로 보여 준다 */
export function ReportLeap({ org, rev = 0 }: { org: number | null; rev?: number }) {
  const scope = `leap:${org}`;
  const items = useLoad(`${scope}:${rev}`, () => reportApi.items(LEAP_FRAMEWORK, { org }), T.loadError);
  const data = useKeep(scope, items.data, items.loading);
  return (
    <section className="report-card" aria-labelledby="report-leap-h">
      <h2 id="report-leap-h" className="report-h">{T.leapTitle}</h2>
      {items.loading && !data ? (
        <div className="empty-note">{T.leapLoading}</div>
      ) : items.error || !data ? (
        <LoadError message={items.error ?? T.loadError} retryLabel={T.retry} onRetry={items.retry} />
      ) : (
        <div className="leap-list">
          {LEAP_STAGES.map(s => <LeapStage key={s.key} stage={s} items={data.filter(it => includesLeapStage(it.leapStage, s.key))} />)}
        </div>
      )}
      <p className="report-meta">{T.leapNote}</p>
    </section>
  );
}

function LeapStage({ stage, items }: { stage: (typeof LEAP_STAGES)[number]; items: ReportItem[] }) {
  // 공시 항목은 처음 나온 순서대로 한 번씩
  const disclosures = [...new Set(items.map(it => it.disclosureCode ?? it.disclosureName).filter((c): c is string => !!c))];
  const met = items.filter(it => it.status === 'met');
  const explained = items.filter(it => it.status === 'explained').length;
  const values = leapEvidenceRows(items)
    .map(row => {
      const v = evidenceValue(row.evidence.valueText, row.evidence.valueNum, row.evidence.unit);
      return v ? `${row.name}: ${v}` : null;
    })
    .filter((v): v is string => !!v);
  const hId = `leap-${stage.key}-h`;
  return (
    <article className="leap-stage" aria-labelledby={hId}>
      <h3 id={hId}>
        <span className="leap-key" aria-hidden="true">{stage.key}</span> {stage.en} <small>{stage.name}</small>
      </h3>
      <dl className="leap-rows">
        <div>
          <dt>{T.leapDisclosures}</dt>
          <dd>{disclosures.length ? disclosures.join(', ') : T.leapNoDisclosure}</dd>
        </div>
        <div>
          <dt>{T.leapReadiness}</dt>
          <dd>
            {T.leapMet(met.length, items.length)}
            {explained > 0 && <small> · {T.leapExplained(explained)}</small>}
          </dd>
        </div>
        <div>
          <dt>{T.leapValues}</dt>
          <dd>
            {values.length ? (
              <>
                {values.slice(0, MAX_VALUES).join(' · ')}
                {values.length > MAX_VALUES && ` ${T.leapMore(values.length - MAX_VALUES)}`}
              </>
            ) : T.leapNoValue}
          </dd>
        </div>
      </dl>
    </article>
  );
}
