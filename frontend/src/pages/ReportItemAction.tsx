// 근거 목록에서 펼친 항목 아래 버튼(#82): 근거 입력(S-17) · 채우지 못한 이유 적기(S-18). 누르면 대화상자를 연다.
// 버튼은 항목 상태와 상관없이 보인다(충족 항목은 근거를 고치고, 설명 완료 항목은 이유를 고친다). 창을 열면 기존 값을 채워 둔다.

import { useState } from 'react';
import type { ReportItem, ReportScope } from '../lib/api';
import { REPORT_TEXT as T } from '../copy/report';
import { EvidenceModal } from './ReportEvidenceForm';
import { ExplanationModal } from './ReportExplanationForm';

// TODO(API 협의): 지도 · 자동 계산으로 Terre 가 확보하는 근거(auto · map)는 직접 입력을 막을지. 지금은 근거 입력 버튼을 숨긴다
const AUTO_INPUT = new Set(['auto', 'map']);

/** 펼친 근거항목 하나의 버튼들. 저장에 성공하면 창을 닫고 onSaved(요약 · 목록 다시 받기) */
export function ReportItemAction({ item, scope, onSaved }: { item: ReportItem; scope: ReportScope; onSaved: () => void }) {
  const [open, setOpen] = useState<'evidence' | 'explanation' | null>(null);
  const saved = () => {
    setOpen(null);
    onSaved();
  };
  const canEvidence = !AUTO_INPUT.has(item.inputType ?? '');
  return (
    <>
      {canEvidence && (
        <button type="button" className="btn" onClick={() => setOpen('evidence')}>{T.actionEvidence}</button>
      )}
      <button type="button" className="btn" onClick={() => setOpen('explanation')}>{T.actionExplain}</button>
      {open === 'evidence' && <EvidenceModal item={item} scope={scope} onClose={() => setOpen(null)} onSaved={saved} />}
      {open === 'explanation' && <ExplanationModal item={item} scope={scope} onClose={() => setOpen(null)} onSaved={saved} />}
    </>
  );
}
