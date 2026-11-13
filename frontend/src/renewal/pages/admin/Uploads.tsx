// 관리자: 업로드 현황(기능명세 35행). 컨설턴트 · 관리자가 올린 파일의 이름 · 종류 · 용량 · 올린 사람 · 프로젝트 · 저장 여부(형식 오류)

import { api } from '../../lib/api';
import { ROLE_NAME } from '../../lib/format';
import { useLoad } from '../../lib/useLoad';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';

interface UploadLogRow {
  id: number; kind: string; fileName: string; sizeBytes: number; uploadedBy: string | null; uploaderRole: string | null;
  projectId: number | null; project: string | null; saved: boolean; rowsSaved: number | null; message: string | null; createdAt: string;
}

const KIND_NAME: Record<string, string> = {
  OBSERVATION_CSV: '종 관측 기록(CSV)', COMPANY_TABLES: '대조표(엑셀)', LAYER_GEOJSON: '지도 레이어(GeoJSON)',
  MONITORING_CSV: '모니터링 측정값(CSV)', EVIDENCE_DOC: '근거 문서',
};

const size = (b: number) => (b >= 1024 * 1024 ? `${(b / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(b / 1024))} KB`);

export function AdminUploads() {
  const { data, error } = useLoad(() => api.get<UploadLogRow[]>('/admin/uploads'));
  if (!data) return <Loading error={error} />;
  const failed = data.filter(u => !u.saved).length;
  return (
    <div className="page">
      <PageHead title="업로드 현황" desc="컨설턴트와 관리자의 최근 파일 등록 기록을 최대 500건 표시합니다. 파일별 저장 여부와 처리 결과를 확인할 수 있습니다." />
      <section className="card">
        <div className="card-h"><h2>등록 기록 <small>총 {data.length}건{failed ? `, 미저장 ${failed}건` : ''}</small></h2></div>
        {data.length === 0 ? <Empty icon="file" title="파일 등록 기록이 없습니다" desc="종 관측 기록, 대조표 또는 지도 레이어를 등록하면 이력을 확인할 수 있습니다." />
          : <table className="tbl admin-table"><thead><tr><th>파일</th><th>종류</th><th className="r">용량</th><th>등록자</th><th>프로젝트</th><th>저장 상태</th><th>등록 일시</th></tr></thead><tbody>
            {data.map(u => (
              <tr key={u.id}>
                <td className="any"><b>{u.fileName}</b>{u.message && <><br /><small>{u.message}</small></>}</td>
                <td><small>{KIND_NAME[u.kind] ?? u.kind}</small></td>
                <td className="num r">{size(u.sizeBytes)}</td>
                <td>{u.uploadedBy ?? '-'}{u.uploaderRole && (ROLE_NAME[u.uploaderRole] ?? u.uploaderRole) !== u.uploadedBy && <><br /><small>{ROLE_NAME[u.uploaderRole] ?? u.uploaderRole}</small></>}</td>
                <td><small>{u.project ?? '-'}</small></td>
                <td>{u.saved ? <span className="st done">저장 완료{u.rowsSaved != null ? ` / ${u.rowsSaved.toLocaleString()}건` : ''}</span>
                  : <span className="st fail">저장되지 않음</span>}</td>
                <td className="num"><small>{u.createdAt.slice(0, 16).replace('T', ' ')}</small></td>
              </tr>))}
          </tbody></table>}
      </section>
    </div>
  );
}
