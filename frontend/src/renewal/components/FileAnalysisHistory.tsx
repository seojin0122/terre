import { lazy, Suspense, useState } from 'react';
import type { Role } from '../../lib/api';
import { useAuth } from '../lib/auth';

const AnalysisPanel = lazy(() => import('../../pages/PdfAnalysisPanel').then(module => ({ default: module.PdfAnalysisPanel })));

export interface FileAnalysisHistoryProps {
  uploadId: number;
  fileName?: string | null;
  mime?: string | null;
  indicatorId?: number;
  siteId?: number | null;
  siteName?: string | null;
}

/** 해당 첨부의 과거 PDF 분석을 제자리에서 조회한다. 펼치기 전에는 분석 화면·이력을 불러오지 않는다. */
export function FileAnalysisHistory(props: FileAnalysisHistoryProps) {
  const { me } = useAuth();
  const pdf = props.mime?.split(';')[0].trim().toLowerCase() === 'application/pdf' || /\.pdf$/i.test(props.fileName ?? '');
  if (!pdf || !Number.isSafeInteger(props.uploadId) || props.uploadId <= 0) return null;
  const context = `${me?.id}:${me?.role}:${props.uploadId}:${props.indicatorId ?? 'all'}:${props.siteId ?? 'org'}`;
  return <FileHistory key={context} {...props} role={me?.role} />;
}

function FileHistory({ uploadId, fileName, indicatorId, siteId = null, siteName, role }: FileAnalysisHistoryProps & { role: Role | undefined }) {
  const [open, setOpen] = useState(false);
  return (
    <details className="credit file-analysis-history" onToggle={event => setOpen(event.currentTarget.open)}>
      <summary>분석 이력</summary>
      {open && <Suspense fallback={<p className="muted" role="status">분석 이력을 불러오고 있습니다…</p>}>
        <AnalysisPanel key={`${uploadId}:${indicatorId ?? 'all'}:${siteId ?? 'org'}`} uploadId={uploadId} fileName={fileName} role={role}
          siteId={siteId} siteName={siteName} defaultIndicatorIds={indicatorId == null ? [] : [indicatorId]} historyOnly />
      </Suspense>}
    </details>
  );
}
