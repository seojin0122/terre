// 관리자: 활동유형 · 대조표 관리(기능명세 34행). 대조표 3종(업종-압력 · 이슈-활동 · 공시 지표)
// 세 표 모두 컨설팅팀 대조표 엑셀 한 파일로 함께 올린다: 확인(오류 · 경고 · 읽은 수) → 적용(새 버전, 확정)
// 업종-압력 · 이슈-활동은 예전 버전으로 되돌릴 수 있고, 공시 지표는 같은 번호를 덮어쓴다. 진단은 계산에 쓴 버전을 결과에 남긴다

import { useEffect, useState } from 'react';
import { useLocation } from 'react-router';
import { api, ApiError } from '../../lib/api';
import { fwShort } from '../../lib/format';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { PageHead } from '../../layout/Shell';
import { Empty, Loading, Spinner } from '../../components/Common';
import { Isic5Mappings } from './Isic5Mappings';

interface Version {
  id: number; label: string; fileName: string | null; uploadedAt: string; active: boolean; uploadedBy: string | null;
  dataVersion: string | null; refDate: string | null; usedBy: number;
}
interface Table { kind: string; name: string; rows: number; versions: Version[] }
/** 컨설팅팀 대조표 올리기 결과 */
interface CompanyCheck {
  dataVersion: string | null; refDate: string | null; pressures: number; industries: number; multiIsic: number; energySources: number;
  issues: number; activities: number; errors: string[]; errorCount: number; warnings: string[]; ok: boolean; applied: boolean;
  label?: string; moved: string[];
  /** 읽은 공시 근거항목 수(공시 지표 시트)와 공시 기준별 수 */
  indicators?: number; indicatorsByFramework?: Record<string, number>;
}

const DESC: Record<string, string> = {
  INDUSTRY_PRESSURE: 'KSIC 업종별 ENCORE 압력 13개의 수준과 발전원 값입니다. 매우 높음부터 매우 낮음까지의 5단계와 연관 없음, 데이터 없음을 구분합니다. 진단의 압력 수준과 확인 우선 그룹 산정에 사용합니다.',
  ISSUE_ACTIVITY: '이슈별 압력과 보전·복원 활동의 연결 자료입니다. 활동의 완화 위계, 난이도와 기대효과를 포함하며 액션의 활동 추천에 사용합니다.',
  FRAMEWORK_INDICATOR: '공시 기준별 지표와 근거항목, 근거 분류, 입력 방식 및 LEAP 단계입니다. 근거 분류는 확보완료, 확보가능, 기업입력으로 나누며 보고서의 대응률 산정에 사용합니다.',
};

export function AdminTables() {
  const { data, error, reload } = useLoad(() => api.get<Table[]>('/admin/tables'));
  const { hash } = useLocation();
  // 예전 ISIC5 연계 메뉴(/admin/isic5)는 이 화면의 국제 업종 연계로 온다
  useEffect(() => { if (data && hash) document.getElementById(hash.slice(1))?.scrollIntoView({ block: 'start' }); }, [!!data, hash]); // eslint-disable-line react-hooks/exhaustive-deps
  if (!data) return <Loading error={error} />;
  return (
    <div className="page">
      <PageHead title="활동유형 · 대조표 관리" desc="진단, 액션과 보고서의 기준 자료를 관리합니다. 새 파일을 적용하면 이후 진단에 반영되며, 이전 진단의 결과와 당시 기준은 유지됩니다." />
      <CompanyCard onChange={reload} />
      <Isic5Mappings />
      {data.map(t => <TableCard key={t.kind} t={t} onChange={reload} />)}
    </div>
  );
}

/** 컨설팅팀 대조표(개발자용 엑셀)를 통째로 올린다: 고르면 바로 확인하고, 오류가 없으면 적용 */
function CompanyCard({ onChange }: { onChange: () => void }) {
  const ui = useUI();
  const [file, setFile] = useState<File | null>(null);
  const [label, setLabel] = useState('');
  const [res, setRes] = useState<CompanyCheck | null>(null);
  const [busy, setBusy] = useState(false);
  const send = async (apply: boolean, f = file) => {
    if (!f) return;
    setBusy(true);
    try {
      const form = new FormData();
      form.append('file', f);
      if (label.trim()) form.append('label', label.trim());
      const r = await api.upload<CompanyCheck>(`/admin/tables/company?apply=${apply}`, form);
      setRes(r);
      if (r.applied) { ui.toast(`${r.label ?? '새'} 버전을 적용했습니다`); setFile(null); setLabel(''); onChange(); }
    } catch (e) { setRes(null); ui.toast(e instanceof ApiError ? e.message : '파일을 확인하지 못했습니다'); } finally { setBusy(false); }
  };
  return (
    <section className="card">
      <div className="card-h"><h2>컨설팅팀 대조표 등록 <small>업종-압력, 이슈-활동, 공시 지표 일괄 등록</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>10MB 이하 .xlsx 파일 하나를 선택해 내용을 확인하세요. 오류가 없으면 "대조표 적용"을 눌러 새 버전을 반영할 수 있습니다. 이전 버전은 이력에 남고, 파일 등록 기록은 업로드 현황에서 확인할 수 있습니다.</p>
      <div className="tbl-up">
        <input className="inp" aria-label="대조표 버전 이름" placeholder="버전 이름(비우면 파일의 버전으로)" value={label} maxLength={100} onChange={e => setLabel(e.target.value)} />
        <label className="ghost file-pick"><input type="file" hidden accept=".xlsx" onChange={e => { const f = e.target.files?.[0] ?? null; setFile(f); setRes(null); if (f) send(false, f); e.target.value = ''; }} />
          {file ? file.name : '엑셀 파일 선택'}</label>
        {file && !busy && <button className="ghost" onClick={() => send(false)}>다시 확인</button>}
        {busy && <span className="muted"><Spinner />처리 중…</span>}
      </div>
      {res && <div className={`tbl-check ${res.ok ? 'ok' : 'bad'}`}>
        {res.applied ? <b>적용했습니다{res.label ? ` · ${res.label}` : ''}</b>
          : res.ok ? <b>대조표 확인 완료. 새 버전으로 적용할 수 있습니다.</b> : <b>오류 {res.errorCount}개: 수정한 뒤 다시 등록하세요</b>}
        <div className="kvs plain kv-left">
          <div className="kv"><span>대조표 버전 / 기준일</span><b>{res.dataVersion ?? '파일에 없음'} / {res.refDate ?? '파일에 없음'}</b></div>
          <div className="kv"><span>업종(KSIC)</span><b>{res.industries.toLocaleString()}개 <small>(복수 업종 대응 {res.multiIsic.toLocaleString()}개)</small></b></div>
          <div className="kv"><span>압력 / 발전원</span><b>{res.pressures}개 / {res.energySources}개</b></div>
          <div className="kv"><span>이슈 / 활동</span><b>{res.issues}개 / {res.activities}개</b></div>
          {res.indicators != null && <div className="kv"><span>공시 근거항목</span><b>{res.indicators}개
            {res.indicatorsByFramework && Object.keys(res.indicatorsByFramework).length > 0 && <small> ({Object.entries(res.indicatorsByFramework).map(([k, n]) => `${fwShort(k)} ${n}`).join(' · ')})</small>}</b></div>}
        </div>
        {res.errors.length > 0 && <ul>{res.errors.map((e, i) => <li key={i}>{e}</li>)}</ul>}
        {res.errorCount > res.errors.length && <small>오류 중 처음 {res.errors.length}개를 표시합니다.</small>}
        {res.warnings.length > 0 && <ul className="warn">{res.warnings.map((w, i) => <li key={i}>{w}</li>)}</ul>}
        {res.applied && res.moved.length > 0 && <><b>KSIC 업종으로 옮긴 사업장 업종 {res.moved.length}건</b><ul>{res.moved.map((m, i) => <li key={i}>{m}</li>)}</ul></>}
        {res.ok && !res.applied && <div className="btns"><button className="ghost" onClick={() => { setFile(null); setRes(null); }}>취소</button>
          <button className="primary" disabled={busy} onClick={() => send(true)}>대조표 적용</button></div>}
      </div>}
    </section>
  );
}

function TableCard({ t, onChange }: { t: Table; onChange: () => void }) {
  const ui = useUI();
  const active = t.versions.find(v => v.active);
  const indicator = t.kind === 'FRAMEWORK_INDICATOR';
  const rollback = async (v: Version) => {
    try { await api.post(`/admin/tables/${t.kind}/versions/${v.id}/activate`); ui.toast(`${v.label} 버전으로 되돌렸습니다`); onChange(); } catch (e) { ui.fail(e); }
  };
  return (
    <section className="card">
      <div className="card-h"><h2>{t.name} <small>· {t.rows.toLocaleString()}{indicator ? '개 근거항목' : '줄'}</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>{DESC[t.kind]} 새 버전은 "컨설팅팀 대조표 등록"에서 적용하세요.</p>
      <div className="kvs plain kv-left">
        <div className="kv"><span>지금 적용 중</span><b>{active ? `${active.label} · 기준일 ${active.refDate ?? '-'} · ${active.uploadedAt.slice(0, 10)} 적용` : '없음'}</b></div>
      </div>
      {t.versions.length > 0 ? <>
        <div className="lbl">버전 이력</div>
        <table className="tbl">
          <thead><tr><th>버전</th><th>상태</th><th>파일</th><th>등록자 / 등록 일시</th><th className="r">이 버전으로 생성한 진단</th><th /></tr></thead>
          <tbody>{t.versions.map(v => (
            <tr key={v.id}>
              <td><b>{v.label}</b><br /><small>{v.dataVersion ?? '-'} · 기준일 {v.refDate ?? '-'}</small></td>
              <td>{v.active ? <span className="st done">적용 중</span> : <span className="st">이전 버전</span>}</td>
              <td><small>{v.fileName ?? '-'}</small></td>
              <td><small>{v.uploadedBy ?? '초기 등록'} / {v.uploadedAt.slice(0, 16).replace('T', ' ')}</small></td>
              <td className="num r">{indicator ? '-' : `${v.usedBy}건`}</td>
              <td>{!v.active && !indicator && <button className="mini" onClick={() => rollback(v)}>이 버전 적용</button>}</td>
            </tr>))}</tbody>
        </table>
        {indicator && <p className="note">공시 지표는 같은 근거항목 번호의 정의를 갱신합니다. 이전 지표 정의를 다시 적용하려면 해당 버전의 대조표 엑셀을 등록하세요.</p>}</>
        : <Empty icon="file" title="등록된 버전이 없습니다" desc="컨설팅팀 대조표를 확인하고 적용하면 버전 이력이 남습니다." />}
    </section>
  );
}
