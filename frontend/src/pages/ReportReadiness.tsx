import { Term } from '../components/Term';
import { useSearchParams } from 'react-router';
import { reportApi, type ReportSummary } from '../lib/api';
import { useKeep } from '../lib/useKeep';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import { EVIDENCE_CLASSES, REPORT_TEXT as T } from '../copy/report';
import { ITEMS_SECTION_ID } from './ReportEvidenceList';

const CLASS_STYLE = { SECURED: 'done', OBTAINABLE: 'can', CORP_INPUT: 'corp' };
const pct = (part: number, whole: number) => `${Math.round((part / whole) * 100)}%`;

/** 일반 완성본의 요약 카드. 숫자와 판정은 기존 팀 요약 API를 그대로 사용한다. */
export function ReportReadiness({ framework, org, rev = 0 }: { framework: string; org: number | null; rev?: number }) {
  const scope = `summary:${framework}:${org}`;
  const query = useLoad(`${scope}:${rev}`, () => reportApi.summary(framework, { org }), T.loadError);
  const data = useKeep(scope, query.data, query.loading);
  return (
    <section className="report-summary" aria-label="공시 준비 요약">
      {query.loading && !data ? <div className="empty-note">{T.summaryLoading}</div>
        : query.error || !data ? <LoadError message={query.error ?? T.loadError} retryLabel={T.retry} onRetry={query.retry} />
          : <Readiness data={data} />}
    </section>
  );
}

function Readiness({ data }: { data: ReportSummary }) {
  const [, setParams] = useSearchParams();
  const showOpen = () => {
    setParams(prev => { const next = new URLSearchParams(prev); next.set('status', 'unmet'); next.delete('class'); return next; }, { replace: true });
    document.getElementById(ITEMS_SECTION_ID)?.scrollIntoView({ block: 'start' });
  };
  const rows = EVIDENCE_CLASSES.map(row => ({ ...row, count: data.evidenceClass[row.key] }));
  return <>
    <div className="report-summary-main">
      <div><span>{data.framework.name} 대응률 <Term name="대응률" /></span>
        <strong aria-label={data.responseRate == null ? T.rateNoneLabel : undefined}>{data.responseRate == null ? '산정할 항목 없음' : `${Math.round(data.responseRate * 100)}%`}</strong>
      </div>
      <p>전체 {data.totalItems}개 중 <b>{data.met}개 충족</b><br />설명 완료 {data.explained}개는 별도로 집계합니다.</p>
      <button type="button" className="mini report-open-cta" onClick={showOpen}>미충족 {data.unmet}개 바로 보기 ↓</button>
    </div>
    <p className="note">대응률은 공시 통과 확률이 아닌 근거 준비 수준입니다.</p>
    {data.totalItems > 0 && <div className="report-classes">
      <span>근거 분류 <Term name="근거 분류" /></span>
      <div className="stack" role="img" aria-label={rows.map(row => `${row.name} ${row.count}개 ${pct(row.count, data.totalItems)}`).join(', ')}>
        {rows.map(row => <i key={row.key} className={`c-${CLASS_STYLE[row.key]}`} style={{ width: pct(row.count, data.totalItems) }} />)}
      </div>
      <ul>{rows.map(row => <li key={row.key} title={row.desc}><i className={`c-${CLASS_STYLE[row.key]}`} />{row.name} <b>{pct(row.count, data.totalItems)}</b><small>{row.count}개</small></li>)}</ul>
    </div>}
  </>;
}
