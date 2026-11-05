import { Term } from '../components/Term';
import { Link } from 'react-router';
import { LoadError } from '../components/LoadError';
import { referenceApi, reportApi, type Framework, type ReportScope, type Site } from '../lib/api';
import { coveragePercent, loadCoverageRows, type CoverageRow } from '../lib/diagnosisCoverage';
import { useLoad } from '../lib/useLoad';

interface Props {
  site: Pick<Site, 'id' | 'orgId' | 'name' | 'orgName'>;
  revision: number;
  assessmentLoading: boolean;
  assessmentError?: string;
  stale: boolean;
}

/** 같은 근거 판정 API로 현재 사업장과 기업 전체를 나란히 보여 준다. */
export function DiagnosisCoverage({ site, revision, assessmentLoading, assessmentError, stale }: Props) {
  const frameworks = useLoad('diagnosis-coverage-frameworks', () => referenceApi.frameworks(), '공시 기준을 불러오지 못했습니다.');
  return (
    <section className="card dg-card dg-coverage" aria-labelledby="diagnosis-coverage-title" id="diagnosis-coverage">
      <div className="card-h dg-head">
        <h2 id="diagnosis-coverage-title">공시 프레임워크별 대응률 <Term name="대응률" /></h2>
        {!stale && !assessmentLoading && !assessmentError && <Link className="linkbtn" to={`/report?site=${site.id}&org=${site.orgId}`}>보고서에서 근거 채우기 →</Link>}
      </div>
      <p className="dg-coverage-note">대응률은 공시 통과 확률이 아니라 근거 준비 수준입니다.</p>
      {assessmentLoading ? <p className="empty-note">진단 상태를 확인하는 중…</p>
        : assessmentError ? <p className="empty-note">진단 상태를 확인한 뒤 공시 준비 수준을 볼 수 있습니다.</p>
          : stale ? <p className="notebox warn" role="status">다시 진단하면 공시 준비 상태가 보입니다.</p>
            : frameworks.loading ? <p className="empty-note">공시 기준을 받는 중…</p>
              : frameworks.error ? <LoadError message={frameworks.error} retryLabel="다시 시도" onRetry={frameworks.retry} />
                : !frameworks.data?.length ? <p className="empty-note">등록된 공시 기준이 없습니다.</p>
                  : <div className="dg-coverage-grid grid2 tight">
                    <CoverageScope key={`site:${site.id}:${site.orgId}:${revision}`} title={`${site.name} 기준`} frameworks={frameworks.data}
                      scope={{ org: site.orgId, site: site.id }} revision={revision} />
                    <CoverageScope key={`org:${site.orgId}:${site.id}:${revision}`} title={`${site.orgName} 전체(사업장 모두)`} frameworks={frameworks.data}
                      scope={{ org: site.orgId }} revision={revision} />
                  </div>}
    </section>
  );
}

function CoverageScope({ title, frameworks, scope, revision }: { title: string; frameworks: Framework[]; scope: ReportScope; revision: number }) {
  const frameworkKey = frameworks.map(f => f.code).join(',');
  const query = useLoad(`diagnosis-coverage:${scope.org}:${scope.site ?? 'all'}:${frameworkKey}:${revision}`,
    () => loadCoverageRows(frameworks, scope, reportApi.summary), '공시 준비 수준을 불러오지 못했습니다.');
  return <CoverageRows title={title} rows={query.data} loading={query.loading} error={query.error} onRetry={query.retry} />;
}

/** 준비 수준의 표시만 분리해 로딩·실패·분모0을 각각 검증할 수 있게 한다. */
export function CoverageRows({ title, rows, loading, error, onRetry }: {
  title: string; rows?: CoverageRow[]; loading: boolean; error?: string; onRetry: () => void;
}) {
  const failed = rows?.some(row => row.error);
  return (
    <section className="dg-coverage-scope" aria-label={title}>
      <h3>{title}</h3>
      {loading ? <p className="empty-note">공시 준비 수준을 받는 중…</p>
        : error || !rows ? <LoadError message={error ?? '공시 준비 수준을 확인할 수 없습니다.'} retryLabel="다시 시도" onRetry={onRetry} />
          : <>
            <ul className="dg-coverage-rows bars">
              {rows.map(row => {
                const s = row.summary;
                const percent = s ? coveragePercent(s) : null;
                return <li className="pill" key={row.framework.code} title={s ? `${row.framework.name}: 충족 ${s.met}/${s.totalItems} · 설명 완료 ${s.explained} · 미충족 ${s.unmet}` : row.framework.name}>
                  <b>{({ GRI101: 'GRI 101', GRI_101: 'GRI 101', ESRS_E4: 'ESRS E4' } as Record<string, string>)[row.framework.code] ?? row.framework.code}</b>
                  {row.error || !s ? <p className="form-error" role="alert">{row.error ?? '공시 준비 수준을 확인할 수 없습니다.'}</p>
                    : <>
                      <span className="tr" role="meter" aria-label={`${row.framework.name} 대응률`}
                        aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent ?? undefined}>{percent !== null && <i style={{ width: `${percent}%` }} />}</span>
                      <em>{percent === null ? '—' : `${percent}%`}</em>
                      <small className="muted dg-coverage-counts">{s.totalItems === 0 ? '대상 근거항목 없음'
                        : <>{s.met}/{s.totalItems}{s.explained > 0 && ` · 설명 완료 ${s.explained}`}{percent === null && ' · 대응률 정보 없음'}</>}</small>
                    </>}
                </li>;
              })}
            </ul>
            {failed && <button type="button" className="mini" onClick={onRetry}>준비 수준 다시 불러오기</button>}
          </>}
    </section>
  );
}
