import { Link } from 'react-router';

/** 옛 보고서 문서 탭 주소도 사업장 문서의 실제 분석 흐름으로 연결한다. */
export function DocumentEntry({ corp, siteId, siteName }: { corp: boolean; siteId: number | null; siteName?: string | null }) {
  const query = new URLSearchParams({ kind: 'DOCUMENT' });
  if (siteId != null) query.set('site', String(siteId));
  return <section className="card">
    <div className="card-h"><h2>문서에서 근거 찾기</h2></div>
    <p className="s">사업장에 문서를 올리고, 찾은 후보를 원문과 비교한 뒤 필요한 근거를 저장합니다. 저장한 근거는 보고서에 반영됩니다.</p>
    {corp ? <Link className="primary sm" to={`/materials?${query}`}>{siteName ? `${siteName} 문서 보기` : '사업장 문서 보기'}</Link>
      : <p className="note">문서 등록과 AI 근거 찾기는 해당 기업 담당자가 진행합니다. 등록된 근거는 보고서의 공시 항목에서 확인할 수 있습니다.</p>}
  </section>;
}
