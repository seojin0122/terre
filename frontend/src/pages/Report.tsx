// 보고서(04 단계). 지도 오른쪽 패널 안에 열린다. 위에서부터
//   공시 기준 탭 · 근거 준비 수준(#54) → 공시 항목별 근거 목록 · 상태 필터(#55) → TNFD LEAP 요약 · 내보내기(#66) → 이해상충 고지(#40)
// 고른 공시 기준은 주소 ?framework= 에 둔다. 새로 고쳐도 남고, 아래 구역(#55)도 같은 값을 쓴다.

import { useRef, type KeyboardEvent } from 'react';
import { Link, useSearchParams } from 'react-router';
import { reportApi, type Framework } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { ConflictNotice } from '../components/ConflictNotice';
import { REPORT_TEXT as T } from '../copy/report';
import { usePageTitle } from './usePageTitle';
import '../styles/report.css';

export function Report() {
  usePageTitle(T.title);
  const { me } = useAuth();
  const [sp, setSp] = useSearchParams();
  // TODO(API 협의): 컨설턴트는 지도 화면에서 고른 고객사(?org=) 기준. 기업 담당자는 서버가 자기 기업으로 본다
  const org = me?.role === 'CONSULTANT' ? Number(sp.get('org')) || null : null;
  const list = useLoad(`frameworks:${org}`, () => reportApi.frameworks({ org }), T.loadError);

  const frameworks = list.data ?? [];
  // 주소에 없거나 목록에 없는 값이면 첫 번째 탭
  const current = frameworks.find(f => f.code === sp.get('framework')) ?? frameworks[0];

  const pick = (code: string) =>
    setSp(prev => {
      const next = new URLSearchParams(prev);
      next.set('framework', code);
      return next;
    }, { replace: true });

  return (
    <section className="page report">
      <h1 className="page-title">{T.title}</h1>
      <p className="page-desc">{T.desc}</p>

      {list.loading ? (
        <div className="empty-note">{T.frameworksLoading}</div>
      ) : list.error ? (
        <LoadError message={list.error} onRetry={list.retry} />
      ) : !current ? (
        <div className="report-empty">
          <b>{T.noFrameworks}</b>
          <p>{me?.role === 'CORP' ? T.noFrameworksCorp : T.noFrameworksConsultant}</p>
          {me?.role === 'CORP' && <Link className="btn" to="/settings">{T.toSettings}</Link>}
        </div>
      ) : (
        <>
          <FrameworkTabs frameworks={frameworks} current={current.code} onPick={pick} />
          <div id="report-tabpanel" role="tabpanel" aria-label={current.name} className="report-body">
            {/* #55 공시 항목별 근거 목록 · 상태 필터 자리 */}
            {/* #66 TNFD LEAP 요약 · 내보내기 자리 */}
          </div>
        </>
      )}

      {/* #40 완료 조건: 보고서 화면에는 이해상충 고지가 늘 보인다 */}
      <ConflictNotice />
    </section>
  );
}

/** 공시 기준 탭. 왼쪽 · 오른쪽 화살표로도 옮긴다 */
function FrameworkTabs({ frameworks, current, onPick }: { frameworks: Framework[]; current: string; onPick: (code: string) => void }) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);
  const onKey = (e: KeyboardEvent, i: number) => {
    const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
    if (!step) return;
    e.preventDefault();
    const next = (i + step + frameworks.length) % frameworks.length;
    onPick(frameworks[next].code);
    refs.current[next]?.focus();
  };
  return (
    <div className="report-tabs" role="tablist" aria-label={T.tabsLabel}>
      {frameworks.map((f, i) => {
        const on = f.code === current;
        return (
          <button key={f.code} ref={el => { refs.current[i] = el; }} type="button" role="tab"
            aria-selected={on} aria-controls="report-tabpanel" tabIndex={on ? 0 : -1}
            onClick={() => onPick(f.code)} onKeyDown={e => onKey(e, i)}>
            {f.name}
          </button>
        );
      })}
    </div>
  );
}

export function LoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <div className="report-error" role="alert">
      <p className="form-error">{message}</p>
      <button type="button" className="btn" onClick={onRetry}>{T.retry}</button>
    </div>
  );
}
