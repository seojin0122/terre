// 보고서 근거항목의 PDF 첨부를 검토하는 버튼(#158, 컨설턴트). 수동 근거 저장은 하지 않는다.
// 분석 화면(PdfAnalysisPanel)과 나눠 둔 것은 근거 입력 창이 분석 화면만 가져다 쓰기 위해서다(역할은 부르는 쪽이 넘긴다).

import { useState } from 'react';
import type { ReportItem, Role } from '../lib/api';
import { analysisChoices, pdfEvidenceOf } from '../lib/pdfAnalysis';
import { PdfAnalysisModal } from './PdfAnalysisPanel';

export function PdfReviewAction({ item, siteId, items = [], orgName, role }: {
  item: ReportItem; siteId?: number | null; items?: ReportItem[]; orgName?: string | null; role: Role | undefined;
}) {
  const [open, setOpen] = useState(false);
  const pdf = pdfEvidenceOf(item, siteId);
  if (!pdf) return null;
  const siteName = siteId != null ? item.sites?.find(s => s.siteId === siteId)?.siteName : null;
  return <>
    <button type="button" className="mini ghost" onClick={() => setOpen(true)}>PDF 분석 검토</button>
    {open && <PdfAnalysisModal uploadId={pdf.uploadId} fileName={pdf.fileName} role={role}
      indicators={analysisChoices(items.length ? items : [item])} defaultIndicatorIds={[item.id]}
      orgName={orgName} siteId={siteId ?? null} siteName={siteName} onClose={() => setOpen(false)} />}
  </>;
}
