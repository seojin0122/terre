// 모니터링(컨설턴트, 기능명세 28 KPI · 기준선 등록 · 29 월별 데이터 입력 · 성과 · 30 중간 보고서).
// 고객 프로젝트마다 활동별 KPI · 기준선(측정 시작값) · 목표치를 두고, 연월마다 측정값을 표에서 넣거나 표준 CSV 로 올린다.
// 기준선 대비 변화율 · 목표 대비 달성률은 서버가 계산한다. KPI 가 채우는 공시 근거항목은 대조표 07 의 모니터링 근거항목에서 고른다.
// 값을 바꾸는 것은 고객사가 실행 계약 중일 때만 되고, 계약이 끝나면 보기만 된다.

import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, ApiError, type KpiBody, type MonitoringCsvResult, type MonitoringKpi, type MonitoringView, type Project } from '../lib/api';
import { fwShort } from '../lib/format';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { useAuth } from '../lib/auth';
import { PageHead } from '../layout/Shell';
import { ConfirmModal } from '../components/Modals';
import { Empty, Loading, Spinner } from '../components/Common';
import { AdminCustomerBar } from '../components/AdminCustomerPicker';
import { customerId } from '../lib/customerContext';

const CONTRACT_NAME: Record<string, string> = { NONE: '계약 없음', ACTIVE: '실행 계약 중', ENDED: '계약 종료' };
const num = (v: number | null | undefined) => (v == null ? '-' : Number(v).toLocaleString(undefined, { maximumFractionDigits: 4 }));
const pct = (v: number | null) => (v == null ? '산정 불가' : `${(v * 100).toFixed(1)}%`);
const thisMonth = () => new Date().toISOString().slice(0, 7);

export function Monitoring() {
  const [sp, setSp] = useSearchParams();
  const { me } = useAuth();
  const admin = me?.role === 'ADMIN';
  const org = admin ? customerId(sp.get('org')) : null;
  const projects = useLoad(() => api.get<Project[]>('/projects'));
  // 관리자가 고객사를 골랐으면 그 기업의 프로젝트만 고른다
  const list = projects.data ? (org ? projects.data.filter(p => p.orgId === org) : projects.data) : [];
  const wanted = Number(sp.get('project'));
  const id = (list.some(p => p.id === wanted) ? wanted : list[0]?.id) || null;
  const from = sp.get('from') ?? '';
  const to = sp.get('to') ?? '';
  if (!projects.data) return <Loading error={projects.error} />;
  // 같은 고객사 · 대상지 프로젝트가 여럿일 수 있어 프로젝트 번호와 시작월로 구분한다
  const picker = (
    <label className="site-pick"><span>고객 프로젝트</span>
      <select className="sel" value={id ?? ''} onChange={e => setSp(p => { p.set('project', e.target.value); return p; })}>
        {list.map(p => <option key={p.id} value={p.id}>{p.orgName} · {p.regionName} · #{p.id} · {p.startMonth} 시작</option>)}
      </select></label>
  );
  return (<>
    {admin && <AdminCustomerBar all page />}
    <div className="page">
      <PageHead title="모니터링" desc="고객 프로젝트의 활동별 KPI(기준선 · 목표치)와 월별 측정값, 변화율 · 달성률입니다." right={list.length ? picker : undefined} />
      {!id ? <section className="card"><Empty icon="chart" title={org ? '이 고객사의 고객 프로젝트가 없습니다' : '등록된 고객 프로젝트가 없습니다'} desc={<>먼저 <Link to={`/projects${org ? `?org=${org}` : ''}`}>고객 프로젝트</Link>를 등록하세요.</>} /></section>
        : <Dashboard key={`${id}-${from}-${to}`} projectId={id} from={from} to={to}
          setPeriod={(f, t) => setSp(p => { if (f) p.set('from', f); else p.delete('from'); if (t) p.set('to', t); else p.delete('to'); return p; })} />}
    </div>
  </>);
}

function Dashboard({ projectId, from, to, setPeriod }: { projectId: number; from: string; to: string; setPeriod: (f: string, t: string) => void }) {
  const ui = useUI();
  const { me } = useAuth();
  const q = [from && `from=${from}`, to && `to=${to}`].filter(Boolean).join('&');
  const { data, error, reload } = useLoad(() => api.get<MonitoringView>(`/projects/${projectId}/monitoring${q ? `?${q}` : ''}`), [projectId, q]);
  const [f, setF] = useState(from);
  const [t, setT] = useState(to);
  if (!data) return <Loading error={error} />;
  const editable = data.contractStatus === 'ACTIVE' && me?.role !== 'ADMIN';
  const openForm = (k?: MonitoringKpi) => ui.openModal(<KpiForm view={data} kpi={k} onDone={reload} />);
  return (
    <>
      <section className="card">
        <div className="card-h"><h2>{data.orgName} · {data.regionName ?? '-'} <small>· 프로젝트 #{projectId} · {data.startMonth} 시작 · {CONTRACT_NAME[data.contractStatus]}</small></h2>
          <span className="btns" style={{ margin: 0 }}>
            <Link className="ghost" to={`/monitoring/report?project=${projectId}${q ? `&${q}` : ''}`} target="_blank">중간 보고서 보기</Link>
            {editable && <button className="primary sm" onClick={() => openForm()}>+ KPI 등록</button>}</span></div>
        {!editable && <p className="admin-note">{me?.role === 'ADMIN' ? '관리자는 KPI와 측정값을 볼 수만 있습니다. 등록과 수정은 담당 컨설턴트가 합니다.' : '실행 계약 중인 고객사만 값을 등록하거나 수정할 수 있어 지금은 볼 수만 있습니다. 계약 상태는 관리자가 계정 관리에서 바꿉니다.'}</p>}
        <div className="mon-period">
          <span>기간</span>
          <input className="inp" type="month" value={f} aria-label="시작 연월" onChange={e => setF(e.target.value)} />
          <span>~</span>
          <input className="inp" type="month" value={t} aria-label="끝 연월" onChange={e => setT(e.target.value)} />
          <button className="ghost" onClick={() => setPeriod(f, t)}>적용</button>
          {(from || to) && <button className="linkbtn" onClick={() => { setF(''); setT(''); setPeriod('', ''); }}>전체 기간</button>}
          <small className="muted">성과는 기간 안 마지막 측정값으로 계산합니다.</small>
        </div>
      </section>
      {data.kpis.length === 0 ? <section className="card"><Empty icon="chart" title="등록된 KPI가 없습니다"
        desc={editable ? '활동별 KPI에 기준선(측정 시작값)과 목표치를 등록한 뒤 월별 측정값을 입력하세요.' : '담당 컨설턴트가 KPI와 월별 측정값을 등록하면 여기에 나옵니다.'} /></section>
        : <div className="kpi-grid">{data.kpis.map(k => <KpiCard key={k.id} k={k} view={data} editable={editable} onEdit={() => openForm(k)} onChange={reload} />)}</div>}
      {editable && data.kpis.length > 0 && <CsvCard projectId={projectId} kpis={data.kpis} onDone={reload} />}
    </>
  );
}

function KpiCard({ k, view, editable, onEdit, onChange }: { k: MonitoringKpi; view: MonitoringView; editable: boolean; onEdit: () => void; onChange: () => void }) {
  const ui = useUI();
  const [month, setMonth] = useState(thisMonth());
  const [value, setValue] = useState('');
  const save = async () => {
    const v = Number(value.replace(/,/g, ''));
    if (!value.trim() || Number.isNaN(v)) return ui.toast('측정값을 숫자로 입력하세요');
    try { await api.put(`/kpis/${k.id}/values/${month}`, { value: v }); ui.toast(`${month} 측정값을 저장했습니다`); setValue(''); onChange(); } catch (e) { ui.fail(e); }
  };
  const removeValue = async (m: string) => { try { await api.del(`/kpis/${k.id}/values/${m}`); ui.toast(`${m} 측정값을 삭제했습니다`); onChange(); } catch (e) { ui.fail(e); } };
  const remove = () => ui.openModal(<ConfirmModal title="KPI 삭제" body={`${k.name} KPI와 측정값 ${k.values.length}개를 삭제할까요? 이 KPI로 채운 공시 근거도 함께 삭제됩니다.`} ok="KPI 삭제"
    onOk={async () => { try { await api.del(`/kpis/${k.id}`); ui.toast('KPI를 삭제했습니다'); onChange(); } catch (e) { ui.fail(e); } }} />);
  const names = view.indicatorOptions.filter(o => k.indicatorCodes.includes(o.code));
  return (
    <section className="card kpi-card">
      <div className="card-h"><h2>{k.name} <small>· {k.unit}{k.activityName ? ` · ${k.activityName}` : ''}</small></h2>
        {editable && <span className="btns" style={{ margin: 0 }}><button className="mini" onClick={onEdit}>수정</button><button className="mini" onClick={remove}>삭제</button></span>}</div>
      <div className="kpi-nums">
        <div><span>기준선</span><b>{num(k.baseline)}</b><small>{k.baselineMonth}</small></div>
        <div><span>목표</span><b>{num(k.target)}</b><small>{k.targetMonth ?? '연월 없음'}</small></div>
        <div><span>최근</span><b>{k.latest ? num(k.latest.value) : '-'}</b><small>{k.latest?.month ?? '측정 전'}</small></div>
        <div><span>변화율</span><b>{pct(k.changeRate)}</b><small>기준선 대비</small></div>
        <div><span>달성률</span><b>{pct(k.achievement)}</b><small>목표 대비</small></div>
      </div>
      <LineChart k={k} />
      {names.length > 0 && <p className="note">이 KPI에 연결된 공시 근거: {names.map(o => `${fwShort(o.framework)} ${o.name}`).join(' · ')}</p>}
      {k.note && <p className="note">{k.note}</p>}
      <details className="kpi-values"><summary>월별 측정값 {k.values.length}개</summary>
        <table className="tbl compact"><thead><tr><th>연월</th><th className="r">측정값</th><th>입력</th><th /></tr></thead><tbody>
          {k.values.map(v => <tr key={v.month}><td>{v.month}</td><td className="num r">{num(v.value)}</td><td><small>{v.source === 'CSV' ? 'CSV' : '직접'}{v.note ? ` · ${v.note}` : ''}</small></td>
            <td>{editable && <button className="mini" onClick={() => removeValue(v.month)}>삭제</button>}</td></tr>)}
        </tbody></table>
        {editable && <div className="mon-input">
          <input className="inp" type="month" value={month} aria-label="연월" onChange={e => setMonth(e.target.value)} />
          <input className="inp num" inputMode="decimal" value={value} placeholder={`측정값(${k.unit})`} onChange={e => setValue(e.target.value)} />
          <button className="primary sm" onClick={save}>저장</button>
          <small className="muted">같은 달의 기존 측정값은 새 값으로 변경됩니다.</small></div>}
      </details>
    </section>
  );
}

/** 측정값 선 그래프(기준선 · 목표 가로선). 측정값이 없으면 안내만 */
export function LineChart({ k, w = 560, h = 150 }: { k: MonitoringKpi; w?: number; h?: number }) {
  if (k.values.length === 0) return <p className="muted kpi-empty">측정값을 입력하면 변화 추이를 확인할 수 있습니다.</p>;
  const ys = [k.baseline, k.target, ...k.values.map(v => v.value)];
  const min = Math.min(...ys), max = Math.max(...ys), span = max - min || 1;
  const pad = 28, x = (i: number) => pad + (k.values.length === 1 ? (w - 2 * pad) / 2 : (i * (w - 2 * pad)) / (k.values.length - 1));
  const y = (v: number) => h - 22 - ((v - min) / span) * (h - 44);
  const pts = k.values.map((v, i) => `${x(i)},${y(v.value)}`).join(' ');
  return (
    <svg className="kpi-chart" viewBox={`0 0 ${w} ${h}`} role="img" aria-label={`${k.name} 측정값 그래프`}>
      <line x1={pad} x2={w - pad} y1={y(k.baseline)} y2={y(k.baseline)} stroke="#9ca3af" strokeDasharray="4 4" />
      <text x={w - pad} y={y(k.baseline) - 4} textAnchor="end" fontSize="10" fill="#6b7280">기준선 {num(k.baseline)}</text>
      <line x1={pad} x2={w - pad} y1={y(k.target)} y2={y(k.target)} stroke="#1f9d61" strokeDasharray="4 4" />
      <text x={w - pad} y={y(k.target) - 4} textAnchor="end" fontSize="10" fill="#1f9d61">목표 {num(k.target)}</text>
      <polyline points={pts} fill="none" stroke="#1a73e8" strokeWidth="2" />
      {k.values.map((v, i) => <g key={v.month}><circle cx={x(i)} cy={y(v.value)} r="3.5" fill="#1a73e8" />
        {(i === 0 || i === k.values.length - 1 || k.values.length <= 8) && <text x={x(i)} y={h - 6} textAnchor="middle" fontSize="10" fill="#6b7280">{v.month}</text>}</g>)}
    </svg>
  );
}

function KpiForm({ view, kpi, onDone }: { view: MonitoringView; kpi?: MonitoringKpi; onDone: () => void }) {
  const ui = useUI();
  const [b, setB] = useState({
    name: kpi?.name ?? '', unit: kpi?.unit ?? '', activityCode: kpi?.activityCode ?? '', baseline: kpi ? String(kpi.baseline) : '',
    baselineMonth: kpi?.baselineMonth ?? view.startMonth, target: kpi ? String(kpi.target) : '', targetMonth: kpi?.targetMonth ?? '',
    note: kpi?.note ?? '',
  });
  const [codes, setCodes] = useState<string[]>(kpi?.indicatorCodes ?? []);
  const [busy, setBusy] = useState(false);
  const save = async () => {
    const body: KpiBody = {
      name: b.name.trim(), unit: b.unit.trim(), activityCode: b.activityCode || null, baseline: Number(b.baseline.replace(/,/g, '')),
      baselineMonth: b.baselineMonth, target: Number(b.target.replace(/,/g, '')), targetMonth: b.targetMonth || null, indicatorCodes: codes, note: b.note.trim() || null,
    };
    if (Number.isNaN(body.baseline) || Number.isNaN(body.target) || !b.baseline.trim() || !b.target.trim()) return ui.toast('기준선과 목표치를 숫자로 입력하세요');
    setBusy(true);
    try {
      if (kpi) await api.put(`/kpis/${kpi.id}`, body); else await api.post(`/projects/${view.projectId}/kpis`, body);
      ui.closeModal(); ui.toast(kpi ? 'KPI를 수정했습니다' : 'KPI를 등록했습니다'); onDone();
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  const byFw = view.indicatorOptions.reduce<Record<string, typeof view.indicatorOptions>>((a, o) => { (a[o.framework] ??= []).push(o); return a; }, {});
  return (
    <>
      <h3>{kpi ? 'KPI 수정' : 'KPI 등록'}</h3>
      <p className="s">성과는 기준선(측정 시작값)과 목표치로 계산합니다. 측정 항목의 단위와 분류는 TNFD 핵심 지표(C1.0·C1.1 면적, C5.0~C5.2 자연 상태) 및 GRI 101-2-b·101-7-a에 맞춰 설정하세요.</p>
      <div className="form2">
        <label className="field"><span className="fl">KPI 이름</span><input className="inp" value={b.name} maxLength={100} placeholder="예: 습지 복원 면적" onChange={e => setB({ ...b, name: e.target.value })} /></label>
        <label className="field"><span className="fl">단위</span><input className="inp" value={b.unit} maxLength={30} placeholder="예: ha, 종, mg/L" onChange={e => setB({ ...b, unit: e.target.value })} /></label>
        <label className="field"><span className="fl">활동 <small>선택</small></span>
          <select className="sel" value={b.activityCode} onChange={e => setB({ ...b, activityCode: e.target.value })}>
            <option value="">선택 안 함</option>{view.activities.map(a => <option key={a.code} value={a.code}>{a.groupName} · {a.name}</option>)}</select></label>
        <label className="field"><span className="fl">메모 <small>선택</small></span><input className="inp" value={b.note} maxLength={500} placeholder="측정 방법 · 지점 등" onChange={e => setB({ ...b, note: e.target.value })} /></label>
        <label className="field"><span className="fl">기준선(측정 시작값)</span><input className="inp num" inputMode="decimal" value={b.baseline} onChange={e => setB({ ...b, baseline: e.target.value })} /></label>
        <label className="field"><span className="fl">기준선 연월</span><input className="inp" type="month" value={b.baselineMonth} onChange={e => setB({ ...b, baselineMonth: e.target.value })} /></label>
        <label className="field"><span className="fl">목표치</span><input className="inp num" inputMode="decimal" value={b.target} onChange={e => setB({ ...b, target: e.target.value })} /></label>
        <label className="field"><span className="fl">목표 연월 <small>선택</small></span><input className="inp" type="month" value={b.targetMonth} onChange={e => setB({ ...b, targetMonth: e.target.value })} /></label>
      </div>
      <div className="field"><div className="fl">연결할 공시 근거 <small>측정값을 등록하면 선택한 근거항목에 반영됩니다.</small></div>
        <div className="kpi-codes">{Object.entries(byFw).map(([fw, list]) => (
          <div key={fw}><b>{fwShort(fw)}</b>{list.map(o => (
            <label key={o.code} className="chk"><input type="checkbox" checked={codes.includes(o.code)}
              onChange={e => setCodes(c => e.target.checked ? [...c, o.code] : c.filter(x => x !== o.code))} />{o.name}</label>))}</div>))}</div></div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary" disabled={busy || !b.name.trim() || !b.unit.trim()} onClick={save}>{kpi ? '저장' : '등록'}</button></div>
    </>
  );
}

function CsvCard({ projectId, kpis, onDone }: { projectId: number; kpis: MonitoringKpi[]; onDone: () => void }) {
  const ui = useUI();
  const [res, setRes] = useState<MonitoringCsvResult | null>(null);
  const [busy, setBusy] = useState(false);
  const send = async (f: File) => {
    const form = new FormData();
    form.append('file', f);
    setBusy(true);
    try {
      const r = await api.upload<MonitoringCsvResult>(`/projects/${projectId}/monitoring/csv`, form);
      setRes(r); ui.toast(`KPI ${r.kpis}개에 측정값 ${r.rows}행을 등록했습니다`); onDone();
    } catch (e) {
      const data = (e as ApiError & { data?: MonitoringCsvResult }).data;
      if (e instanceof ApiError && data && Array.isArray(data.errors)) setRes(data);
      else ui.fail(e);
    } finally { setBusy(false); }
  };
  const sample = () => {
    const rows = ['항목,연월,측정값', ...kpis.slice(0, 3).map(k => `${k.name},${thisMonth()},${k.latest?.value ?? k.baseline}`)];
    const url = URL.createObjectURL(new Blob(['﻿' + rows.join('\n')], { type: 'text/csv' }));
    const a = document.createElement('a'); a.href = url; a.download = '모니터링_측정값_양식.csv'; a.click(); URL.revokeObjectURL(url);
  };
  return (
    <section className="card">
      <div className="card-h"><h2>CSV로 측정값 등록 <small>항목(또는 지점), 연월, 측정값</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>항목은 등록한 KPI 이름과 같아야 합니다. 지점별로 관리하려면 지점 이름을 포함한 KPI를 등록하세요. 오류가 있는 행이 하나라도 있으면 전체를 저장하지 않고 해당 행과 사유를 표시합니다. 같은 달의 기존 측정값은 새 값으로 변경됩니다.</p>
      <div className="tbl-up">
        <label className="ghost file-pick"><input type="file" hidden accept=".csv" onChange={e => { const f = e.target.files?.[0]; if (f) send(f); e.target.value = ''; }} />CSV 파일 등록</label>
        <button className="linkbtn" onClick={sample}>CSV 양식 내려받기</button>
        {busy && <span className="muted"><Spinner />등록 중…</span>}
      </div>
      {res && !res.saved && <div className="tbl-check bad"><b>오류가 있는 행 {res.errorCount}개: 수정한 뒤 다시 등록하세요</b>
        <ul>{res.errors.map(e => <li key={e.row}>{e.row}행: {e.reason}</li>)}</ul></div>}
      {res?.saved && <div className="tbl-check ok"><b>KPI {res.kpis}개에 측정값 {res.rows}행을 등록했습니다</b></div>}
    </section>
  );
}

/** 중간 보고서(기능명세 30행): 고른 기간의 KPI 성과를 서식에 채워 인쇄 · PDF 로 저장한다(브라우저 인쇄) */
export function MonitoringReport() {
  const [sp] = useSearchParams();
  const id = Number(sp.get('project'));
  const q = ['from', 'to'].map(k => sp.get(k) && `${k}=${sp.get(k)}`).filter(Boolean).join('&');
  const { data, error } = useLoad(() => api.get<MonitoringView>(`/projects/${id}/monitoring${q ? `?${q}` : ''}`), [id, q]);
  if (!data) return <Loading error={error} />;
  const period = `${data.from ?? '처음'} ~ ${data.to ?? '최근'}`;
  return (
    <div className="mon-report">
      <div className="no-print btns"><button className="primary" onClick={() => window.print()}>인쇄 · PDF 로 저장</button></div>
      <h1>모니터링 중간 보고서</h1>
      <table className="tbl compact"><tbody>
        <tr><th>고객사</th><td>{data.orgName}</td><th>대상지</th><td>{data.regionName ?? '-'}</td></tr>
        <tr><th>프로젝트 시작</th><td>{data.startMonth}</td><th>보고 기간</th><td>{period}</td></tr>
        <tr><th>작성일</th><td colSpan={3}>{new Date().toISOString().slice(0, 10)}</td></tr>
      </tbody></table>
      <h2>KPI 성과 요약</h2>
      {data.kpis.length === 0 ? <p className="mon-report-empty">등록된 KPI가 없어 성과를 계산하지 않았습니다. 모니터링 화면에서 KPI와 측정값을 등록하면 여기에 나옵니다.</p> :
      <table className="tbl"><thead><tr><th>KPI</th><th>활동</th><th className="r">기준선</th><th className="r">목표</th><th className="r">기간 마지막 측정값</th><th className="r">변화율</th><th className="r">달성률</th></tr></thead><tbody>
        {data.kpis.map(k => <tr key={k.id}><td><b>{k.name}</b> ({k.unit})</td><td>{k.activityName ?? '-'}</td>
          <td className="num r">{num(k.baseline)} <small>{k.baselineMonth}</small></td><td className="num r">{num(k.target)} <small>{k.targetMonth ?? ''}</small></td>
          <td className="num r">{k.latest ? `${num(k.latest.value)} (${k.latest.month})` : '측정값 없음'}</td><td className="num r">{pct(k.changeRate)}</td><td className="num r">{pct(k.achievement)}</td></tr>)}
      </tbody></table>}
      {data.kpis.map(k => <div key={k.id} className="mon-report-kpi"><h3>{k.name}</h3><LineChart k={k} w={680} h={170} />
        {k.values.length > 0 && <p className="note">{k.values.map(v => `${v.month} ${num(v.value)}`).join(' · ')}</p>}</div>)}
      <p className="note">변화율 = (기간 마지막 측정값 − 기준선) ÷ |기준선|. 기준선이 0이면 변화율을 계산하지 않습니다.<br />
        달성률 = (기간 마지막 측정값 − 기준선) ÷ (목표치 − 기준선). 목표치가 기준선과 같으면 달성률을 계산하지 않습니다.<br />
        기간 내 측정값이 없으면 변화율과 달성률을 계산하지 않습니다.</p>
    </div>
  );
}
