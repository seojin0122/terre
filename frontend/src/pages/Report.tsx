// 보고서(04 단계). 지도 오른쪽 패널 안에 열린다. 위에서부터
//   공시 기준 탭 · 근거 준비 수준(#54) → 공시 항목별 근거 목록 · 상태 필터(#55) · 근거 입력 · 못 채운 이유 적기(#82)
//   → TNFD LEAP 요약(#66) → 이해상충 고지(#40). 내보내기(#66)는 공시 기준 탭 바로 위
// 고른 공시 기준은 주소 ?framework= 에 둔다. 새로 고쳐도 남고, 아래 구역(#55)도 같은 값을 쓴다.
// 탭은 첫 설정에서 고른 공시 기준. 고른 게 없으면 전체 공시 기준을 보여 준다(기능명세 20행: 보고서에서 대상 프레임워크를 고른다).
// 기업 담당자는 탭 옆 "공시 기준 바꾸기"(#102)로 기준을 바꾼다. 컨설턴트는 보기만 한다.

import { useRef, useState, type KeyboardEvent } from 'react';
import { useSearchParams } from 'react-router';
import { referenceApi, reportApi, type Framework } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { ConflictNotice } from '../components/ConflictNotice';
import { LoadError } from '../components/LoadError';
import { REPORT_TEXT as T } from '../copy/report';
import { ReportEvidenceList } from './ReportEvidenceList';
import { ReportItemAction } from './ReportItemAction';
import { ReportExport } from './ReportExport';
import { FrameworkPickerModal } from './ReportFrameworkPicker';
import { ReportLeap } from './ReportLeap';
import { ReportReadiness } from './ReportReadiness';
import { usePageTitle } from './usePageTitle';
import '../styles/report.css';

export function Report() {
  usePageTitle(T.title);
  const { me } = useAuth();
  const [sp, setSp] = useSearchParams();
  // TODO(API 협의): 컨설턴트는 지도 화면에서 고른 고객사(?org=) 기준. 기업 담당자는 서버가 자기 기업으로 본다
  const org = me?.role === 'CONSULTANT' ? Number(sp.get('org')) || null : null;
  const list = useLoad(`frameworks:${org}`, () => loadTabs(org), T.loadError);
  // TODO(API 협의): 근거 · 못 채운 이유 입력은 기업 담당자만. 컨설턴트는 보기만 한다(#102 와 같은 방식)
  const canInput = me?.role === 'CORP';
  // 저장할 때마다 늘린다. 요약 · 목록이 같은 범위(기업, 컨설턴트면 ?org=)로 서버 값을 다시 받는다
  const [rev, setRev] = useState(0);
  // 공시 기준을 바꾼 뒤의 탭 목록. 기업 담당자만 바꾸고, 기업 담당자의 org 는 늘 null 이라 기업이 섞이지 않는다
  // 위 useLoad 를 다시 받으면(loading) 아래 화면이 다시 그려져 진행 중인 내보내기가 지워지므로, 기존 탭을 둔 채 따로 다시 받는다
  const [changed, setChanged] = useState<Tabs | null>(null);
  const [picking, setPicking] = useState(false);
  // 저장을 여러 번 하면 마지막 저장의 다시 받기만 반영한다
  const reloadSeq = useRef(0);

  const frameworks = (changed ?? list.data)?.frameworks ?? [];
  const all = !!(changed ?? list.data)?.all;
  // 주소에 없거나 목록에 없는 값이면 첫 번째 탭
  const current = frameworks.find(f => f.code === sp.get('framework')) ?? frameworks[0];

  const pick = (code: string) =>
    setSp(prev => {
      const next = new URLSearchParams(prev);
      next.set('framework', code);
      return next;
    }, { replace: true });

  const onChanged = (saved: Framework[]) => {
    setPicking(false);
    const apply = (next: Tabs) => {
      setChanged(next);
      // 보던 탭이 빠졌으면 주소도 새 첫 번째 탭으로 맞춘다(나중에 그 기준을 다시 고르면 갑자기 그 탭으로 가지 않게)
      // 다시 받은 목록이 늦게 와도 그 사이 고른 탭을 덮지 않게, 바꾸는 순간의 주소로 판단한다
      const first = next.frameworks[0]?.code;
      if (first) setSp(prev => {
        if (next.frameworks.some(f => f.code === prev.get('framework'))) return prev;
        const url = new URLSearchParams(prev);
        url.set('framework', first);
        return url;
      }, { replace: true });
    };
    // 받는 동안에는 저장 응답(바뀐 목록)을 먼저 보인다
    apply({ frameworks: saved, all: false });
    // 요약 · 근거 목록 · LEAP 요약도 새 기준으로 다시 받는다
    setRev(r => r + 1);
    // 탭 목록도 서버에서 다시 받는다. 못 받으면 저장 응답 목록을 그대로 둔다(저장은 이미 성공)
    const seq = ++reloadSeq.current;
    loadTabs(org)
      .then(next => seq === reloadSeq.current && apply(next))
      .catch(() => {});
  };

  return (
    <section className="page report">
      <h1 className="page-title">{T.title}</h1>
      <p className="page-desc">{T.desc}</p>

      {list.loading ? (
        <div className="empty-note">{T.frameworksLoading}</div>
      ) : list.error ? (
        <LoadError message={list.error} retryLabel={T.retry} onRetry={list.retry} />
      ) : !current ? (
        <div className="empty-note">{T.noFrameworks}</div>
      ) : (
        <>
          {all && <p className="report-meta">{T.allFrameworks}</p>}
          {/* #66 내보내기(S-16 ①): 보고서 위쪽. 고른 공시 기준 · 범위가 바뀌면 진행을 새로 시작한다 */}
          {/* 기업이 바뀔 때만 새로 그린다. 공시 기준 탭을 바꿔도 진행 중인 내보내기 번호는 기준 · 범위 · 형식별로 남는다 */}
          <ReportExport key={`export:${org}`} framework={current} org={org} />
          <div className="report-tabs-row">
            <FrameworkTabs frameworks={frameworks} current={current.code} onPick={pick} />
            {canInput && (
              <button type="button" className="btn report-change" onClick={() => setPicking(true)}>{T.changeFrameworks}</button>
            )}
          </div>
          {picking && (
            <FrameworkPickerModal selected={all ? [] : frameworks.map(f => f.code)}
              onClose={() => setPicking(false)} onSaved={onChanged} />
          )}
          <div id="report-tabpanel" role="tabpanel" aria-label={current.name} className="report-body">
            <ReportReadiness framework={current.code} org={org} rev={rev} />
            <ReportEvidenceList framework={current.code} org={org} rev={rev}
              renderAction={canInput ? it => <ReportItemAction item={it} scope={{ org }} onSaved={() => setRev(r => r + 1)} /> : undefined} />
            {/* #66 TNFD LEAP 요약(S-20): 보고서 하단, 이해상충 고지 바로 위 */}
            <ReportLeap org={org} rev={rev} />
          </div>
        </>
      )}

      {/* #40 완료 조건: 보고서 화면에는 이해상충 고지가 늘 보인다 */}
      <ConflictNotice />
    </section>
  );
}

/** 탭 목록: 기업이 고른 공시 기준. 하나도 없으면 전체 공시 기준(all=true) */
// TODO(API 협의): 고른 게 없을 때 전체 목록을 서버가 /report/frameworks 에서 줄지, 지금처럼 화면이 /frameworks 로 채울지
type Tabs = { frameworks: Framework[]; all: boolean };
async function loadTabs(org: number | null): Promise<Tabs> {
  const mine = await reportApi.frameworks({ org });
  return mine.length ? { frameworks: mine, all: false } : { frameworks: await referenceApi.frameworks(), all: true };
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
