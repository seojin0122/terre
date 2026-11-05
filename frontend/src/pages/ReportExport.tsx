// 보고서 내보내기(#66, 기능명세 F-24 · 화면명세서 S-16 ①): 보고서 위쪽. 고른 공시 기준을 PDF 보고서 · Excel 근거표로 만든다.
// 흐름: 만들기 요청(POST /report/exports) → 대기 · 만드는 중이면 몇 초마다 상태를 묻는다(GET /report/exports/{id}) → DONE 이면 내려받기.
// 완료는 서버 상태가 DONE 일 때만 보인다(버튼을 눌렀다고 성공으로 보지 않는다). 만드는 동안에는 같은 형식을 다시 요청하지 않는다.
// 형식마다 따로 진행한다(PDF 를 만드는 중에도 Excel 은 요청할 수 있다). 전체 무료라 결제 · 잠금 표시는 없다.

import { useEffect, useRef, useState } from 'react';
import { ApiError, reportApi, type Framework, type ReportExport as Snapshot, type ReportFormat } from '../lib/api';
import { EXPORT_FORMAT_NAME, REPORT_TEXT as T } from '../copy/report';
import { downloadReportSnapshot } from '../lib/reportDownload';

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
/** 공시 기준 · 범위 · 형식별 진행. 탭이나 범위를 바꿔도 지우지 않고, 돌아오면 같은 번호로 이어서 확인한다 */
type Jobs = Partial<Record<string, Job>>;
const jobKey = (framework: string, siteId: number | null, f: ReportFormat) => `${framework}:${siteId ?? 'all'}:${f}`;

const busy = (j?: Job) => j?.phase === 'requesting' || j?.phase === 'waiting';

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

/** 기업(org)이 바뀌면 key 로 다시 그려 다른 기업의 진행이 섞이지 않게 한다(Report.tsx) */
export function ReportExport({ framework, org }: { framework: Framework; org: number | null }) {
  // 보고서 본문·요약과 같은 기업 전체 집계다. 지도에서 검토 중인 사업장으로 범위를 바꾸지 않는다.
  const siteId = null;
  const [jobs, setJobs] = useState<Jobs>({});
  const attemptedDownloads = useRef(new Set<number>());
  const [downloadErrors, setDownloadErrors] = useState<Record<number, string>>({});
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => {
      live.current = false;
    };
  }, []);

  /** 지금 보고 있는 공시 기준 · 범위의 형식별 진행 */
  const keyOf = (f: ReportFormat) => jobKey(framework.code, siteId, f);
  const cur = Object.fromEntries(FORMATS.map(f => [f, jobs[keyOf(f)]])) as Partial<Record<ReportFormat, Job>>;
  /** 요청할 때의 기준 · 범위로 적는다(응답이 오기 전에 탭을 바꿔도 원래 자리에 남게) */
  const setJob = (key: string, job: Job) => live.current && setJobs(j => ({ ...j, [key]: job }));

  // 완료 파일은 한 번 자동으로 받고, 탭 재선택이나 같은 상태 재조회로 중복 다운로드하지 않는다.
  useEffect(() => {
    for (const format of FORMATS) {
      const job = jobs[jobKey(framework.code, null, format)];
      if (job?.phase !== 'done' || attemptedDownloads.current.has(job.exp.id)) continue;
      attemptedDownloads.current.add(job.exp.id);
      void downloadReportSnapshot(job.exp, () => live.current).catch(() => {
        if (live.current) setDownloadErrors(errors => ({ ...errors, [job.exp.id]: '자동으로 내려받지 못했습니다. 아래 내려받기 버튼을 눌러 주세요.' }));
      });
    }
  }, [jobs, framework.code]);

  // 지금 보고 있는 기준 · 범위에서 대기 · 만드는 중인 형식은 POLL_MS 마다 상태를 묻는다.
  // 다른 탭의 진행은 그동안 묻지 않고 그대로 두었다가, 돌아오면 같은 번호로 다시 묻는다. 그 사이 바뀐 진행이면 늦은 응답은 버린다
  const waitingKeys = FORMATS.map(keyOf).filter(k => jobs[k]?.phase === 'waiting').join(',');
  useEffect(() => {
    if (!waitingKeys) return;
    const timers = waitingKeys.split(',').flatMap(key => {
      const job = jobs[key];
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
          const now = j[key];
          return now?.phase === 'waiting' && now.exp.id === exp.id ? { ...j, [key]: next } : j;
        });
      }, POLL_MS)];
    });
    return () => timers.forEach(clearTimeout);
  }, [jobs, waitingKeys, org]);

  const start = async (f: ReportFormat) => {
    const key = keyOf(f);
    const prev = jobs[key];
    if (busy(prev)) return;
    // 상태 확인만 실패했으면 새로 만들지 않고 기존 내보내기를 다시 확인한다(끝났는지 모르는 채로 같은 파일을 또 만들지 않게)
    if (prev?.phase === 'checkError') return setJob(key, { phase: 'waiting', exp: prev.exp });
    setJob(key, { phase: 'requesting' });
    try {
      setJob(key, fromServer(await reportApi.createExport({ format: f, framework: framework.code, siteId }, { org })));
    } catch (e) {
      setJob(key, fromError(e));
    }
  };

  const scopeName = T.exportAll;
  return (
    <section className="report-export report-export-row" aria-label={`${framework.name} · 기업 전체 내보내기`}>
        <span id="report-export-h">{T.exportTitle} · {scopeName}</span>
        <div className="export-btns exports inline">
          {FORMATS.map(f => (
            <button key={f} type="button" className="dl" disabled={busy(cur[f])} onClick={() => start(f)}>
              {busy(cur[f]) ? T.exportBusyButton(EXPORT_FORMAT_NAME[f])
                : cur[f]?.phase === 'checkError' ? T.exportRecheckButton(EXPORT_FORMAT_NAME[f]) : EXPORT_FORMAT_NAME[f]}
              {!busy(cur[f]) && <svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true"><path d="M8 2v8M4.5 7L8 10.5 11.5 7M2.5 13.5h11" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" /></svg>}
            </button>
          ))}
        </div>
      <div className="export-status" aria-live="polite">
        {FORMATS.map(f => {
          const job = cur[f];
          return job ? <JobLine key={f} name={EXPORT_FORMAT_NAME[f]} job={job} downloadError={job.phase === 'done' ? downloadErrors[job.exp.id] : undefined} onRetry={() => start(f)}
            onRecheck={exp => setJob(keyOf(f), { phase: 'waiting', exp })} /> : null;
        })}
      </div>
    </section>
  );
}

function JobLine({ name, job, downloadError, onRetry, onRecheck }: {
  name: string;
  job: Job;
  downloadError?: string;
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
          {downloadError && <p role="alert">{downloadError}</p>}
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
