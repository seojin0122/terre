// 근거 목록에서 펼친 항목 아래 버튼(#82): 근거 입력(S-17) · 채우지 못한 이유 적기(S-18). 누르면 대화상자를 연다.
// 버튼은 항목 상태와 상관없이 보인다(충족 항목은 근거를 고치고, 설명 완료 항목은 이유를 고친다). 창을 열면 기존 값을 채워 둔다.

import { useState } from 'react';
import { useSearchParams } from 'react-router';
import type { ReportItem, ReportScope } from '../lib/api';
import { needsEvidenceSite, reportInputTarget } from '../lib/reportItemScope';
import { REPORT_TEXT as T } from '../copy/report';
import { EvidenceModal } from './ReportEvidenceForm';
import { ExplanationModal } from './ReportExplanationForm';

// TODO(API 협의): 지도 · 자동 계산으로 Terre 가 확보하는 근거(auto · map)는 직접 입력을 막을지. 지금은 근거 입력 버튼을 숨긴다
const AUTO_INPUT = new Set(['auto', 'map']);

/** 펼친 근거항목 하나의 버튼들. 저장에 성공하면 창을 닫고 onSaved(요약 · 목록 다시 받기) */
export function ReportItemAction({ item, scope, onSaved }: { item: ReportItem; scope: ReportScope; onSaved: () => void }) {
  const [open, setOpen] = useState<'evidence' | 'explanation' | null>(null);
  const [sp] = useSearchParams();
  const [chosenSite, setChosenSite] = useState<number | null | undefined>(undefined);
  const needsSite = needsEvidenceSite(item);
  const fixedSite = needsSite && scope.site != null;
  const requestedSite = scope.site ?? Number(sp.get('site'));
  const selectedSite = fixedSite ? scope.site! : chosenSite === undefined
    ? (item.sites?.some(row => row.siteId === requestedSite) ? requestedSite : null) : chosenSite;
  const target = reportInputTarget(item, scope, selectedSite);
  const saved = () => {
    setOpen(null);
    onSaved();
  };
  const canEvidence = item.rule != null ? item.rule === 'corp' : !AUTO_INPUT.has(item.inputType ?? '');
  return (
    <>
      {needsSite && !fixedSite && <label className="report-input-site" htmlFor={`report-input-site-${item.id}`}>
        입력할 사업장
        <select className="inp" id={`report-input-site-${item.id}`} value={selectedSite ?? ''} disabled={open !== null}
          onChange={e => setChosenSite(e.target.value ? Number(e.target.value) : null)}>
          <option value="">사업장을 골라 주세요</option>
          {(item.sites ?? []).map(site => <option key={site.siteId} value={site.siteId}>{site.siteName}</option>)}
        </select>
      </label>}
      {canEvidence && (
        <button type="button" className="mini" disabled={!target} onClick={() => setOpen('evidence')}>{target?.item.status === 'met' ? '근거 고치기' : T.actionEvidence}</button>
      )}
      {target?.item.status !== 'met' && <button type="button" className="mini ghost" disabled={!target} onClick={() => setOpen('explanation')}>{target?.item.explanation ? '설명 고치기' : T.actionExplain}</button>}
      {open === 'evidence' && target && <EvidenceModal key={`${item.id}:${target.scope.site ?? 'org'}`} item={target.item} scope={target.scope} onClose={() => setOpen(null)} onSaved={saved} />}
      {open === 'explanation' && target && <ExplanationModal key={`${item.id}:${target.scope.site ?? 'org'}`} item={target.item} scope={target.scope} onClose={() => setOpen(null)} onSaved={saved} />}
    </>
  );
}
