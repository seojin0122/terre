// 보고서 가운데(#55): 고른 공시 기준의 근거항목마다 근거와 상태(충족 · 설명 완료 · 미대응)를 보여 주고, 상태로 거른다.
// 고른 상태는 주소 ?status= 에 둔다(없으면 전체). 거르기는 받은 목록을 화면에서 한다.
// 줄마다 오른쪽에 버튼 자리(renderAction)를 둔다 → 근거 입력 · 설명 완료 창(#82)이 여기에 "입력" 버튼을 붙인다.

import type { ReactNode } from 'react';
import { useSearchParams } from 'react-router';
import { reportApi, type ItemStatus, type ReportItem } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import {
  EVIDENCE_CLASSES,
  EVIDENCE_SOURCE_NAME,
  EXPLANATION_KIND_NAME,
  ITEM_STATUSES,
  REPORT_TEXT as T,
} from '../copy/report';

type Filter = ItemStatus | 'all';

const STATUS_NAME = Object.fromEntries(ITEM_STATUSES.map(s => [s.key, s.name])) as Record<ItemStatus, string>;
const CLASS_NAME = Object.fromEntries(EVIDENCE_CLASSES.map(c => [c.key, c.name]));
const dateText = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { dateStyle: 'medium' });

export function ReportEvidenceList({
  framework,
  org,
  renderAction,
}: {
  framework: string;
  org: number | null;
  /** 줄 오른쪽에 붙일 버튼(#82). 없으면 비워 둔다 */
  renderAction?: (item: ReportItem) => ReactNode;
}) {
  const items = useLoad(`items:${framework}:${org}`, () => reportApi.items(framework, { org }), T.loadError);
  const [sp, setSp] = useSearchParams();
  const raw = sp.get('status');
  const filter: Filter = ITEM_STATUSES.some(s => s.key === raw) ? (raw as ItemStatus) : 'all';

  const pick = (next: Filter) =>
    setSp(prev => {
      const p = new URLSearchParams(prev);
      if (next === 'all') p.delete('status');
      else p.set('status', next);
      return p;
    }, { replace: true });

  return (
    <section className="report-card" aria-labelledby="report-items-h">
      <h2 id="report-items-h" className="report-h">{T.itemsTitle}</h2>
      <p className="report-meta">{T.itemsNote}</p>
      {items.loading ? (
        <div className="empty-note">{T.itemsLoading}</div>
      ) : items.error || !items.data ? (
        <LoadError message={items.error ?? T.loadError} retryLabel={T.retry} onRetry={items.retry} />
      ) : items.data.length === 0 ? (
        <div className="empty-note">{T.noItems}</div>
      ) : (
        <ItemList all={items.data} filter={filter} onPick={pick} renderAction={renderAction} />
      )}
    </section>
  );
}

function ItemList({
  all,
  filter,
  onPick,
  renderAction,
}: {
  all: ReportItem[];
  filter: Filter;
  onPick: (f: Filter) => void;
  renderAction?: (item: ReportItem) => ReactNode;
}) {
  const shown = filter === 'all' ? all : all.filter(it => it.status === filter);
  const buttons: { key: Filter; name: string; n: number }[] = [
    { key: 'all', name: T.filterAll, n: all.length },
    ...ITEM_STATUSES.map(s => ({ key: s.key, name: s.name, n: all.filter(it => it.status === s.key).length })),
  ];
  return (
    <>
      <div className="item-filter" role="group" aria-label={T.filterLabel}>
        {buttons.map(b => (
          <button key={b.key} type="button" aria-pressed={filter === b.key} onClick={() => onPick(b.key)}>
            {b.key !== 'all' && <i className={`st-dot st-${b.key}`} aria-hidden="true" />}
            {b.name} <b>{b.n}</b>
          </button>
        ))}
      </div>
      <p className="report-meta" aria-live="polite">{T.shownCount(shown.length, all.length)}</p>
      {shown.length === 0 ? (
        <div className="empty-note">{T.noFilteredItems}</div>
      ) : (
        <ul className="item-list">
          {shown.map(it => (
            <ItemRow key={it.id} it={it} action={renderAction?.(it)} />
          ))}
        </ul>
      )}
    </>
  );
}

function ItemRow({ it, action }: { it: ReportItem; action?: ReactNode }) {
  const meta = [
    it.disclosureCode && (it.disclosureName ? `${it.disclosureCode} ${it.disclosureName}` : it.disclosureCode),
    CLASS_NAME[it.evidenceClass],
    it.leapStage && `LEAP ${it.leapStage}`,
  ].filter(Boolean);
  return (
    <li className="item-row">
      <div className="item-top">
        <span className={`item-status st-${it.status}`}>{STATUS_NAME[it.status]}</span>
        <b className="item-name">{it.name}</b>
        {action && <div className="item-action">{action}</div>}
      </div>
      <p className="item-meta">
        <span className="item-code">{it.code}</span>
        {meta.map(m => <span key={m as string}>{m}</span>)}
      </p>
      <ItemDetail it={it} />
    </li>
  );
}

/** 충족이면 근거 값 · 출처, 설명 완료면 이유, 미대응이면 필요한 자료 */
function ItemDetail({ it }: { it: ReportItem }) {
  if (it.status === 'met' && it.evidence) {
    const e = it.evidence;
    const value = e.valueText ?? (e.valueNum != null ? `${e.valueNum.toLocaleString('ko-KR')}${e.unit ? ` ${e.unit}` : ''}` : '');
    const source = [EVIDENCE_SOURCE_NAME[e.sourceKind], e.sourceLabel, dateText(e.updatedAt)].filter(Boolean).join(' · ');
    return (
      <div className="item-detail">
        {value && <p>{value}</p>}
        <small>{source}</small>
      </div>
    );
  }
  if (it.status === 'explained' && it.explanation) {
    const x = it.explanation;
    return (
      <div className="item-detail">
        <p>
          <b>{EXPLANATION_KIND_NAME[x.kind]}</b> {x.reason}
        </p>
        {x.plan && <small>{T.plan}: {x.plan}</small>}
      </div>
    );
  }
  if (!it.requiredData) return null;
  return (
    <div className="item-detail">
      <small>{T.requiredData}: {it.requiredData}</small>
    </div>
  );
}
