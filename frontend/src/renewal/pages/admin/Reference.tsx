// 관리자: 기준 자료 현황. 무엇이 적용 중인지, 바꾸면 무엇이 달라지고 무엇이 남는지, 코드 수정 없이 바꿀 수 있는지를 한곳에서 본다.
// 공시 기준의 이름 · 판 · 정렬은 여기서 등록하고 고친다. 근거항목은 대조표로 들어온다.

import { useState } from 'react';
import { Link } from 'react-router';
import { api } from '../../lib/api';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading } from '../../components/Common';

interface ReferenceItem {
  code: string; name: string; group: 'REFERENCE' | 'SPATIAL' | 'EXTERNAL'; state: 'ACTIVE' | 'EMPTY' | 'NOT_CONNECTED';
  source: string | null; version: string | null; refDate: string | null; appliedAt: string | null; registeredAt: string | null; rows: number | null;
  change: 'FILE' | 'SETTING' | 'CODE'; changeNote: string; preservation: string; usage: { current: number; older: number } | null;
}
interface FrameworkRow { code: string; name: string; version: string | null; sort: number; indicatorCount: number }

const GROUPS: { key: ReferenceItem['group']; title: string }[] = [
  { key: 'REFERENCE', title: '내부 기준표' }, { key: 'SPATIAL', title: '공간 · 생물 자료' }, { key: 'EXTERNAL', title: '외부 서비스' },
];
const STATE_NAME: Record<ReferenceItem['state'], string> = { ACTIVE: '사용 중', EMPTY: '자료 없음', NOT_CONNECTED: '연결 안 됨' };
const CHANGE_NAME: Record<ReferenceItem['change'], string> = { FILE: '자료 교체', SETTING: '설정 변경', CODE: '코드 수정' };
const SCREEN: Record<string, string> = { INDUSTRY_PRESSURE: '/admin/tables', ISSUE_ACTIVITY: '/admin/tables', FRAMEWORK_INDICATOR: '/admin/tables', ISIC5_MAPPING: '/admin/tables', PROTECTED_AREA: '/admin/layers' };

export function AdminReference() {
  const status = useLoad(() => api.get<ReferenceItem[]>('/admin/reference-status'));
  const frameworks = useLoad(() => api.get<FrameworkRow[]>('/admin/frameworks'));
  const ui = useUI();
  if (!status.data) return <Loading error={status.error} />;
  const edit = (row?: FrameworkRow) => ui.openModal(<FrameworkModal row={row} nextSort={(frameworks.data?.reduce((n, f) => Math.max(n, f.sort), 0) ?? 0) + 1}
    onDone={() => { frameworks.reload(); status.reload(); }} />);
  return (
    <div className="page reference-page">
      <PageHead title="기준 자료" desc="서비스가 쓰는 기준 자료의 출처 · 버전 · 적용 시점입니다. 새 자료를 적용해도 이미 한 진단과 내보낸 보고서는 그대로 남습니다." />
      {GROUPS.map(g => (
        <section key={g.key} className="card">
          <div className="card-h"><h2>{g.title}</h2></div>
          <div className="ref-cols" aria-hidden="true"><span>자료</span><span>적용 버전 · 기준일</span><span>바꾸는 방법</span><span>사업장 최신 진단</span></div>
          {status.data!.filter(i => i.group === g.key).map(i => <ReferenceRow key={i.code} item={i} />)}
        </section>
      ))}
      <section className="card">
        <div className="card-h"><h2>공시 기준 <small>· {frameworks.data?.length ?? 0}개</small></h2><button className="mini" onClick={() => edit()}>공시 기준 등록</button></div>
        <p className="note" style={{ marginTop: 0 }}>근거항목은 컨설팅팀 대조표로 들어옵니다. 근거항목이 없는 공시 기준은 기업 담당자의 선택 목록에 보이지 않습니다.</p>
        {!frameworks.data ? <Loading error={frameworks.error} cards={1} /> : frameworks.data.length === 0 ? <Empty icon="file" title="등록된 공시 기준이 없습니다" desc="" /> :
          <table className="tbl"><thead><tr><th>코드</th><th>이름</th><th>판</th><th className="r">근거항목</th><th className="r">정렬</th><th /></tr></thead>
            <tbody>{frameworks.data.map(f => <tr key={f.code}><td><b>{f.code}</b></td><td>{f.name}</td><td>{f.version ?? '-'}</td><td className="num r">{f.indicatorCount}개</td><td className="num r">{f.sort}</td>
              <td className="r"><button className="linkbtn" onClick={() => edit(f)}>수정</button></td></tr>)}</tbody></table>}
      </section>
    </div>
  );
}

function ReferenceRow({ item: i }: { item: ReferenceItem }) {
  const [open, setOpen] = useState(false);
  const stamp = [i.version, i.refDate && `기준일 ${i.refDate}`].filter(Boolean).join(' · ') || '데이터 없음';
  return (
    <div className={`ref-row ${open ? 'open' : ''}`}>
      <button className="ref-row-h" aria-expanded={open} onClick={() => setOpen(v => !v)}>
        <span className="ref-name"><b>{i.name}</b><small className={`ref-state s-${i.state}`}><i />{STATE_NAME[i.state]}{i.rows != null ? ` · ${i.rows.toLocaleString()}건` : ''}</small></span>
        <span>{stamp}{(i.appliedAt ?? i.registeredAt) && <small className="muted"><br />{i.appliedAt ? `${i.appliedAt.slice(0, 16)} 적용` : `${i.registeredAt!.slice(0, 16)} 등록`}</small>}</span>
        <span>{CHANGE_NAME[i.change]}</span>
        <span className="num">{i.usage ? <>{i.usage.current}곳 현재{i.usage.older > 0 && <b className="ref-older"> · {i.usage.older}곳 이전 버전</b>}</> : '-'}</span>
      </button>
      {open && <dl className="ref-detail">
        {i.source && <div><dt>출처</dt><dd>{i.source}</dd></div>}
        <div><dt>바꾸는 방법</dt><dd>{i.changeNote}{SCREEN[i.code] && <> <Link className="linkbtn" to={SCREEN[i.code]}>화면으로 이동</Link></>}</dd></div>
        <div><dt>과거 결과</dt><dd>{i.preservation}</dd></div>
      </dl>}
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
      {!row && <p className="s">새 공시 기준의 근거항목을 읽어 들이는 규칙은 코드 수정이 필요합니다.</p>}
      <div className="field"><label htmlFor="fwCode">코드</label><input className="inp" id="fwCode" maxLength={20} disabled={!!row} placeholder="예: ISSB_S2" value={code} onChange={e => setCode(e.target.value)} /></div>
      <div className="field"><label htmlFor="fwName">이름</label><input className="inp" id="fwName" maxLength={100} value={name} onChange={e => setName(e.target.value)} /></div>
      <div className="row2">
        <div className="field"><label htmlFor="fwVer">판 <small>선택</small></label><input className="inp" id="fwVer" maxLength={40} value={version} onChange={e => setVersion(e.target.value)} /></div>
        <div className="field"><label htmlFor="fwSort">정렬</label><input className="inp" id="fwSort" inputMode="numeric" value={sort} onChange={e => setSort(e.target.value)} /></div>
      </div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={saving || !name.trim() || !code.trim() || !sortOk} onClick={() => void save()}>저장</button></div>
    </>
  );
}
