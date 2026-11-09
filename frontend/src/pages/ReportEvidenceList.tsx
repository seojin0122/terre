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
const STATUS_STYLE = { met: 'ok', explained: 'ex', unmet: 'open' };
const CLASS_STYLE = { SECURED: 'done', OBTAINABLE: 'can', CORP_INPUT: 'corp' };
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
  /** items 는 같은 공시 기준의 전체 근거항목(PDF 분석에서 같이 고를 지표 #158) */
  renderAction?: (item: ReportItem, siteId?: number, items?: ReportItem[]) => ReactNode;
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
    <section id={ITEMS_SECTION_ID} className="report-card card report-evidence" aria-labelledby="report-items-h">
      <div className="card-h"><h2 id="report-items-h" className="report-h">
        {T.itemsTitle}
        {data && <small className="report-h-count"> · {T.count(data.length)}</small>}
      </h2></div>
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
  renderAction?: (item: ReportItem, siteId?: number, items?: ReportItem[]) => ReactNode;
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
      <div className="item-filter report-status-filter" role="group" aria-label={T.filterLabel}>
        <FilterButton on={!status} label={T.filterAll} n={inClass.length} onClick={() => onStatus(null)} />
        {ITEM_STATUSES.map(s => (
          <FilterButton key={s.key} on={status === s.key} label={s.name} n={inClass.filter(it => it.status === s.key).length}
            dot={`st-${s.key}`} onClick={() => onStatus(s.key)} />
        ))}
      </div>

      {/* 근거 분류로 좁히기: 골라 둔 값이 있으면 처음부터 펼친다 */}
      <details className="item-class-filter report-classification" open={classOpen} onToggle={e => setClassOpen(e.currentTarget.open)}>
        <summary>
          {T.classFilter} · {cls ? CLASS_NAME[cls] : T.filterAll}
        </summary>
        <div className="item-filter report-class-filters" role="group" aria-label={T.classFilterLabel}>
          <FilterButton on={!cls} label={T.filterAll} n={inStatus.length} onClick={() => onClass(null)} />
          {EVIDENCE_CLASSES.map(c => (
            <FilterButton key={c.key} on={cls === c.key} label={c.name} n={inStatus.filter(it => it.evidenceClass === c.key).length}
              dot={`ev-${c.key}`} onClick={() => onClass(c.key)} />
          ))}
        </div>
      </details>

      <p className="report-meta item-shown report-filter-result" aria-live="polite">
        {status ? STATUS_NAME[status] : T.anyStatus} · {cls ? CLASS_NAME[cls] : T.anyClass} · {T.shown(shown.length)}
      </p>

      {shown.length === 0 ? (
        <div className="empty-note">{T.noFilteredItems}</div>
      ) : (
        <div className="item-groups">
          {groupByDisclosure(all, shown).map(g => (
            <section key={g.key} className="item-group disc" aria-label={g.title}>
              <h3 className="item-group-h disc-h">
                <b>{g.code}</b><span>{g.name}</span>
                <span className="muted">{T.groupMet(g.met, g.total)}</span>
              </h3>
              <ul className="item-list ind-table">
                {g.items.map(it => (
                  <ReportEvidenceCard key={`${it.id}:${preparingEvidence === it.id}`} it={it}
                    action={it.rule === 'corp' && it.siteScoped ? undefined : renderAction?.(it, undefined, all)}
                    renderSiteAction={it.rule === 'corp' && it.siteScoped && renderAction ? siteId => renderAction(it, siteId, all) : undefined}
                    preparing={preparingEvidence === it.id} focusReady={focusReady} />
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
    <button type="button" className={on ? 'on' : undefined} aria-pressed={on} onClick={onClick}>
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
export function ReportEvidenceCard({ it, action, renderSiteAction, preparing = false, focusReady = true }: { it: ReportItem; action?: ReactNode; renderSiteAction?: (siteId: number) => ReactNode; preparing?: boolean; focusReady?: boolean }) {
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
    <li ref={card} className={`item-card ind2${open ? ' open' : ''}${preparing ? ' report-preparing' : ''}`}>
      <button ref={button} type="button" className="item-head ind2-h" aria-expanded={open} aria-controls={bodyId} onClick={() => setOpen(o => !o)}>
        <span className="report-ind-title">
          <span className="nm">{it.name}</span>
          <span className="chev" aria-hidden="true">{open ? '▴' : '▾'}</span>
        </span>
        <span className="report-ind-meta">
          {preparing && <span className="report-preparing-label">준비 중인 근거</span>}
          <span className={`st ${STATUS_STYLE[it.status]}`}>{STATUS_NAME[it.status]}</span>
          <span className={`st ${CLASS_STYLE[it.evidenceClass]}`}>{CLASS_NAME[it.evidenceClass]}</span>
          {it.rule === 'corp' && inputName && <small>{inputName}</small>}
          {it.siteScoped && <small>사업장 {(it.sites ?? []).filter(site => site.status === 'met').length}/{it.sites?.length ?? 0} 충족</small>}
        </span>
      </button>
      {open && (
        <div id={bodyId} className="item-body ind2-b">
          {it.requiredData && <div className="guide"><b>무엇을 넣으면 되나요?</b>{it.requiredData}</div>}
          <ItemDetail it={it} renderSiteAction={renderSiteAction} />
          {action && <div className="item-action">{action}</div>}
        </div>
      )}
    </li>
  );
}

/** 충족이면 근거 값 · 출처 · 신뢰도, 설명 완료면 이유 · 계획 · 추정값. 늘 필요한 자료를 같이 보여 준다 */
function ItemDetail({ it, renderSiteAction }: { it: ReportItem; renderSiteAction?: (siteId: number) => ReactNode }) {
  const sites = it.sites ?? [];
  return <>
    <div className="kvs plain report-item-definition">
      <div className="kv"><span>근거 분류</span><b>{CLASS_NAME[it.evidenceClass]}</b></div>
      {it.rule === 'corp' && it.inputType && <div className="kv"><span>입력 방식</span><b>{INPUT_TYPE_NAME[it.inputType] ?? it.inputType}</b></div>}
      {it.supplyChannel && <div className="kv"><span>근거 받는 곳</span><b>{it.supplyChannel}</b></div>}
      {it.leapStage && <div className="kv"><span>TNFD LEAP 단계</span><b>{it.leapStage}</b></div>}
    </div>
    {sites.length > 0 ? <div className="report-site-evidence" aria-label="사업장별 근거">
      {it.rule === 'corp' && it.siteScoped && <p className="note">사업장마다 따로 넣는 항목입니다. 모든 사업장을 채워야 기업 전체가 충족됩니다.</p>}
      {sites.map(site => <section key={site.siteId} className="site-state">
        <div className="ss-h"><b>{site.siteName}</b><span className={`st ${STATUS_STYLE[site.status]}`}>{STATUS_NAME[site.status]}</span></div>
        <EvidenceDetail evidence={site.evidence ?? null} explanation={site.explanation ?? null} status={site.status} />
        {renderSiteAction && <div className="btns left item-action">{renderSiteAction(site.siteId)}</div>}
      </section>)}
    </div> : it.rule === 'corp' && it.siteScoped ? <p className="muted">사업장을 등록하면 사업장마다 입력할 수 있습니다.</p>
      : <EvidenceDetail evidence={it.evidence} explanation={it.explanation} status={it.status} />}
  </>;
}

function EvidenceDetail({ evidence, explanation, status }: Pick<ReportItem, 'evidence' | 'explanation' | 'status'>) {
  return <>
    {evidence && <div className="evd">
      <div>{evidenceValue(evidence.valueText, evidence.valueNum, evidence.unit) || (evidence.fileName ? '(파일만 첨부)' : '')}
        {evidence.fileName && <> · 파일: {evidence.uploadId ? <a href={`/api/v1/uploads/${evidence.uploadId}/file`} download>{evidence.fileName}</a> : evidence.fileName}</>}
      </div>
      <small className="src">{[EVIDENCE_SOURCE_NAME[evidence.sourceKind], evidence.sourceLabel, dateText(evidence.updatedAt)].filter(Boolean).join(' · ')} · {VERIFICATION_NAME[evidence.verification]}</small>
    </div>}
    {status === 'explained' && explanation && <div className="explain">
      <b>설명 완료 · {EXPLANATION_KIND_NAME[explanation.kind]}</b>
      {explanation.reason && <span>{explanation.reason}</span>}
      {explanation.estimateValue && <span>{EXPLANATION_FIELDS.estimateValue.label}: <b>{explanation.estimateValue}</b></span>}
      {explanation.method && <span>산출 방법: {explanation.method}</span>}
      {explanation.assumption && <span>가정: {explanation.assumption}</span>}
      {explanation.plan && <small>개선 계획: {explanation.plan}</small>}
    </div>}
    {!evidence && !explanation && <p className="muted">아직 근거가 없습니다.</p>}
  </>;
}
