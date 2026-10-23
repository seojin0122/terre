// 보고서 위쪽(#54): 고른 공시 기준의 근거 준비 수준(대응률 요약)과 근거 3분류 비율.
// 차트 라이브러리 없이 CSS 막대로 그린다. 색만으로 가리지 않게 이름 · 개수 · % 를 같이 보여 준다.

import { useSearchParams } from 'react-router';
import { reportApi, type ReportSummary } from '../lib/api';
import { useKeep } from '../lib/useKeep';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import { EVIDENCE_CLASSES, REPORT_TEXT as T } from '../copy/report';
import { ITEMS_SECTION_ID } from './ReportEvidenceList';

const pct = (part: number, whole: number) => `${Math.round((part / whole) * 100)}%`;
const dateText = (iso: string) => new Date(iso).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' });

/** rev 가 바뀌면(근거 · 이유를 저장하면) 다시 받는다. 다시 받는 동안에는 받아 둔 값을 그대로 보여 준다 */
export function ReportReadiness({ framework, org, rev = 0 }: { framework: string; org: number | null; rev?: number }) {
  const scope = `summary:${framework}:${org}`;
  const s = useLoad(`${scope}:${rev}`, () => reportApi.summary(framework, { org }), T.loadError);
  const d = useKeep(scope, s.data, s.loading);
  const loading = s.loading && !d;
  return (
    <>
      <section className="report-card" aria-labelledby="report-readiness-h">
        <h2 id="report-readiness-h" className="report-h">{T.readinessTitle}</h2>
        <p className="report-note">{T.readinessNote}</p>
        {loading ? (
          <div className="empty-note">{T.summaryLoading}</div>
        ) : s.error || !d ? (
          <LoadError message={s.error ?? T.loadError} retryLabel={T.retry} onRetry={s.retry} />
        ) : (
          <Readiness d={d} />
        )}
      </section>

      <section className="report-card" aria-labelledby="report-class-h">
        <h2 id="report-class-h" className="report-h">{T.classTitle}</h2>
        <p className="report-meta">{T.classNote}</p>
        {loading ? (
          <div className="empty-note">{T.summaryLoading}</div>
        ) : !d ? (
          <div className="empty-note">{T.classUnavailable}</div>
        ) : (
          <EvidenceClassBar d={d} />
        )}
      </section>
    </>
  );
}

/** 큰 숫자 대응률 + 충족 · 설명 완료 · 미충족 / 전체 */
function Readiness({ d }: { d: ReportSummary }) {
  const [, setSp] = useSearchParams();
  // 아래 근거 목록(#55)을 미충족만 걸러 보이게 하고 그 자리로 내려간다(근거 분류 거르기는 푼다)
  const jumpToUnmet = () => {
    setSp(prev => {
      const p = new URLSearchParams(prev);
      p.set('status', 'unmet');
      p.delete('class');
      return p;
    }, { replace: true });
    document.getElementById(ITEMS_SECTION_ID)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };
  return (
    <>
      <div className="readiness">
        <div className="readiness-rate">
          <span>{T.rateLabel}</span>
          {/* 근거항목이 0개면 null: 0% 와 다르게 "—" */}
          {d.responseRate == null ? (
            <b aria-label={T.rateNoneLabel}>{T.rateNone}</b>
          ) : (
            <b>{Math.round(d.responseRate * 100)}%</b>
          )}
        </div>
        <p className="readiness-counts">
          <span>{T.met} <b>{d.met}</b></span>
          <span>{T.explained} <b>{d.explained}</b></span>
          <span>{T.unmet} <b>{d.unmet}</b></span>
          <span className="total">/ {T.total} <b>{d.totalItems}</b></span>
        </p>
        {d.unmet > 0 && (
          <button type="button" className="btn unmet-jump" onClick={jumpToUnmet}>
            {T.unmetJump(d.unmet)} <span aria-hidden="true">↓</span>
          </button>
        )}
      </div>
      {d.totalItems === 0 && <p className="report-meta">{T.noItems}</p>}
      <p className="report-meta">{T.explainedNote}</p>
      <p className="report-meta">
        {T.updatedAt}: {d.updatedAt ? <time dateTime={d.updatedAt}>{dateText(d.updatedAt)}</time> : T.noUpdate}
      </p>
    </>
  );
}

/** 가로 막대 하나를 세 분류로 나눈 모양 + 범례(이름 · 개수 · %) */
function EvidenceClassBar({ d }: { d: ReportSummary }) {
  const total = EVIDENCE_CLASSES.reduce((sum, c) => sum + d.evidenceClass[c.key], 0);
  if (!total) return <div className="empty-note">{T.noItems}</div>;
  const rows = EVIDENCE_CLASSES.map(c => ({ ...c, n: d.evidenceClass[c.key], p: pct(d.evidenceClass[c.key], total) }));
  return (
    <>
      <div className="evidence-bar" role="img" aria-label={rows.map(r => `${r.name} ${T.count(r.n)} ${r.p}`).join(', ')}>
        {rows.map(r => r.n > 0 && <span key={r.key} className={`ev-${r.key}`} style={{ flexGrow: r.n }} />)}
      </div>
      <ul className="evidence-legend">
        {rows.map(r => (
          <li key={r.key}>
            <i className={`ev-${r.key}`} aria-hidden="true" />
            <div>
              <div className="evidence-legend-top">
                <b>{r.name}</b>
                <span>{T.count(r.n)} · {r.p}</span>
              </div>
              <small>{r.desc}</small>
            </div>
          </li>
        ))}
      </ul>
    </>
  );
}
