import { Link } from 'react-router';
import type { MaterialDetail } from '../lib/materials';
import { documentReportUrl } from '../lib/evidenceDocuments';

/** 파일을 실제로 근거로 사용하는 항목만 보여 준다. 문서 등록만으로 충족 처리하지 않는다. */
export function DocumentConnections({ links }: { links: MaterialDetail['evidenceLinks'] }) {
  if (!links?.length) return null;
  return <section className="card">
    <div className="card-h"><h2>연결된 공시 항목</h2></div>
    <ul className="ev-lines">{links.map(link => <li key={`${link.indicatorId}:${link.siteId ?? 'org'}:${link.fileId}`}>
      <Link className="linkbtn" to={documentReportUrl(link)}>{link.code} · {link.name}</Link>
      <small className="muted"> · {link.siteName ?? '기업 공통'}{link.pageRef ? ` · ${link.pageRef}` : ''}</small>
    </li>)}</ul>
  </section>;
}
