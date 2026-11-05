import { useRef, useState } from 'react';
import { reportApi, type ReportCrosswalkLink, type ReportCrosswalkRow } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';

const short = (code: string) => ({ TNFD: 'TNFD', GRI101: 'GRI 101', ESRS_E4: 'ESRS E4', CDSB: 'CDSB' } as Record<string, string>)[code] ?? code;
const NAME = { met: '충족', explained: '설명 완료', unmet: '미충족' };
const STYLE = { met: 'ok', explained: 'ex', unmet: 'open' };

/** 원본과 같은 공식 대응표. 상태는 기존 기업 전체 판정 API, 복사는 서버 검증을 따른다. */
export function ReportCrosswalk({ org, corp, onChange }: { org: number | null; corp: boolean; onChange: () => void }) {
  const query = useLoad(`crosswalk:${org}`, () => reportApi.crosswalk({ org }), '지표 대응표를 불러오지 못했습니다.');
  const [busy, setBusy] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const pending = useRef(false);
  const reuse = async (row: ReportCrosswalkRow, targets: ReportCrosswalkLink[]) => {
    if (pending.current) return;
    pending.current = true; setBusy(row.indicatorId); setMessage('');
    try {
      const result = await reportApi.reuse(row.indicatorId, targets.map(t => t.indicatorId), { org });
      const ok = result.filter(r => r.ok).length;
      setMessage(`${ok}개 근거항목에 넣었습니다${ok < result.length ? ` · 못 넣은 ${result.length - ok}개: ${result.find(r => !r.ok)?.message}` : ''}`);
      query.retry(); onChange();
    } catch (e) { setMessage(e instanceof Error ? e.message : '근거를 넣지 못했습니다.'); }
    finally { pending.current = false; setBusy(null); }
  };
  if (query.loading && !query.data) return <p className="empty-note">지표 대응표를 불러오는 중…</p>;
  if (query.error || !query.data) return <LoadError message={query.error ?? '지표 대응표를 불러오지 못했습니다.'} retryLabel="다시 불러오기" onRetry={query.retry} />;
  return <ReportCrosswalkTable rows={query.data} corp={corp} busy={busy} message={message} onReuse={reuse} />;
}

export function ReportCrosswalkTable({ rows, corp, busy = null, message = '', onReuse }: {
  rows: ReportCrosswalkRow[]; corp: boolean; busy?: number | null; message?: string;
  onReuse: (row: ReportCrosswalkRow, targets: ReportCrosswalkLink[]) => void;
}) {
  const groups = [...new Set(rows.map(r => r.framework))];
  return <section className="card report-crosswalk">
    <div className="card-h"><h2>프레임워크 간 지표 대응표 <small>· 공식 대응표(TNFD–GRI · TNFD–ESRS) 기준</small></h2></div>
    <p className="note" style={{ marginTop: 0 }}>한 근거가 어느 공시 기준의 근거항목에 해당하는지 보여 줍니다. 이 서비스에 근거항목이 없는 대응(예: ESRS 2 GOV-1)은 글로만 보입니다.
      기업이 직접 넣은 근거는 이어진 기업 입력 근거항목에 그대로 넣을 수 있습니다(입력 방식이 맞을 때만, 사업장별 근거항목은 제외).</p>
    {message && <p className="notebox" role="status">{message}</p>}
    {rows.length === 0 && <p className="muted">등록된 지표 대응표가 없습니다.</p>}
    {groups.map(group => <div className="cw-group" key={group}><div className="lbl">{short(group)}</div>
      {rows.filter(row => row.framework === group).map(row => {
        const targets = row.links.filter(link => link.rule === 'corp' && !link.siteScoped && link.status !== 'met');
        return <div className="cw-row" key={row.indicatorId}>
          <div className="cw-head"><span><b>{row.disclosureCode}</b> {row.name}</span>{row.status && <span className={`st ${STYLE[row.status]}`}>{NAME[row.status]}</span>}</div>
          {row.links.map(link => <div className="cw-link" key={link.indicatorId}><span className="cw-fw">{short(link.framework)}</span><b>{link.disclosureCode}</b> {link.name}
            {link.status && <span className={`st ${STYLE[link.status]}`}>{NAME[link.status]}</span>}</div>)}
          {row.crosswalk && <small className="muted">대조표의 대응: {row.crosswalk}</small>}
          {row.unresolved.length > 0 && <small className="muted">이 서비스에 근거항목 없음: {row.unresolved.join(' · ')}</small>}
          {corp && row.hasInput && row.rule === 'corp' && !row.siteScoped && targets.length > 0 && <div><button type="button" className="mini" disabled={busy !== null}
            onClick={() => onReuse(row, targets)}>{busy === row.indicatorId ? '넣는 중…' : `이어진 ${targets.length}개에 이 근거 넣기`}</button></div>}
        </div>;
      })}</div>)}
  </section>;
}
