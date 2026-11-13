// 근거 검토(컨설턴트, 기능명세 31행): 종 · 지역 후보 데이터의 근거 상태(미검토 · 후보유지 · 추가근거필요 · 제외)를 검토 · 승인한다.
// 후보유지가 승인이고, 승인된 후보가 있는 종은 그 읍면동 사업장 진단에서 보호종 근거가 Verified 로 표시된다(판정 · 그룹은 그대로).
// 후보는 고객 프로젝트에 올린 문서(PDF · DOCX)에서 멸종위기종 이름이 나온 쪽 · 문장을 찾아 만든다(규칙: 종명 일치, AI 를 쓰지 않음).

import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { api, ApiError, type CandidateLog, type CandidateStatus, type ExtractResult, type Project, type SpeciesCandidate } from '../lib/api';
import { gradeLabel } from '../lib/format';
import { useLoad } from '../lib/useLoad';
import { useUI } from '../lib/ui';
import { PageHead } from '../layout/Shell';
import { Empty, Loading, Spinner } from '../components/Common';

const STATUS_NAME: Record<CandidateStatus, string> = { UNREVIEWED: '미검토', KEEP: '후보 유지(승인)', NEED_MORE: '추가 근거 필요', EXCLUDED: '제외' };
const STATUS_CSS: Record<CandidateStatus, string> = { UNREVIEWED: 'open', KEEP: 'done', NEED_MORE: 'ex', EXCLUDED: 'corp' };
const SOURCE_NAME: Record<string, string> = { DOCUMENT: '문서', PUBLIC_RECORD: '공개 관측 자료', MANUAL: '직접 입력' };
const TABS: (CandidateStatus | 'ALL')[] = ['UNREVIEWED', 'NEED_MORE', 'KEEP', 'EXCLUDED', 'ALL'];
/** 같은 고객사 · 대상지 프로젝트가 여럿일 수 있어 프로젝트 번호로 구분한다 */
const projectName = (p: Project) => `${p.orgName} · ${p.regionName} · #${p.id}`;
/** 검색 방법: 개발용 값 대신 읽을 수 있는 이름 */
const extractorName = (v: string | null | undefined) => !v ? '-' : v === 'rules:species-name-match/1' ? '종명 일치 검색'
  : v.startsWith('public-record:gbif') ? '공개 관측 자료(GBIF) 가져오기' : v;

/** 일괄 변경 대상: 지금 목록에 보이는 후보만 친다. 화면에 없는 후보의 상태가 바뀌면 안 된다 */
export const selectedInList = (rows: { id: number }[], checked: ReadonlySet<number>) => rows.filter(c => checked.has(c.id)).map(c => c.id);

export function Review() {
  const ui = useUI();
  const [sp, setSp] = useSearchParams();
  const status = (sp.get('status') ?? 'UNREVIEWED') as CandidateStatus | 'ALL';
  const project = sp.get('project') ?? '';
  const q = [status !== 'ALL' && `status=${status}`, project && `projectId=${project}`].filter(Boolean).join('&');
  const list = useLoad(async () => ({ q, rows: await api.get<SpeciesCandidate[]>(`/candidates${q ? `?${q}` : ''}`) }), [q]);
  const counts = useLoad(() => api.get<Record<string, number>>(`/candidates/counts${project ? `?projectId=${project}` : ''}`), [q]);
  const projects = useLoad(() => api.get<Project[]>('/projects'));
  const [sel, setSel] = useState<number | null>(null);
  const [checked, setChecked] = useState<Set<number>>(new Set());
  // 새 조건의 렌더에서 바로 선택을 분리해 다른 탭의 후보가 일괄 처리되지 않게 한다.
  const [checkedQuery, setCheckedQuery] = useState(q);
  if (checkedQuery !== q) { setCheckedQuery(q); setChecked(new Set()); }
  const reload = () => { list.reload(); counts.reload(); };
  const set = (k: string, v: string) => setSp(p => { if (v) p.set(k, v); else p.delete(k); return p; });
  // 앞 조건의 행을 남기지 않는다. 다른 탭 · 프로젝트를 기다리거나 실패했을 때 옛 행을 조작하지 못하게 한다
  const loaded = list.data?.q === q ? list.data : null;
  const rows = loaded?.rows ?? [];
  const cur = rows.find(c => c.id === sel) ?? rows[0] ?? null;
  const picked = selectedInList(rows, checked);
  const bulk = (to: CandidateStatus) => ui.openModal(<ReviewModal ids={picked} to={to} onDone={() => { setChecked(new Set()); reload(); }} />);
  return (
    <div className="page">
      <PageHead title="종 후보 근거 검토" desc="공개 관측 자료와 고객 문서에서 찾은 종 후보를 검토합니다. 승인한 종은 같은 읍면동 사업장의 다음 진단에서 관측 종과 일치하면 Verified로 표시되며, 위치 민감도와 확인 우선 그룹은 바뀌지 않습니다." />
      <ExtractCard projects={projects.data ?? []} onDone={reload} />
      <section className="card">
        <div className="card-h">
          <div className="tabs">{TABS.map(t => (
            <button key={t} className={status === t ? 'on' : ''} onClick={() => { set('status', t === 'UNREVIEWED' ? '' : t); setSel(null); }}>
              {t === 'ALL' ? '전체' : STATUS_NAME[t]}{t !== 'ALL' && counts.data ? ` ${counts.data[t] ?? 0}` : ''}</button>))}</div>
          <label className="site-pick"><span>프로젝트</span>
            <select className="sel" value={project} onChange={e => set('project', e.target.value)}>
              <option value="">전체 프로젝트</option>{(projects.data ?? []).map(p => <option key={p.id} value={p.id}>{projectName(p)}</option>)}</select></label>
        </div>
        {picked.length > 0 && <div className="rv-bulk"><b>{picked.length}건 선택</b>
          <button className="mini" onClick={() => bulk('KEEP')}>후보유지(승인)</button><button className="mini" onClick={() => bulk('NEED_MORE')}>추가근거필요</button>
          <button className="mini" onClick={() => bulk('EXCLUDED')}>제외</button><button className="linkbtn" onClick={() => setChecked(new Set())}>선택 해제</button></div>}
        {!loaded ? <Loading error={list.loading ? null : list.error} /> : rows.length === 0
          ? <Empty icon="check" title="선택한 조건에 해당하는 후보가 없습니다" desc="고객 프로젝트에 조사 문서를 등록하면 검색된 종 후보가 미검토 상태로 추가됩니다." />
          : <div className="rv-split">
            <div className="rv-list">{rows.map(c => (
              <div key={c.id} className={`rv-row ${cur?.id === c.id ? 'cur' : ''}`} onClick={() => setSel(c.id)}>
                <input type="checkbox" aria-label={`${c.speciesName} 선택`} checked={checked.has(c.id)} onClick={e => e.stopPropagation()}
                  onChange={e => setChecked(s => { const n = new Set(s); if (e.target.checked) n.add(c.id); else n.delete(c.id); return n; })} />
                <div><b>{c.speciesName}</b>{c.grade && <small> · 멸종위기 {gradeLabel(c.grade)}</small>}
                  <p>{c.regionName} · {SOURCE_NAME[c.sourceKind]} {c.sourceLabel}{c.sourceRef ? ` ${c.sourceRef}` : ''}</p></div>
                <span className={`st ${STATUS_CSS[c.status]}`}>{STATUS_NAME[c.status]}</span>
              </div>))}</div>
            {cur && <Detail key={cur.id} c={cur} onChange={reload} />}
          </div>}
      </section>
    </div>
  );
}

function Detail({ c, onChange }: { c: SpeciesCandidate; onChange: () => void }) {
  const ui = useUI();
  const log = useLoad(() => api.get<CandidateLog[]>(`/candidates/${c.id}/history`), [c.id, c.status, c.reviewedAt]);
  return (
    <div className="rv-detail">
      <div className="lbl">{c.speciesName}<small>{c.grade ? `멸종위기 야생생물 ${gradeLabel(c.grade)}` : '등급 없음'}</small></div>
      <div className="kvs plain">
        <div className="kv"><span>지역</span><b>{c.regionName}</b></div>
        {c.project && <div className="kv"><span>프로젝트</span><b>{c.project}</b></div>}
        <div className="kv"><span>출처</span><b>{SOURCE_NAME[c.sourceKind]} · {c.sourceLabel}{c.sourceRef ? ` · ${c.sourceRef}` : ''}{c.mentionCount ? ` · ${c.mentionCount}번 나옴` : ''}</b></div>
        {c.observedYear && <div className="kv"><span>관측 연도</span><b>{c.observedYear}</b></div>}
        {c.license && <div className="kv"><span>라이선스</span><b>{c.license}</b></div>}
        <div className="kv"><span>찾은 방법</span><b title={c.extractor ?? undefined}>{extractorName(c.extractor)}</b></div>
        <div className="kv"><span>상태</span><b>{STATUS_NAME[c.status]}{c.statusComment ? ` · ${c.statusComment}` : ''}</b></div>
      </div>
      {c.quote && <blockquote className="rv-quote">{c.quote}</blockquote>}
      <p className="note">문서에서 종명이 일치하면 "확인되지 않았다"는 문장도 후보에 포함될 수 있습니다. 원문을 확인한 뒤 검토 상태를 선택하세요.{c.hasFile && <> <a href={`/api/v1/renewal/candidates/${c.id}/file`} onClick={event => { event.preventDefault(); api.download(`/candidates/${c.id}/file`).catch(ui.fail); }}>원본 문서 내려받기</a></>}</p>
      <div className="btns">
        {c.status !== 'KEEP' && <button className="primary sm" onClick={() => ui.openModal(<ReviewModal ids={[c.id]} to="KEEP" onDone={onChange} />)}>후보유지(승인)</button>}
        {c.status !== 'NEED_MORE' && <button className="ghost" onClick={() => ui.openModal(<ReviewModal ids={[c.id]} to="NEED_MORE" onDone={onChange} />)}>추가근거필요</button>}
        {c.status !== 'EXCLUDED' && <button className="ghost" onClick={() => ui.openModal(<ReviewModal ids={[c.id]} to="EXCLUDED" onDone={onChange} />)}>제외</button>}
        {c.status !== 'UNREVIEWED' && <button className="linkbtn" onClick={() => ui.openModal(<ReviewModal ids={[c.id]} to="UNREVIEWED" onDone={onChange} />)}>미검토로 되돌리기</button>}
      </div>
      <div className="lbl">이력</div>
      {(log.data ?? []).length === 0 ? <p className="muted">상태 변경 이력이 없습니다.</p>
        : <ul className="ev-lines">{log.data!.map((l, i) => <li key={i}>{l.reviewedAt.slice(0, 16).replace('T', ' ')} · {l.reviewedBy ?? '-'} · {STATUS_NAME[l.fromStatus]} → {STATUS_NAME[l.toStatus]}{l.comment ? ` · ${l.comment}` : ''}</li>)}</ul>}
    </div>
  );
}

function ReviewModal({ ids, to, onDone }: { ids: number[]; to: CandidateStatus; onDone: () => void }) {
  const ui = useUI();
  const [comment, setComment] = useState('');
  const need = to === 'NEED_MORE' || to === 'EXCLUDED';
  const save = async () => {
    try {
      if (ids.length === 1) await api.put(`/candidates/${ids[0]}/review`, { status: to, comment });
      else await api.post('/candidates/review', { ids, status: to, comment });
      ui.closeModal(); ui.toast(`${ids.length}건의 검토 상태를 변경했습니다: ${STATUS_NAME[to]}`); onDone();
    } catch (e) { ui.fail(e); }
  };
  return (
    <>
      <h3>{STATUS_NAME[to]}{ids.length > 1 ? ` · ${ids.length}건` : ''}</h3>
      <p className="s">{to === 'KEEP' ? '이 지역의 종 후보 근거를 승인합니다. 같은 읍면동 사업장의 다음 진단에서 관측 종과 일치하면 해당 종 근거를 Verified로 표시합니다. 위치 민감도와 확인 우선 그룹은 바뀌지 않습니다.'
        : to === 'NEED_MORE' ? '추가로 필요한 근거를 입력하세요.' : to === 'EXCLUDED' ? '제외 사유를 입력하세요.' : '검토 상태를 미검토로 되돌립니다.'}</p>
      <textarea className="inp" rows={3} maxLength={500} value={comment} aria-label={need ? '이유' : '메모'} placeholder={need ? '이유(필수)' : '메모(선택)'} onChange={e => setComment(e.target.value)} />
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={need && !comment.trim()} onClick={save}>저장</button></div>
    </>
  );
}

function ExtractCard({ projects, onDone }: { projects: Project[]; onDone: () => void }) {
  const ui = useUI();
  const [pid, setPid] = useState<string>('');
  const [res, setRes] = useState<ExtractResult | null>(null);
  const [busy, setBusy] = useState(false);
  const project = pid || String(projects[0]?.id ?? '');
  const send = async (f: File) => {
    const form = new FormData();
    form.append('file', f);
    setBusy(true);
    try { const r = await api.upload<ExtractResult>(`/projects/${project}/candidates/document`, form); setRes(r); onDone(); }
    catch (e) { setRes(null); ui.toast(e instanceof ApiError ? e.message : '문서를 읽지 못했습니다'); } finally { setBusy(false); }
  };
  if (!projects.length) return null;
  return (
    <section className="card">
      <div className="card-h"><h2>문서에서 종 후보 찾기 <small>PDF 또는 DOCX, 30MB 이하</small></h2></div>
      <p className="note" style={{ marginTop: 0 }}>문서에서 멸종위기종 목록과 일치하는 종명이 나온 위치와 문장을 찾아, 프로젝트 대상지(읍면동)의 미검토 후보로 등록합니다. 원문을 확인해 해당 지역의 종 근거인지 검토하세요. 스캔 이미지의 글자는 읽지 못합니다.</p>
      <div className="tbl-up">
        <select className="sel" value={project} aria-label="프로젝트" onChange={e => setPid(e.target.value)}>
          {projects.map(p => <option key={p.id} value={p.id}>{projectName(p)}</option>)}</select>
        <label className="ghost file-pick"><input type="file" hidden accept=".pdf,.docx" onChange={e => { const f = e.target.files?.[0]; if (f) send(f); e.target.value = ''; }} />문서 등록</label>
        {busy && <span className="muted"><Spinner />문서를 읽고 있습니다…</span>}
      </div>
      {res && <div className={`tbl-check ${res.created ? 'ok' : 'bad'}`}>
        <b>{res.fileName}: 종명 검색 결과 {res.mentions}곳, 새 후보 {res.created}건{res.duplicates ? `, 중복 후보 ${res.duplicates}건` : ''}</b>
        {res.warnings.length > 0 && <ul className="warn">{res.warnings.map((w, i) => <li key={i}>{w}</li>)}</ul>}</div>}
    </section>
  );
}
