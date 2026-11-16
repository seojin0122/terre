// AI 문서 분석 작업 표시: 왼쪽 메뉴의 '작업'(진행 고리 · 목록)과 끝났을 때 알림. 어느 화면에 있어도 보인다.
// 분석은 서버가 맡아 하므로 화면을 떠나도 계속된다. 진행 중이면 자주, 아니면 드물게 상태를 다시 읽는다.

import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { useUI } from '../lib/ui';
import { docai, parseTs, IMAGE_STATUS_TEXT, STATUS_TEXT, working, type Brief } from '../lib/docai';
import { notificationBusy, watchedJobs } from '../lib/jobNotifications';
import { Icon } from './Icon';

interface Jobs {
  jobs: Brief[]; refresh: () => void; watched: Set<number>;
  dismiss: (id: number) => Promise<boolean>; clear: () => Promise<boolean>; changing: boolean;
}
const Ctx = createContext<Jobs>({ jobs: [], refresh: () => {}, watched: new Set(), dismiss: async () => false, clear: async () => false, changing: false });
/** 알림은 이번 접속에서 진행을 지켜본 작업이 끝났거나, 끝난 지 얼마 안 된 작업에만 띄운다 */
const RECENT_MS = 15 * 60 * 1000;
export const useJobs = () => useContext(Ctx);

const HIDDEN_KEY = 'terre.docai.toastHidden';
const hiddenIds = (): number[] => { try { return JSON.parse(sessionStorage.getItem(HIDDEN_KEY) ?? '[]'); } catch { return []; } };
const hide = (id: number) => { try { sessionStorage.setItem(HIDDEN_KEY, JSON.stringify([...new Set([...hiddenIds(), id])].slice(-100))); } catch { /* 저장소를 못 쓰면 이번 화면에서만 숨긴다 */ } };

export function JobsProvider({ enabled, children }: { enabled: boolean; children: ReactNode }) {
  const ui = useUI();
  const [jobs, setJobs] = useState<Brief[]>([]);
  const [watched, setWatched] = useState<Set<number>>(() => new Set());
  // 이전 접속에서 끝나지 않은 요청이 다시 켠 목록의 단추를 잠그지 않게 접속별로 구분한다.
  const session = useMemo(() => ({ enabled }), [enabled]);
  const [changingSession, setChangingSession] = useState<object | null>(null);
  const changing = changingSession === session;
  const currentJobs = useRef(jobs);
  useEffect(() => { currentJobs.current = jobs; }, [jobs]);
  const live = useRef(false);
  const generation = useRef(0);
  const requestSeq = useRef(0);
  const mutation = useRef(false);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const stop = useCallback(() => { live.current = false; mutation.current = false; generation.current++; clearTimeout(timer.current); }, []);
  const load = useCallback(async () => {
    if (!enabled || !live.current || mutation.current) return;
    const version = generation.current, request = ++requestSeq.current;
    try {
      const list = await docai.active();
      if (!live.current || version !== generation.current || request !== requestSeq.current) return;
      setWatched(previous => watchedJobs(previous, list));
      setJobs(list);
      return list;
    } catch { /* 다음 주기에 다시 읽는다 */ }
  }, [enabled]);
  useEffect(() => {
    if (!enabled) return;
    live.current = true;
    mutation.current = false;
    let polling = true;
    const tick = async () => {
      const current = await load();
      if (!polling || !live.current) return;
      timer.current = setTimeout(tick, current?.some(notificationBusy) ? 4000 : 30000);
    };
    tick();
    return () => { polling = false; stop(); };
  }, [enabled, load, stop]);
  const tidy = async (id?: number) => {
    if (!enabled || !live.current || mutation.current) return false;
    const eligible = currentJobs.current.filter(job => !notificationBusy(job) && (id == null || job.id === id));
    if (!eligible.length) return false;
    mutation.current = true;
    setChangingSession(session);
    const version = ++generation.current;
    try {
      if (id == null) await docai.clearNotifications(); else await docai.seen(id);
      if (!live.current || version !== generation.current) return false;
      // 알림만 정리한다. 진행 중 작업과 문서·근거·분석 이력은 건드리지 않는다.
      const removed = new Set(eligible.map(job => job.id));
      setJobs(previous => previous.filter(job => !removed.has(job.id) || notificationBusy(job)));
      setWatched(previous => new Set([...previous].filter(value => !removed.has(value))));
      return true;
    } catch (error) {
      if (live.current && version === generation.current) ui.fail(error);
      return false;
    } finally {
      if (live.current && version === generation.current) {
        mutation.current = false;
        setChangingSession(null);
        // 한 번에 보이지 않던 완료 알림과 서버에서 새로 진행 중이 된 작업도 다시 맞춘다.
        void load();
      }
    }
  };
  return <Ctx.Provider value={{ jobs: enabled ? jobs : [], refresh: load, watched, dismiss: id => tidy(id), clear: () => tidy(), changing }}>{children}</Ctx.Provider>;
}

const ratio = (j: Brief) => (j.pageCount ? Math.min(1, j.pagesDone / j.pageCount) : 0);

/** 왼쪽 메뉴 아래 '작업' 단추. 작업이 있을 때만 보인다 */
export function JobsButton() {
  const { jobs, dismiss, clear, changing } = useJobs();
  const nav = useNavigate();
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) setOpen(false); };
    document.addEventListener('mousedown', close);
    return () => document.removeEventListener('mousedown', close);
  }, [open]);
  if (jobs.length === 0) return null;
  const running = jobs.filter(notificationBusy);
  const fresh = jobs.filter(j => !notificationBusy(j) && !j.seen);
  const completed = jobs.some(j => !notificationBusy(j));
  const pct = running.length ? running.reduce((a, j) => a + ratio(j), 0) / running.length : 1;
  return (
    <div className="jobs" ref={ref}>
      <button className={`jobs-btn ${running.length ? 'on' : ''}`} aria-expanded={open} aria-label={`AI 분석 작업 ${running.length ? `진행 중 ${running.length}건` : ''}`}
        onClick={() => setOpen(o => !o)}>
        <span className="sq">
          <Icon name="sparkle" size={22} />
          {running.length > 0 && <svg className="prog" width="52" height="52" viewBox="0 0 52 52" aria-hidden="true">
            <rect x="2" y="2" width="48" height="48" rx="17" pathLength={100} fill="none" stroke="var(--ai)" strokeWidth="3" strokeLinecap="round"
              strokeDasharray="100" strokeDashoffset={100 * (1 - pct)} />
          </svg>}
          {(running.length > 0 || fresh.length > 0) && <span className={`badge ${running.length ? '' : 'ok'}`}>{running.length || '✓'}</span>}
        </span>
        <span>작업</span>
      </button>
      {open && <div className="jobs-pop" role="dialog" aria-label="AI 분석 작업">
        <div className="jobs-head"><b>AI 분석 작업</b><button className="mini ghost" disabled={!completed || changing} onClick={() => { void clear(); }}>완료 목록 비우기</button></div>
        <p className="jobs-note">완료 알림만 정리합니다. 문서와 분석 이력은 남습니다.</p>
        <div className="jobs-list">{jobs.map(j => (
          <div key={j.id} className="jobs-row">
            <i className={`dot ${notificationBusy(j) ? 'run' : j.status === 'SUCCEEDED' || j.status === 'NO_EVIDENCE' ? 'ok' : 'warn'}`} />
            <div><b>{j.title}</b>
              <small>{j.siteName} · {j.framework === 'OCR' ? IMAGE_STATUS_TEXT[j.status] : working(j.status) ? `${j.pageCount ? `${j.pagesDone}/${j.pageCount}쪽` : '파일 확인 중'}` : notificationBusy(j) ? '원문 대조 대기' : STATUS_TEXT[j.status]}
                {j.candidates > 0 && ` · 후보 ${j.candidates}개`}{j.framework !== 'OCR' && j.ocrPending > 0 && ` · 글자 대조 ${j.ocrPending}쪽 남음`}</small></div>
            <div className="jobs-actions">
              <button className="mini" disabled={changing} onClick={async () => { if (!notificationBusy(j)) await dismiss(j.id); setOpen(false); nav(`/analyses/${j.id}`); }}>보기</button>
              {!notificationBusy(j) && <button className="mini ghost" disabled={changing} aria-label={`${j.title} 완료 알림 지우기`} onClick={() => { void dismiss(j.id); }}>지우기</button>}
            </div>
          </div>
        ))}</div>
      </div>}
    </div>
  );
}

/** 끝난 작업 알림. '결과 보기'는 결과로, '나중에'는 이번 접속에서만 숨긴다.
 *  AI 결과를 검토하는 화면과 입력 창이 열린 동안에는 띄우지 않는다(검토 · 저장 단추를 가리지 않게).
 *  그동안 끝난 작업은 왼쪽 메뉴 '작업'의 ✓ 표시로 알 수 있고, 화면을 옮기면 알림이 뜬다 */
export function JobsToast() {
  const { jobs, dismiss, watched, changing } = useJobs();
  const nav = useNavigate();
  const loc = useLocation();
  const ui = useUI();
  const [, force] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => { const timer = setInterval(() => setNow(Date.now()), 30000); return () => clearInterval(timer); }, []);
  const recent = (j: Brief) => watched.has(j.id) || now - parseTs(j.finishedAt) < RECENT_MS;
  if (ui.modalOpen || loc.pathname.startsWith('/analyses/')) return null;
  const done = jobs.find(j => !notificationBusy(j) && !j.seen && !hiddenIds().includes(j.id) && recent(j));
  if (!done) return null;
  const good = done.status === 'SUCCEEDED' || done.status === 'NO_EVIDENCE';
  return (
    <div className="jobs-toast" role="status">
      <span className={`ic ${good ? '' : 'warn'}`}><Icon name={good ? 'check' : 'alert'} size={18} /></span>
      <div>
        <b>{done.framework === 'OCR' ? IMAGE_STATUS_TEXT[done.status] : good ? '문서 분석이 끝났어요' : STATUS_TEXT[done.status]}</b>
        <small>{done.siteName} · {done.title}<br />
          {done.framework !== 'OCR' && <>후보 {done.candidates}개{done.needCheck > 0 && ` · 확인 필요 ${done.needCheck}건`}{done.pagesFailed > 0 && ` · 읽지 못한 쪽 ${done.pagesFailed}개`}</>}</small>
        <div className="go">
          <button disabled={changing} onClick={async () => { await dismiss(done.id); nav(`/analyses/${done.id}`); }}>결과 보기</button>
          <button className="x" onClick={() => { hide(done.id); force(n => n + 1); }}>나중에</button>
        </div>
      </div>
    </div>
  );
}
