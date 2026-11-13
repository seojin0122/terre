// 관리자: 공시 기준(보고서 · 첫 설정에서 고르는 기준)의 코드 · 이름 · 판 · 정렬을 등록하고 고친다.
// 근거항목은 컨설팅팀 대조표로 들어온다. 예전에는 기준 자료 화면 아래쪽과 옛 공시 기준 화면 두 곳에 있었는데 이 화면 하나로 모았다.

import { useState } from 'react';
import { Link } from 'react-router';
import { api } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';

interface FrameworkRow { code: string; name: string; version: string | null; sort: number; indicatorCount: number }

export function AdminFrameworks() {
  const frameworks = useLoad(() => api.get<FrameworkRow[]>('/admin/frameworks'));
  const ui = useUI();
  if (!frameworks.data) return <Loading error={frameworks.error} />;
  const rows = [...frameworks.data].sort((a, b) => a.sort - b.sort || a.code.localeCompare(b.code));
  const edit = (row?: FrameworkRow) => ui.openModal(<FrameworkModal row={row}
    nextSort={rows.reduce((n, f) => Math.max(n, f.sort), 0) + 1} onDone={frameworks.reload} />);
  return (
    <div className="page admin-frameworks">
      <PageHead title="공시 기준" desc="보고서와 첫 설정에서 고를 수 있는 공시 기준입니다. 근거항목은 컨설팅팀 대조표로 들어옵니다."
        right={<button className="primary sm" onClick={() => edit()}>+ 공시 기준 등록</button>} />
      <section className="card">
        {rows.length === 0 ? <Empty icon="file" title="등록된 공시 기준이 없습니다" action={<button className="primary sm" onClick={() => edit()}>공시 기준 등록</button>} /> : <>
          <table className="tbl admin-table">
            <thead><tr><th className="r">정렬</th><th>코드</th><th>이름</th><th>판</th><th className="r">근거항목</th><th><span className="sr-only">수정</span></th></tr></thead>
            <tbody>{rows.map(f => (
              <tr key={f.code}>
                <td className="num r">{f.sort}</td>
                <td><b>{f.code}</b></td>
                <td>{f.name}</td>
                <td>{f.version ?? <span className="muted">없음</span>}</td>
                <td className="num r">{f.indicatorCount ? `${f.indicatorCount}개` : <span className="muted">없음</span>}</td>
                <td className="r"><button className="row-open" onClick={() => edit(f)} aria-label={`${f.code} 수정`}>수정</button></td>
              </tr>))}</tbody>
          </table>
          <p className="admin-note admin-note-after">근거항목이 없는 공시 기준은 기업 담당자의 선택 목록에 보이지 않습니다. 근거항목은 <Link className="linkbtn" to="/admin/tables">활동유형 · 대조표 관리</Link>에서 컨설팅팀 대조표로 넣습니다.</p>
        </>}
      </section>
    </div>
  );
}

function FrameworkModal({ row, nextSort, onDone }: { row?: FrameworkRow; nextSort: number; onDone: () => void }) {
  const ui = useUI();
  const [code, setCode] = useState(row?.code ?? '');
  const [name, setName] = useState(row?.name ?? '');
  const [version, setVersion] = useState(row?.version ?? '');
  const [sort, setSort] = useState(String(row?.sort ?? nextSort));
  const [saving, setSaving] = useState(false);
  const sortOk = /^\d+$/.test(sort);
  const save = async () => {
    setSaving(true);
    try {
      const body = { name: name.trim(), version: version.trim() || null, sort: Number(sort) };
      if (row) await api.put(`/admin/frameworks/${encodeURIComponent(row.code)}`, body);
      else await api.post('/admin/frameworks', { code: code.trim(), ...body });
      ui.closeModal(); ui.toast('공시 기준을 저장했습니다'); onDone();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  return (
    <>
      <h3>{row ? '공시 기준 수정' : '공시 기준 등록'}</h3>
      {!row && <p className="s">코드는 등록한 뒤 바꿀 수 없습니다. 새 기준의 근거항목을 읽어 들이는 규칙은 개발팀이 추가해야 합니다.</p>}
      <div className="form-stack">
        <div className="field"><label htmlFor="fwCode">코드</label><input className="inp" id="fwCode" maxLength={20} disabled={!!row} placeholder="예: ISSB_S2" value={code} onChange={e => setCode(e.target.value)} /></div>
        <div className="field"><label htmlFor="fwName">이름</label><input className="inp" id="fwName" maxLength={100} placeholder="예: ISSB S2 기후 관련 공시" value={name} onChange={e => setName(e.target.value)} /></div>
        <div className="row2">
          <div className="field"><label htmlFor="fwVer">판 <small>선택</small></label><input className="inp" id="fwVer" maxLength={40} placeholder="예: 2023" value={version} onChange={e => setVersion(e.target.value)} /></div>
          <div className="field"><label htmlFor="fwSort">정렬 <small>작은 수가 먼저</small></label><input className="inp" id="fwSort" inputMode="numeric" value={sort} onChange={e => setSort(e.target.value)} /></div>
        </div>
      </div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={saving || !name.trim() || !code.trim() || !sortOk} onClick={() => void save()}>저장</button></div>
    </>
  );
}
