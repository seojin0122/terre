import { Link, useParams, useSearchParams } from 'react-router';
import { api } from '../lib/api';
import { useAuth } from '../lib/auth';
import { useLoad } from '../lib/useLoad';
import { fileSize } from '../lib/materials';
import { Loading } from '../components/Common';
import { PageHead } from '../layout/Shell';
import { FileAnalysisHistory } from '../components/FileAnalysisHistory';
import { documentReportUrl, documentRevision } from '../lib/evidenceDocuments';

interface EvidenceUpload { id: number; fileName: string; mime: string; sizeBytes: number; createdAt: string; analyses: number }

/** 공시 항목에 직접 첨부한 문서. 자료 목록을 새로 만들거나 사업장 연결을 추정하지 않는다. */
export function EvidenceFilePage() {
  const { id } = useParams();
  const { me } = useAuth();
  const [sp] = useSearchParams();
  const uploadId = documentRevision(id ?? null);
  const list = useLoad(() => uploadId == null ? Promise.resolve(null) : api.get<EvidenceUpload>(`/legacy/uploads/${uploadId}`), [uploadId]);
  const file = list.data;
  const indicatorId = documentRevision(sp.get('evidence'));
  const siteId = documentRevision(sp.get('site'));
  const back = indicatorId == null ? '/report' : documentReportUrl({ framework: sp.get('fw') || me?.frameworks[0] || 'TNFD', indicatorId, siteId });
  if (list.loading || list.error) return <div className="page"><Loading cards={1} error={list.error} />
    {list.error && <button className="linkbtn" onClick={list.reload}>다시 불러오기</button>}<Link className="ghost sm" to={back}>공시 항목으로</Link></div>;
  if (!file) return <div className="page"><PageHead title="파일을 찾을 수 없습니다" right={<Link className="ghost sm" to={back}>공시 항목으로</Link>} /></div>;
  return <div className="page">
    <PageHead title={file.fileName} crumb="근거 첨부 문서" desc={`${fileSize(file.sizeBytes)} · ${file.createdAt.slice(0, 10)} 올림`}
      right={<Link className="ghost sm" to={back}>공시 항목으로</Link>} />
    <section className="card"><a href={`/api/v1/uploads/${file.id}/file`} className="mini" target="_blank" rel="noreferrer">원본 내려받기</a>
      <FileAnalysisHistory uploadId={file.id} fileName={file.fileName} mime={file.mime} indicatorId={indicatorId ?? undefined} siteId={siteId} />
    </section>
  </div>;
}
