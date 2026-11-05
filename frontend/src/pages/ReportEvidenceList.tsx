// 보고서 가운데(#55, 화면명세서 S-16 ④): 고른 공시 기준의 근거항목을 공시 항목별로 묶어 상태(충족 · 설명 완료 · 미충족)와 함께 보여 준다.
// 상태로 거르고, 근거 분류(확보완료 · 확보가능 · 기업입력)로 더 좁힌다. 고른 값은 주소 ?status= · ?class= 에 둔다(없으면 전체).
// 거르기는 받은 목록을 화면에서 한다. 항목을 펼치면 근거 · 이유 · 필요한 자료가 보이고,
// 그 아래 버튼 자리(renderAction)에 근거 입력(S-17) · 못 채운 이유 적기(S-18) 버튼(#82)이 붙는다.

import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router';
import { reportApi, type EvidenceClass, type ItemStatus, type ReportItem } from '../lib/api';
import { useKeep } from '../lib/useKeep';
import { useLoad } from '../lib/useLoad';
import { LoadError } from '../components/LoadError';
import {
  EVIDENCE_CLASSES,
  EVIDENCE_SOURCE_NAME,
  EXPLANATION_FIELDS,
  EXPLANATION_KIND_NAME,
  INPUT_TYPE_NAME,
  ITEM_STATUSES,
  REPORT_TEXT as T,
  VERIFICATION_NAME,
} from '../copy/report';
import { evidenceValue } from './reportValue';

/** 이 구역의 id. 요약의 "미충족 N개 바로 보기"가 여기로 내려온다 */
export const ITEMS_SECTION_ID = 'report-items';

const STATUS_NAME = Object.fromEntries(ITEM_STATUSES.map(s => [s.key, s.name])) as Record<ItemStatus, string>;
const CLASS_NAME = Object.fromEntries(EVIDENCE_CLASSES.map(c => [c.key, c.name])) as Record<EvidenceClass, string>;
const dateText = (iso: string) => new Date(iso).toLocaleDateString('ko-KR', { dateStyle: 'medium' });


export function ReportEvidenceList({
  framework,
  org,
  rev = 0,
  renderAction,
  preparingEvidence = null,
  focusReady = true,
  evidenceRequested = false,
}: {
  framework: string;
  org: number | null;
  /** 바뀌면(근거 · 이유를 저장하면) 다시 받는다. 다시 받는 동안에는 받아 둔 목록을 그대로 보여 줘서 펼친 항목이 접히지 않는다 */
  rev?: number;
  /** 펼친 항목 아래에 붙일 버튼(#82). 없으면 비워 둔다 */
  renderAction?: (item: ReportItem) => ReactNode;
  /** 같은 공시 기준·유효한 단계 연결을 확인한 뒤 전달하는 근거항목 ID */
  preparingEvidence?: number | null;
  focusReady?: boolean;
  evidenceRequested?: boolean;
}) {
  const scope = `items:${framework}:${org}`;
  const items = useLoad(`${scope}:${rev}`, () => reportApi.items(framework, { org }), T.loadError);
  const data = useKeep(scope, items.data, items.loading);
  const [sp, setSp] = useSearchParams();
  const rawStatus = sp.get('status');
  const rawClass = sp.get('class');
  const status = ITEM_STATUSES.find(s => s.key === rawStatus)?.key ?? null;
  const cls = EVIDENCE_CLASSES.find(c => c.key === rawClass)?.key ?? null;
  const selected = focusReady && !items.error ? data?.find(item => item.id === preparingEvidence) : undefined;
  const revealed = useRef<string | null>(null);
  // 준비할 항목이 기존 필터에 가려져 있으면 전체 목록에서 먼저 보여 준다.
  useEffect(() => {
    const key = `${scope}:${selected?.id}`;
    if (!selected || revealed.current === key) return;
    revealed.current = key;
    if (!rawStatus && !rawClass) return;
    setSp(prev => { const next = new URLSearchParams(prev); next.delete('status'); next.delete('class'); return next; }, { replace: true });
  }, [selected, scope, rawStatus, rawClass, setSp]);

  const setParam = (key: 'status' | 'class', value: string | null) =>
    setSp(prev => {
      const p = new URLSearchParams(prev);
      if (value) p.set(key, value);
      else p.delete(key);
      return p;
    }, { replace: true });

  return (
    <section id={ITEMS_SECTION_ID} className="report-card" aria-labelledby="report-items-h">
      <h2 id="report-items-h" className="report-h">
        {T.itemsTitle}
        {data && <small className="report-h-count"> · {T.count(data.length)}</small>}
      </h2>
      <p className="report-meta">{T.itemsNote}</p>
      {focusReady && !items.loading && !items.error && evidenceRequested && !selected && <p className="notebox" role="status">
        고른 근거항목이 이 공시 기준에는 없습니다.{' '}
        <button type="button" className="linkbtn" onClick={() => setSp(prev => { const next = new URLSearchParams(prev); next.delete('evidence'); return next; }, { replace: true })}>항목 선택 해제</button>
      </p>}
      {items.loading && !data ? (
        <div className="empty-note">{T.itemsLoading}</div>
      ) : items.error || !data ? (
        <LoadError message={items.error ?? T.loadError} retryLabel={T.retry} onRetry={items.retry} />
      ) : data.length === 0 ? (
        <div className="empty-note">{T.noItems}</div>
      ) : (
        <ItemBrowser
          all={data}
          status={status}
          cls={cls}
          onStatus={v => setParam('status', v)}
          onClass={v => setParam('class', v)}
          renderAction={renderAction}
          preparingEvidence={selected?.id}
          focusReady={focusReady}
        />
      )}
    </section>
  );
}

function ItemBrowser({
  all,
  status,
  cls,
  onStatus,
  onClass,
  renderAction,
  preparingEvidence,
  focusReady,
}: {
  all: ReportItem[];
  status: ItemStatus | null;
  cls: EvidenceClass | null;
  onStatus: (v: ItemStatus | null) => void;
  onClass: (v: EvidenceClass | null) => void;
  renderAction?: (item: ReportItem) => ReactNode;
  preparingEvidence?: number;
  focusReady: boolean;
}) {
  // 상태 버튼 개수는 고른 근거 분류 안에서, 근거 분류 버튼 개수는 고른 상태 안에서 센다
  const inClass = cls ? all.filter(it => it.evidenceClass === cls) : all;
  const inStatus = status ? all.filter(it => it.status === status) : all;
  const shown = inClass.filter(it => !status || it.status === status);
  const [classOpen, setClassOpen] = useState(!!cls);

  return (
    <>
      <div className="item-filter" role="group" aria-label={T.filterLabel}>
        <FilterButton on={!status} label={T.filterAll} n={inClass.length} onClick={() => onStatus(null)} />
        {ITEM_STATUSES.map(s => (
          <FilterButton key={s.key} on={status === s.key} label={s.name} n={inClass.filter(it => it.status === s.key).length}
            dot={`st-${s.key}`} onClick={() => onStatus(s.key)} />
        ))}
      </div>

      {/* 근거 분류로 좁히기: 골라 둔 값이 있으면 처음부터 펼친다 */}
      <details className="item-class-filter" open={classOpen} onToggle={e => setClassOpen(e.currentTarget.open)}>
        <summary>
          {T.classFilter} · {cls ? CLASS_NAME[cls] : T.filterAll}
        </summary>
        <div className="item-filter" role="group" aria-label={T.classFilterLabel}>
          <FilterButton on={!cls} label={T.filterAll} n={inStatus.length} onClick={() => onClass(null)} />
          {EVIDENCE_CLASSES.map(c => (
            <FilterButton key={c.key} on={cls === c.key} label={c.name} n={inStatus.filter(it => it.evidenceClass === c.key).length}
              dot={`ev-${c.key}`} onClick={() => onClass(c.key)} />
          ))}
        </div>
      </details>

      <p className="report-meta item-shown" aria-live="polite">
        {status ? STATUS_NAME[status] : T.anyStatus} · {cls ? CLASS_NAME[cls] : T.anyClass} · {T.shown(shown.length)}
      </p>

      {shown.length === 0 ? (
        <div className="empty-note">{T.noFilteredItems}</div>
      ) : (
        <div className="item-groups">
          {groupByDisclosure(all, shown).map(g => (
            <section key={g.key} className="item-group" aria-label={g.title}>
              <h3 className="item-group-h">
                <span>
                  {g.code && <b>{g.code}</b>} {g.name}
                </span>
                <small>{T.groupMet(g.met, g.total)}</small>
              </h3>
              <ul className="item-list">
                {g.items.map(it => (
                  <ReportEvidenceCard key={`${it.id}:${preparingEvidence === it.id}`} it={it} action={renderAction?.(it)} preparing={preparingEvidence === it.id} focusReady={focusReady} />
                ))}
              </ul>
            </section>
          ))}
        </div>
      )}
    </>
  );
}

function FilterButton({ on, label, n, dot, onClick }: { on: boolean; label: string; n: number; dot?: string; onClick: () => void }) {
  return (
    <button type="button" aria-pressed={on} onClick={onClick}>
      {dot && <i className={`st-dot ${dot}`} aria-hidden="true" />}
      {label} <b>{n}</b>
    </button>
  );
}

interface Group {
  key: string;
  code: string | null;
  name: string;
  title: string;
  /** 거르기와 상관없이 그 공시 항목의 충족 수 · 전체 수 */
  met: number;
  total: number;
  /** 거른 뒤 보일 근거항목 */
  items: ReportItem[];
}

// TODO(API 협의): 공시 항목별 묶음을 서버가 줄지. 지금은 disclosureCode 로 화면이 묶는다(처음 나온 순서, 항목 순서는 서버 순서 그대로)
/** 공시 항목(disclosureCode)별로 묶는다. 보일 항목이 없는 공시 항목은 뺀다 */
function groupByDisclosure(all: ReportItem[], shown: ReportItem[]): Group[] {
  const groups = new Map<string, Group>();
  for (const it of all) {
    const key = it.disclosureCode ?? '';
    let g = groups.get(key);
    if (!g) {
      const name = it.disclosureCode ? (it.disclosureName ?? '') : T.noDisclosure;
      g = { key, code: it.disclosureCode, name, title: [it.disclosureCode, name].filter(Boolean).join(' '), met: 0, total: 0, items: [] };
      groups.set(key, g);
    }
    g.total += 1;
    if (it.status === 'met') g.met += 1;
  }
  // shown 은 all 을 순서대로 거른 것이라 그대로 넣는다(id 로 다시 찾지 않아서 id 가 겹쳐도 거른 항목이 섞이지 않는다)
  for (const it of shown) groups.get(it.disclosureCode ?? '')!.items.push(it);
  return [...groups.values()].filter(g => g.items.length > 0);
}

/** 근거항목 하나. 머리(이름 · 배지)를 누르면 펼친다 */
export function ReportEvidenceCard({ it, action, preparing = false, focusReady = true }: { it: ReportItem; action?: ReactNode; preparing?: boolean; focusReady?: boolean }) {
  const [open, setOpen] = useState(preparing);
  const card = useRef<HTMLLIElement>(null);
  const button = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    if (!preparing || !focusReady) return;
    const frame = requestAnimationFrame(() => {
      button.current?.focus({ preventScroll: true });
      card.current?.scrollIntoView({ block: 'start' });
    });
    return () => cancelAnimationFrame(frame);
  }, [preparing, focusReady]);
  const bodyId = `item-${it.id}-body`;
  const inputName = it.inputType ? INPUT_TYPE_NAME[it.inputType] : undefined;
  return (
    <li ref={card} className={`item-card${open ? ' open' : ''}${preparing ? ' report-preparing' : ''}`}>
      <button ref={button} type="button" className="item-head" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen(o => !o)}>
        <span className="item-title">
          <b>{it.name}</b>
          {preparing && <small className="report-preparing-label">준비 중인 근거</small>}
          <small>{T.stateLine[it.status]}</small>
        </span>
        <span className="item-badges">
          <span className={`item-status st-${it.status}`}>{STATUS_NAME[it.status]}</span>
          <span className="item-badge">{CLASS_NAME[it.evidenceClass]}</span>
          {inputName && <span className="item-type">{inputName}</span>}
        </span>
        <i className="item-caret" aria-hidden="true" />
      </button>
      {open && (
        <div id={bodyId} className="item-body">
          <ItemDetail it={it} />
          <p className="item-meta">
            <span>{it.code}</span>
            {it.leapStage && <span>LEAP {it.leapStage}</span>}
          </p>
          {action && <div className="item-action">{action}</div>}
        </div>
      )}
    </li>
  );
}

/** 충족이면 근거 값 · 출처 · 신뢰도, 설명 완료면 이유 · 계획 · 추정값. 늘 필요한 자료를 같이 보여 준다 */
function ItemDetail({ it }: { it: ReportItem }) {
  const rows: { label: string; value: ReactNode }[] = [];
  if (it.status === 'met' && it.evidence) {
    const e = it.evidence;
    const value = evidenceValue(e.valueText, e.valueNum, e.unit);
    if (value) rows.push({ label: T.evidence, value });
    if (e.fileName) rows.push({ label: T.attachedFile, value: e.fileName });
    rows.push({ label: T.source, value: [EVIDENCE_SOURCE_NAME[e.sourceKind], e.sourceLabel, dateText(e.updatedAt)].filter(Boolean).join(' · ') });
    // 신뢰도는 서버가 정한 값 그대로(입력했다고 화면이 Verified 로 바꾸지 않는다)
    rows.push({ label: T.verification, value: <span className={`item-verify vf-${e.verification}`}>{VERIFICATION_NAME[e.verification]}</span> });
  }
  if (it.status === 'explained' && it.explanation) {
    const x = it.explanation;
    if (x.reason) rows.push({ label: EXPLANATION_KIND_NAME[x.kind], value: x.reason });
    if (x.plan) rows.push({ label: T.plan, value: x.plan });
    // TODO(API 협의): 추정값의 신뢰도를 서버가 따로 줄지. 지금은 화면명세 S-18 대로 추정값은 늘 Potential
    if (x.estimateValue) rows.push({
      label: EXPLANATION_FIELDS.estimateValue.label,
      value: <>{x.estimateValue} <span className="item-verify vf-POTENTIAL">{VERIFICATION_NAME.POTENTIAL}</span></>,
    });
    if (x.method) rows.push({ label: EXPLANATION_FIELDS.method.label, value: x.method });
    if (x.assumption) rows.push({ label: EXPLANATION_FIELDS.assumption.label, value: x.assumption });
  }
  if (it.requiredData) rows.push({ label: T.requiredData, value: it.requiredData });
  const sites = it.sites ?? [];
  if (!rows.length && !sites.length) return null;
  return (
    <>
    {rows.length > 0 && (
    <dl className="item-detail">
      {rows.map(r => (
        <div key={r.label}>
          <dt>{r.label}</dt>
          <dd>{r.value}</dd>
        </div>
      ))}
    </dl>
    )}
    {sites.length > 0 && <div className="report-site-evidence" aria-label="사업장별 근거">
      {sites.map(site => <section key={site.siteId} className="report-site-evidence-row">
        <h4>{site.siteName} <small>{STATUS_NAME[site.status]}</small></h4>
        <ItemDetail it={{ ...it, requiredData: null, sites: [], status: site.status, evidence: site.evidence ?? null, explanation: site.explanation ?? null }} />
        {!site.evidence && !site.explanation && <p className="report-meta">아직 입력한 근거가 없습니다.</p>}
      </section>)}
    </div>}
    </>
  );
}
