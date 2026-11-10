import { lazy, Suspense } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { fileSize } from '../lib/materials';
import { Loading } from '../components/Common';
import { PageHead } from '../layout/Shell';

interface LegacyUpload { id: number; fileName: string; mime: string; sizeBytes: number; createdAt: string; analyses: number }
const AnalysisPanel = lazy(() => import('../../pages/PdfAnalysisPanel').then(m => ({ default: m.PdfAnalysisPanel })));

export function LegacyMaterialsList() {
  const list = useLoad(() => api.get<LegacyUpload[]>('/legacy/uploads'));
  if (list.loading) return null;
  if (list.error) return <section className="card"><Loading error={list.error} /></section>;
  if (!list.data?.length) return null;
  return <details className="card legacy-materials">
    <summary>기존 근거 파일 {list.data.length}개</summary>
    <p className="s">이전에 근거에 첨부한 파일과 분석 이력을 확인할 수 있습니다.</p>
    <ul className="doc-list">{list.data.map(file => <li key={file.id} className="doc-li">
      <Link className="doc-row" to={`/materials/legacy/${file.id}`}><span className="material-row">
        <b>{file.fileName}</b><small className="muted">{fileSize(file.sizeBytes)} · 분석 {file.analyses}건</small>
      </span><span className="go" aria-hidden="true">›</span></Link>
    </li>)}</ul>
  </details>;
}

export function LegacyMaterialPage() {
  const { id } = useParams();
  const { me } = useAuth();
  const list = useLoad(() => api.get<LegacyUpload[]>('/legacy/uploads'));
  const file = list.data?.find(row => row.id === Number(id));
  if (list.loading || list.error) return <div className="page"><Loading cards={1} error={list.error} /></div>;
  if (!file) return <div className="page"><PageHead title="파일을 찾을 수 없습니다" right={<Link className="ghost sm" to="/materials">문서 목록</Link>} /></div>;
  return <div className="page legacy-admin">
    <PageHead title={file.fileName} crumb="기존 근거 파일" desc={`${fileSize(file.sizeBytes)} · ${file.createdAt.slice(0, 10)} 올림`}
      right={<Link className="ghost sm" to="/materials">문서 목록</Link>} />
    <section className="card"><a href={`/api/v1/uploads/${file.id}/file`} className="mini" target="_blank" rel="noreferrer">원본 내려받기</a></section>
    {file.mime === 'application/pdf' || /\.pdf$/i.test(file.fileName)
      ? <Suspense fallback={<Loading cards={1} />}><AnalysisPanel key={file.id} uploadId={file.id} fileName={file.fileName} role={me?.role} /></Suspense>
      : <p className="note">PDF 파일에서 문서 근거를 찾을 수 있습니다.</p>}
  </div>;
}
