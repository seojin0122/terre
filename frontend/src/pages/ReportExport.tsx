// 보고서 내보내기(#66, 기능명세 F-24 · 화면명세서 S-16 ①): 보고서 위쪽. 고른 공시 기준을 PDF 보고서 · Excel 근거표로 만든다.
// 흐름: 만들기 요청(POST /report/exports) → 대기 · 만드는 중이면 몇 초마다 상태를 묻는다(GET /report/exports/{id}) → DONE 이면 내려받기.
// 완료는 서버 상태가 DONE 일 때만 보인다(버튼을 눌렀다고 성공으로 보지 않는다). 만드는 동안에는 같은 형식을 다시 요청하지 않는다.
// 형식마다 따로 진행한다(PDF 를 만드는 중에도 Excel 은 요청할 수 있다). 전체 무료라 결제 · 잠금 표시는 없다.

import { useEffect, useRef, useState } from 'react';
import { api, ApiError, reportApi, type Framework, type ReportExport as Snapshot, type ReportFormat, type Site } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { EXPORT_FORMAT_NAME, REPORT_TEXT as T } from '../copy/report';

const FORMATS = Object.keys(EXPORT_FORMAT_NAME) as ReportFormat[];
/** 대기 · 만드는 중일 때 상태를 다시 묻는 간격(ms) */
const POLL_MS = 2000;
const timeText = (iso: string) => new Date(iso).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' });

/**
 * 형식 하나의 진행. requesting · waiting 이면 같은 형식을 다시 요청하지 않는다.
 * checkError 는 만들기 실패가 아니라 상태 확인만 실패한 것이라, 끝났는지 모르는 기존 내보내기(exp)를 그대로 들고 있다
 */
type Job =
  | { phase: 'requesting' }
  | { phase: 'waiting'; exp: Snapshot }
  | { phase: 'done'; exp: Snapshot }
  | { phase: 'failed'; message: string }
  | { phase: 'checkError'; message: string; exp: Snapshot }
  | { phase: 'denied'; message: string };
type Jobs = Partial<Record<ReportFormat, Job>>;

const busy = (j?: Job) => j?.phase === 'requesting' || j?.phase === 'waiting';
/** 끝났는지 모르는 내보내기가 있음(진행 중이거나 상태 확인 실패). 범위를 바꾸면 그 번호를 잃으므로 막는다 */
const unsettled = (j?: Job) => busy(j) || j?.phase === 'checkError';

/** 서버가 준 상태 그대로 화면 상태로 옮긴다 */
function fromServer(exp: Snapshot): Job {
  if (exp.status === 'DONE') return exp.downloadUrl ? { phase: 'done', exp } : { phase: 'failed', message: T.exportNoLink };
  if (exp.status === 'FAILED') return { phase: 'failed', message: exp.message || T.exportFailedDefault };
  return { phase: 'waiting', exp };
}

/** 요청 · 확인이 실패했을 때. 403 은 접근 거절로 따로 보인다. 서버 문구가 없으면 줄 머리 문구만 보인다 */
function fromError(e: unknown, exp?: Snapshot): Job {
  const message = e instanceof ApiError ? e.message : '';
  if (e instanceof ApiError && e.status === 403) return { phase: 'denied', message: message || T.exportRequestError };
  return exp ? { phase: 'checkError', message, exp } : { phase: 'failed', message };
}

/** 공시 기준 · 범위가 바뀌면 진행을 지우도록 key 로 다시 그린다(Report.tsx) */
export function ReportExport({ framework, org }: { framework: Framework; org: number | null }) {
  // TODO(API 협의): 사업장별 내보내기. 화면명세 S-16 은 기업 전체만, Jira #66 은 사업장별 · 기업 전체. 기본은 기업 전체
  // 사업장 목록을 못 받아도 기업 전체 내보내기는 그대로 쓸 수 있다. 다만 실패를 빈 목록처럼 숨기지 않고 오류와 다시 시도를 보인다
  const sites = useLoad(`export-sites:${org}`, () => api.get<Site[]>('/sites'), T.exportSitesError);
  // 컨설턴트는 고른 고객사(?org=)의 사업장만
  const siteList = (sites.data ?? []).filter(s => org == null || s.orgId === org);
  const [siteId, setSiteId] = useState<number | null>(null);
  const [jobs, setJobs] = useState<Jobs>({});
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);

  const setJob = (f: ReportFormat, job: Job) => live.current && setJobs(j => ({ ...j, [f]: job }));
  const anyUnsettled = FORMATS.some(f => unsettled(jobs[f]));

  // 대기 · 만드는 중인 형식은 POLL_MS 마다 상태를 묻는다. 그 사이 다른 내보내기로 바뀌었으면 늦은 응답은 버린다
  useEffect(() => {
    const timers = FORMATS.flatMap(f => {
      const job = jobs[f];
      if (job?.phase !== 'waiting') return [];
      const { exp } = job;
      return [setTimeout(async () => {
        let next: Job;
        try {
          next = fromServer(await reportApi.exportStatus(exp.id, { org }));
        } catch (e) {
          next = fromError(e, exp);
        }
        if (!live.current) return;
        setJobs(j => {
          const cur = j[f];
          return cur?.phase === 'waiting' && cur.exp.id === exp.id ? { ...j, [f]: next } : j;
        });
      }, POLL_MS)];
    });
    return () => timers.forEach(clearTimeout);
  }, [jobs, org]);

  const start = async (f: ReportFormat) => {
    const prev = jobs[f];
    if (busy(prev)) return;
    // 상태 확인만 실패했으면 새로 만들지 않고 기존 내보내기를 다시 확인한다(끝났는지 모르는 채로 같은 파일을 또 만들지 않게)
    if (prev?.phase === 'checkError') return setJob(f, { phase: 'waiting', exp: prev.exp });
    setJob(f, { phase: 'requesting' });
    try {
      setJob(f, fromServer(await reportApi.createExport({ format: f, framework: framework.code, siteId }, { org })));
    } catch (e) {
      setJob(f, fromError(e));
    }
  };

  const scopeName = siteId == null ? T.exportAll : siteList.find(s => s.id === siteId)?.name ?? T.exportAll;
  return (
    <section className="report-export" aria-labelledby="report-export-h">
      <div className="export-row">
        <h2 id="report-export-h" className="export-h">{T.exportTitle} · {scopeName}</h2>
        <div className="export-btns">
          {FORMATS.map(f => (
            <button key={f} type="button" className="btn" disabled={busy(jobs[f])} onClick={() => start(f)}>
              {busy(jobs[f]) ? T.exportBusyButton(EXPORT_FORMAT_NAME[f])
                : jobs[f]?.phase === 'checkError' ? T.exportRecheckButton(EXPORT_FORMAT_NAME[f]) : EXPORT_FORMAT_NAME[f]}
            </button>
          ))}
        </div>
      </div>
      {sites.loading ? (
        <p className="report-meta">{T.exportSitesLoading}</p>
      ) : sites.error ? (
        <div className="export-line error" role="alert">
          <p>{sites.error} {T.exportSitesFallback}</p>
          <button type="button" className="btn" onClick={sites.retry}>{T.retry}</button>
        </div>
      ) : siteList.length === 0 ? (
        <p className="report-meta">{T.exportNoSites}</p>
      ) : (
        <label className="export-scope">
          <span>{T.exportScope}</span>
          {/* 만드는 중이거나 상태 확인이 실패한 동안 범위를 바꾸면 그 내보내기 번호를 잃으므로 막는다 */}
          <select className="inp" value={siteId ?? ''} disabled={anyUnsettled}
            onChange={e => {
              setSiteId(e.target.value ? Number(e.target.value) : null);
              setJobs({});
            }}>
            <option value="">{T.exportAll}</option>
            {siteList.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
        </label>
      )}
      <p className="report-meta">{T.exportFramework(framework.name)}</p>
      <div className="export-status" aria-live="polite">
        {FORMATS.map(f => {
          const job = jobs[f];
          return job ? <JobLine key={f} name={EXPORT_FORMAT_NAME[f]} job={job} onRetry={() => start(f)}
            onRecheck={exp => setJob(f, { phase: 'waiting', exp })} /> : null;
        })}
      </div>
    </section>
  );
}

function JobLine({ name, job, onRetry, onRecheck }: {
  name: string;
  job: Job;
  onRetry: () => void;
  onRecheck: (exp: Snapshot) => void;
}) {
  switch (job.phase) {
    case 'requesting':
      return <p className="export-line">{T.exportRequesting(name)}</p>;
    case 'waiting':
      return <p className="export-line">{job.exp.status === 'QUEUED' ? T.exportQueued(name) : T.exportRunning(name)}</p>;
    case 'done':
      return (
        <div className="export-line done">
          <p>
            {T.exportDone(name)}{' '}
            <a className="btn primary" href={job.exp.downloadUrl!} download={job.exp.fileName ?? true}>{T.exportDownload}</a>
          </p>
          <small>{T.exportFixed(timeText(job.exp.finishedAt ?? job.exp.createdAt))}</small>
        </div>
      );
    case 'failed':
      return (
        <div className="export-line error" role="alert">
          <p>{T.exportFailed(name)} {job.message}</p>
          <button type="button" className="btn" onClick={onRetry}>{T.exportRetry}</button>
        </div>
      );
    case 'checkError':
      return (
        <div className="export-line error" role="alert">
          <p>{T.exportCheckError} {job.message}</p>
          <button type="button" className="btn" onClick={() => onRecheck(job.exp)}>{T.exportRecheck}</button>
        </div>
      );
    case 'denied':
      return <p className="export-line error" role="alert">{job.message}</p>;
  }
}
