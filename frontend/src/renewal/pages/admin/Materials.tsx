// 관리자: 고객사가 올린 사후환경영향조사를 읽기만 한다(회사 회신: 해당 고객사와 관리자).
// IBAT · WWF BRF 는 약관과 이용 범위를 확인하기 전이라 이 화면에 나오지 않는다.

import { useEffect, useState } from 'react';
import { api } from '../../lib/api';
import { fileSize, referenceText, STATUS_TEXT, type MaterialSummary } from '../../lib/materials';
import { useLoad } from '../../lib/useLoad';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';
import { MaterialDetailLoader } from '../SiteMaterials';

export function AdminMaterials() {
  const { data, error } = useLoad(() => api.get<MaterialSummary[]>('/admin/site-materials'));
  const [selected, setSelected] = useState<number | null>(null);
  // 고른 자료의 원본 · 요약표는 표 아래에 열린다. 눈에 띄도록 그 자리로 옮긴다
  useEffect(() => { if (selected != null) requestAnimationFrame(() => document.getElementById('material-detail')?.scrollIntoView({ block: 'start', behavior: 'smooth' })); }, [selected]);
  if (!data) return <Loading error={error} />;
  return (
    <div className="page material-page">
      <PageHead title="고객사 사후환경영향조사" desc="고객사가 사업장 문서로 등록한 사후환경영향조사의 원본과 요약표를 읽기 전용으로 봅니다." />
      <section className="card">
        <div className="card-h"><h2>등록 자료 <small>· {data.length}건</small></h2></div>
        {data.length === 0 ? <Empty icon="file" title="등록된 자료가 없습니다" desc="" /> : (
          <table className="tbl admin-table"><thead><tr><th>기업</th><th>사업장</th><th>기준 시점</th><th>조사 범위</th><th>파일</th><th>상태</th><th><span className="sr-only">열기</span></th></tr></thead>
            <tbody>{data.map(m => (
              <tr key={m.id} className={m.id === selected ? 'on' : ''}>
                <td>{m.orgName}</td><td>{m.siteName}</td><td>{referenceText(m)}</td><td className="wrap"><div className="clamp3" title={m.surveyScope ?? undefined}>{m.surveyScope ?? '-'}</div></td>
                <td className="num">{m.fileCount}개 · {fileSize(m.sizeBytes)}</td><td className="nowrap">{STATUS_TEXT[m.status]}<br /><small>{m.surveyRows}줄</small></td>
                <td className="r"><button className="row-open" aria-pressed={m.id === selected} onClick={() => setSelected(m.id)}>{m.id === selected ? '보는 중' : '열기'}</button></td>
              </tr>))}</tbody></table>)}
      </section>
      {selected != null && <div id="material-detail" className="material-detail-anchor"><MaterialDetailLoader key={selected} id={selected} /></div>}
    </div>
  );
}
