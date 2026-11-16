// 컨설턴트 고객 프로젝트: 목록 · 생성(기능명세 26행), 종 관측 기록 CSV 업로드 · 지도 점 표시(27행).
// CSV 형식: 종명, 위도, 경도, 관측일. 한 행이라도 틀리면 어느 행이 왜 틀렸는지 보여 주고 아무것도 저장하지 않는다.

import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { api, ApiError, type Customer, type InquiryRow, type ObservationPoints, type ObservationUpload, type Project, type ProjectDetail, type RegionHit } from '../lib/api';
import { gradeLabel } from '../lib/format';
import { attachObsMap, detachObsMap, type ObsMapCtl } from '../lib/map';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import type { MaterialSummary } from '../lib/materials';
import { PageHead } from '../layout/Shell';
import { Empty, Loading, Spinner } from '../components/Common';
import { RegionSearch } from '../components/RegionSearch';
import { Icon } from '../components/Icon';
import { AdminCustomerBar } from '../components/AdminCustomerPicker';
import { useAuth } from '../lib/auth';
import { customerId } from '../lib/customerContext';

export function Projects() {
  const ui = useUI();
  const { me } = useAuth();
  const [sp, setSp] = useSearchParams();
  const admin = me?.role === 'ADMIN';
  const org = admin ? customerId(sp.get('org')) : null;
  const tab = sp.get('tab') === 'inquiries' ? 'inquiries' : 'projects';
  const list = useLoad(() => api.get<Project[]>('/projects'));
  const inquiries = useLoad(() => api.get<InquiryRow[]>('/inquiries'));
  if (!list.data) return <Loading cards={1} error={list.error} />;
  // 관리자가 고객사를 골랐으면 그 기업의 프로젝트만 보인다(전체 고객사를 고르면 모두)
  const projects = org ? list.data.filter(p => p.orgId === org) : list.data;
  const setTab = (t: 'projects' | 'inquiries') => setSp(p => { if (t === 'inquiries') p.set('tab', t); else p.delete('tab'); return p; }, { replace: true });
  const add = () => ui.openModal(<NewProjectModal orgId={org} onDone={list.reload} />);
  return (<>
    {admin && <AdminCustomerBar all page />}
    <div className="page projects-page">
      <PageHead title="고객 프로젝트"
        right={tab === 'projects' && <button className="primary sm" onClick={add}>+ 프로젝트 등록</button>} />
      <div className="tabs admin-tabs" role="tablist">
        <button role="tab" aria-selected={tab === 'projects'} className={tab === 'projects' ? 'on' : ''} onClick={() => setTab('projects')}>프로젝트 <span className="num">{projects.length}</span></button>
        <button role="tab" aria-selected={tab === 'inquiries'} className={tab === 'inquiries' ? 'on' : ''} onClick={() => setTab('inquiries')}>받은 문의 <span className="num">{inquiries.data?.length ?? ''}</span></button>
      </div>
      {tab === 'projects' ? <ProjectList projects={projects} filtered={!!org} onAdd={add} />
        : <Inquiries load={inquiries} scoped={!!org} />}
    </div>
  </>);
}

/** 프로젝트 목록. 같은 고객사 · 대상지 프로젝트가 여럿일 수 있어 프로젝트 번호를 함께 보인다. 줄 어디를 눌러도 연다 */
function ProjectList({ projects, filtered, onAdd }: { projects: Project[]; filtered: boolean; onAdd: () => void }) {
  const nav = useNavigate();
  const [sp] = useSearchParams();
  const orgQ = sp.get('org') ? `?org=${sp.get('org')}` : '';
  if (!projects.length) return <section className="card"><Empty icon="file" title={filtered ? '이 고객사의 프로젝트가 없습니다' : '등록된 프로젝트가 없습니다'}
    action={<button className="primary sm" onClick={onAdd}>프로젝트 등록</button>} /></section>;
  return (
    <section className="card">
      <table className="tbl admin-table project-table">
        <thead><tr><th>고객사</th><th>대상지</th><th>시작월</th><th>가장 최근 관측</th><th className="r">관측 기록</th><th><span className="sr-only">열기</span></th></tr></thead>
        <tbody>{projects.map(p => (
          <tr key={p.id} onClick={() => nav(`/projects/${p.id}${orgQ}`)}>
            <td><b>{p.orgName}</b></td>
            <td>{p.regionName}<br /><small>프로젝트 #{p.id}</small></td>
            <td className="num">{p.startMonth}</td>
            <td className="num">{p.lastRecordMonth ?? <span className="muted">관측 기록 없음</span>}</td>
            <td className="num r">{p.records ? `${p.records.toLocaleString()}건` : <span className="muted">없음</span>}</td>
            <td className="r"><Link className="row-open" to={`/projects/${p.id}${orgQ}`} onClick={e => e.stopPropagation()} aria-label={`프로젝트 #${p.id} 열기`}>열기<Icon name="chevron" size={14} /></Link></td>
          </tr>
        ))}</tbody>
      </table>
    </section>
  );
}

const INQUIRY_TYPE: Record<string, string> = { PROJECT: '보전 · 복원 프로젝트', PLAN: '유료 이용', CONSULTING: '공시 컨설팅' };

/**
 * 기업 담당자가 액션 화면에서 보낸 문의. 답변은 이메일로 하고 이 화면은 접수 내용만 보여 준다.
 * 칸을 다섯 개로 묶어(접수 · 고객사와 사업장 · 문의 · 담당자 · 희망 시기) 좁은 칸에서 낱말이 쪼개지지 않게 한다
 */
function Inquiries({ load, scoped }: { load: { data: InquiryRow[] | null; error: string | null; reload: () => void }; scoped: boolean }) {
  return (
    <section className="card">
      <p className="admin-note">{scoped ? '받은 문의는 고객사를 골라도 모든 고객사의 문의를 함께 보여 줍니다. ' : ''}답변은 담당자 이메일로 보내며, 이 화면에서는 처리 여부를 기록하지 않습니다.</p>
      {load.error ? <p role="alert">문의를 불러오지 못했습니다. <button className="linkbtn" onClick={load.reload}>다시 불러오기</button></p>
        : !load.data ? <Loading cards={1} />
        : load.data.length === 0 ? <Empty icon="chat" title="받은 문의가 없습니다" desc="기업 담당자가 액션 화면에서 문의를 보내면 여기에 표시됩니다." />
        : <table className="tbl admin-table inquiry-table">
          <thead><tr><th>접수</th><th>고객사 · 사업장</th><th>문의</th><th>담당자</th><th>희망 시기</th></tr></thead>
          <tbody>{load.data.map(q => (
            <tr key={q.id}>
              <td className="nowrap"><b className="num">{q.ticketNo}</b><br /><small className="num">{q.createdAt.slice(0, 16).replace('T', ' ')}</small></td>
              <td><b>{q.orgName}</b><br /><small>{q.siteName ?? '사업장 지정 안 함'}</small></td>
              <td className="inq-body"><b>{INQUIRY_TYPE[q.type] ?? q.type}</b>{q.activityGroup && <> · {q.activityGroup}</>}
                {q.message && <p>{q.message}</p>}</td>
              <td className="any">{q.contactName ?? <span className="muted">이름 없음</span>}{q.email && <><br /><small>{q.email}</small></>}</td>
              <td className="nowrap">{q.wishPeriod ?? <span className="muted">미정</span>}</td>
            </tr>
          ))}</tbody>
        </table>}
    </section>
  );
}

function NewProjectModal({ onDone, orgId: preset = null }: { onDone: () => void; orgId?: number | null }) {
  const ui = useUI();
  const nav = useNavigate();
  const customers = useLoad(() => api.get<Customer[]>('/projects/customers'));
  const [orgId, setOrgId] = useState(preset ? String(preset) : '');
  const [region, setRegion] = useState<RegionHit | null>(null);
  const now = new Date();
  const [month, setMonth] = useState(`${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`);
  const [busy, setBusy] = useState(false);
  const save = async () => {
    if (!orgId) return ui.toast('고객사를 선택하세요');
    if (!region) return ui.toast('대상지(읍면동)를 선택하세요');
    setBusy(true);
    try {
      const p = await api.post<Project>('/projects', { orgId: Number(orgId), regionCode: region.code, startMonth: month });
      ui.closeModal();
      ui.toast('프로젝트를 등록했습니다');
      onDone();
      nav(`/projects/${p.id}`);
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <>
      <h3>프로젝트 등록</h3>
      <div className="field"><label htmlFor="pjOrg">고객사</label>
        <select className="sel" id="pjOrg" value={orgId} onChange={e => setOrgId(e.target.value)}>
          <option value="">고객사 선택</option>
          {(customers.data ?? []).map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select></div>
      <RegionSearch id="pjRegion" label="대상지(읍면동)" level="EMD" value={region} onPick={setRegion} placeholder="읍면동 이름으로 찾기(예: 여수 돌산)" />
      <div className="field"><label htmlFor="pjMonth">시작월</label>
        <input className="inp" id="pjMonth" type="month" value={month} onChange={e => setMonth(e.target.value)} /></div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={busy} onClick={save}>{busy ? <><Spinner />등록 중…</> : '프로젝트 등록'}</button></div>
    </>
  );
}

export function ProjectDetailPage() {
  const { id } = useParams();
  const ui = useUI();
  const [sp] = useSearchParams();
  // 관리자가 보던 고객사를 목록 · 모니터링으로 돌아갈 때도 그대로 넘긴다
  const orgQ = sp.get('org') ? `org=${sp.get('org')}` : '';
  const d = useLoad(() => api.get<ProjectDetail>(`/projects/${id}`), [id]);
  const [file, setFile] = useState<File | null>(null);
  const [over, setOver] = useState(false);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<ObservationUpload | null>(null);
  const [failMsg, setFailMsg] = useState<string | null>(null);
  if (!d.data) return <Loading cards={2} error={d.error} />;
  const p = d.data.project;
  const upload = async () => {
    if (!file) return;
    setBusy(true);
    setResult(null);
    setFailMsg(null);
    try {
      const form = new FormData();
      form.append('file', file);
      const r = await api.upload<ObservationUpload>(`/projects/${p.id}/observations`, form);
      setResult(r);
      setFile(null);
      ui.toast(`관측 기록 ${r.rows.toLocaleString()}건을 저장했습니다`);
      d.reload();
    } catch (e) {
      const data = (e as { data?: ObservationUpload }).data;
      if (data && Array.isArray(data.errors)) setResult(data);
      else setFailMsg(e instanceof ApiError ? e.message : '관측 기록을 등록하지 못했습니다. 다시 시도하세요.');
    } finally { setBusy(false); }
  };
  return (
    <div className="page">
      <PageHead title={`${p.orgName} · ${p.regionName}`} desc={`프로젝트 #${p.id} · 시작월 ${p.startMonth} · 가장 최근 관측 ${p.lastRecordMonth ?? '기록 없음'}`}
        right={<><Link className="ghost" to={`/monitoring?project=${p.id}${orgQ ? `&${orgQ}` : ''}`}>모니터링</Link><Link className="ghost" to={`/projects${orgQ ? `?${orgQ}` : ''}`}>목록으로</Link></>} />
      <ProjectAnalysisDocuments projectId={p.id} />
      <section className="card project-stats" aria-label="관측 기록 요약">
        <div><span>종 관측 기록</span><b className="num">{d.data.records.toLocaleString()}<small>건</small></b></div>
        <div><span>좌표 있는 기록</span><b className="num">{d.data.withCoordinates.toLocaleString()}<small>건</small></b><p>좌표가 없는 기록은 지도에 표시하지 않습니다.</p></div>
        <div><span>보호등급이 붙은 기록</span><b className="num">{d.data.graded.toLocaleString()}<small>건</small></b><p>종명이 멸종위기종 목록의 국명과 정확히 같은 기록입니다.</p></div>
      </section>
      <section className="card">
        <div className="card-h"><h2>종 관측 기록 등록</h2></div>
        <p className="note">CSV 첫 줄은 <b>종명, 위도, 경도, 관측일</b>로 작성하세요. 관측일은 2024-05-17, 2024-05 또는 2024 형식으로 입력합니다. 한 파일에 5만 행까지 등록할 수 있습니다.
          오류가 있는 행이 하나라도 있으면 전체를 저장하지 않고 해당 행과 사유를 표시합니다.</p>
        <label className={`drop ${over ? 'over' : ''}`}
          onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)}
          onDrop={e => { e.preventDefault(); setOver(false); setFile(e.dataTransfer.files[0] ?? null); }}>
          <input type="file" accept=".csv" hidden onChange={e => setFile(e.target.files?.[0] ?? null)} />
          <span>{file ? <><b>{file.name}</b> · {(file.size / 1024).toFixed(0)} KB</> : <><b>CSV 파일 선택</b> 또는 여기로 끌어다 놓기</>}</span>
        </label>
        <div className="btns left"><button className="primary" disabled={!file || busy} onClick={upload}>{busy ? <><Spinner />등록 중…</> : '관측 기록 등록'}</button></div>
        {failMsg && <div className="notebox warn"><span>{failMsg}</span></div>}
        {result && (result.saved
          ? <div className="notebox"><span><b>관측 기록 {result.rows.toLocaleString()}건을 저장했습니다.</b> 등록 차수: {result.uploadNo}차<br />좌표 있음: {result.withCoordinates.toLocaleString()}건, 좌표 없음: {result.withoutCoordinates.toLocaleString()}건<br />
            보호등급 있음: {result.graded.toLocaleString()}건, 목록에 없는 종명: {result.unmatched.toLocaleString()}건</span></div>
          : <div className="notebox warn"><span><b>오류가 있는 행이 {result.errorCount.toLocaleString()}개 있어 저장하지 않았습니다.</b> 해당 행을 수정한 뒤 다시 등록하세요.
            {result.errorCount > result.errors.length && ` (처음 ${result.errors.length}개 오류 표시)`}</span></div>)}
        {result && !result.saved && result.errors.length > 0 && <table className="tbl compact">
          <thead><tr><th className="r">행</th><th>이유</th></tr></thead>
          <tbody>{result.errors.map(e => <tr key={`${e.row}-${e.reason}`}><td className="num r">{e.row}</td><td>{e.reason}</td></tr>)}</tbody>
        </table>}
      </section>
      <ObsMap projectId={p.id} records={d.data.records} />
      <section className="card">
        <div className="card-h"><h2>최근 기록 <small>최근 등록순</small></h2></div>
        {d.data.recent.length === 0 ? <Empty icon="file" title="등록된 관측 기록이 없습니다" /> :
          <table className="tbl compact">
            <thead><tr><th>종명</th><th>보호등급</th><th>관측일</th><th>좌표</th><th className="r">등록 차수 / 파일의 행</th></tr></thead>
            <tbody>{d.data.recent.map(r => (
              <tr key={`${r.uploadNo}-${r.rowNo}`}>
                <td>{r.speciesName}{!r.matched && <small className="muted"> · 목록에 없는 종명</small>}</td>
                <td>{gradeLabel(r.grade) || <span className="muted">-</span>}</td>
                <td className="num">{r.observedOn}</td>
                <td className="num">{r.lat != null && r.lng != null ? `${r.lat.toFixed(4)}, ${r.lng.toFixed(4)}` : <span className="muted">없음</span>}</td>
                <td className="num r">{r.uploadNo}차 / {r.rowNo}행</td>
              </tr>
            ))}</tbody>
          </table>}
      </section>
    </div>
  );
}

/** 관측 지점 지도(기능명세 27행 "지도 점 표시"). 좌표는 컨설턴트 화면에서만 보인다. records 가 바뀌면(새로 올림) 다시 불러온다 */
export function ProjectAnalysisDocuments({ projectId }: { projectId: number }) {
  const { me } = useAuth();
  const consultant = me?.role === 'CONSULTANT';
  const list = useLoad(() => consultant ? api.get<MaterialSummary[]>(`/projects/${projectId}/analysis-documents`)
    : Promise.resolve([]), [projectId, consultant]);
  if (!consultant) return null;
  return <section className="card">
    <div className="card-h"><h2>AI 분석 문서</h2></div>
    {list.loading || list.error ? <Loading error={list.error} /> : list.data?.length ?
      <ul className="doc-list">{list.data.map(m => <li className="doc-li" key={m.id}>
        <Link className="doc-row" to={`/materials/${m.id}?project=${projectId}`}>
          <span className="material-row"><b>{m.title || '사업장 문서'}</b><small className="muted">{m.siteName}</small></span>
        </Link>
      </li>)}</ul> : <p className="note">기업에서 이 프로젝트에 공유한 문서가 없습니다.</p>}
  </section>;
}

function ObsMap({ projectId, records }: { projectId: number; records: number }) {
  const host = useRef<HTMLDivElement>(null);
  const ctl = useRef<ObsMapCtl | null>(null);
  const pts = useLoad(() => api.get<ObservationPoints>(`/projects/${projectId}/observations/points`), [projectId, records]);
  useEffect(() => {
    if (!host.current) return;
    ctl.current = attachObsMap(host.current);
    return () => { detachObsMap(); ctl.current = null; };
  }, []);
  useEffect(() => { if (pts.data) ctl.current?.show(pts.data.points); }, [pts.data]);
  const d = pts.data;
  return (
    <section className="card">
      <div className="card-h"><h2>관측 지점 <small>좌표가 있는 기록</small></h2>
        <span className="obs-lg"><i className="g" />보호등급 있음<i />그 밖의 종</span></div>
      <div className="pick-map obs-map"><div ref={host} /></div>
      {pts.error && <div className="notebox warn"><span>{pts.error}</span></div>}
      {d && (d.withCoordinates === 0
        ? <p className="note">좌표가 있는 관측 기록이 없습니다. CSV에 위도와 경도를 입력해 등록하면 지도에 표시됩니다.</p>
        : <p className="note">좌표 있는 기록 {d.withCoordinates.toLocaleString()}행{d.withCoordinates > d.points.length
          ? ` 중 보호등급이 있는 기록을 우선해 ${d.points.length.toLocaleString()}개를 표시했습니다` : '을 모두 표시했습니다'}. 점을 선택하면 종명과 관측일을 확인할 수 있습니다.
          기업 화면에는 정확한 관측 좌표를 공개하지 않습니다.</p>)}
    </section>
  );
}
