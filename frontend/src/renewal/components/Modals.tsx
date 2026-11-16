// 대화상자: 유료 이용 안내, 프로젝트 문의, 기업 근거 입력(글 · 숫자 · 근거 파일), 설명 완료 사유, 확인

import { canSaveFrameworks, frameworkChoices } from '../lib/frameworkChoice';
import type { Draft } from '../lib/docai';
import { useState } from 'react';
import type { ActionGroup, Framework, IndicatorRow, Me } from '../lib/api';
import { useBoundApi } from '../lib/useBoundApi';
import { numericParts, validEvidenceNumber } from '../lib/evidenceInput';
import { byFw, fwShort } from '../lib/format';
import { useAuth } from '../lib/auth';
import { useUI } from '../lib/ui';

export function PlanModal() {
  const ui = useUI();
  return (
    <>
      <h3>열람 범위 안내</h3>
      <p className="s">현재 이용 범위에 포함되지 않은 기능입니다. 담당 컨설턴트에게 이용 범위를 문의하세요.</p>
      <div className="plan-cmp">
        <div><b>무료</b><ul><li>지도(현황) · 사업장 등록 · 진단</li><li>설정된 무료 열람 범위의 이슈와 신뢰도</li><li>공시 대응률 · 근거 입력</li><li>활동 추천 · 프로젝트 문의</li></ul></div>
        <div className="pro"><b>유료</b><ul><li>무료의 모든 기능</li><li>전체 이슈 목록 · 근거 원자료 · 신뢰도 세부</li><li>PDF 보고서 내보내기</li><li>Excel 근거표 내보내기</li></ul></div>
      </div>
      <div className="btns">
        <button className="ghost" onClick={ui.closeModal}>닫기</button>
        <button className="primary" onClick={() => ui.openModal(<InquiryModal kind="PLAN" />)}>이용 범위 문의</button>
      </div>
    </>
  );
}

const PERIODS = ['2026년 4분기', '2027년 상반기', '2027년 하반기', '미정'];
const TYPE_NAME: Record<string, string> = { PROJECT: '보전 · 복원 프로젝트', PLAN: '유료 이용', CONSULTING: '공시 컨설팅' };

export function InquiryModal({ group, groups = [], siteId, kind = 'PROJECT', onSent, initialMessage }: {
  group?: string; groups?: ActionGroup[]; siteId?: number; kind?: 'PROJECT' | 'PLAN' | 'CONSULTING'; onSent?: () => void; initialMessage?: string;
}) {
  const ui = useUI();
  const api = useBoundApi();
  const { me } = useAuth();
  // 활동 그룹은 이슈마다 따로 오므로 같은 이름은 한 번만 보여 준다
  const options = [...new Map(groups.map(g => [g.code, g.name])).entries()];
  const [f, setF] = useState({ type: kind, activityGroup: group ?? '', contactName: me?.name ?? '', email: me?.email ?? '',
    wishPeriod: PERIODS[1], message: initialMessage ?? '', agree: false });
  const [sending, setSending] = useState(false);
  const set = (k: keyof typeof f, v: string | boolean) => setF(x => ({ ...x, [k]: v }));
  const send = async () => {
    if (!f.agree) return ui.toast('문의를 보내려면 개인정보 수집·이용에 동의하세요.');
    setSending(true);
    try {
      const r = await api.post<{ ticketNo: string }>('/inquiries', { ...f, activityGroup: f.activityGroup || null, siteId: siteId ?? null });
      api.assertCurrent();
      const g = groups.find(x => x.code === f.activityGroup);
      onSent?.();
      ui.openModal(
        <>
          <div className="ok-box">
            <div className="ok-ic"><svg width="26" height="20" viewBox="0 0 26 20" aria-hidden="true"><path d="M2 10l7 7L24 2" fill="none" stroke="#fff" strokeWidth="3" strokeLinecap="round" strokeLinejoin="round" /></svg></div>
            <h3>문의가 접수되었습니다</h3><p className="s" style={{ margin: 0 }}>담당 컨설턴트가 내용을 확인한 뒤 입력한 이메일로 연락드립니다. 비용과 기간은 상담에서 안내합니다.</p>
          </div>
          <div className="ticket">
            <div className="kv"><span>접수번호</span><b>{r.ticketNo}</b></div>
            <div className="kv"><span>문의 유형</span><b>{TYPE_NAME[f.type]}</b></div>
            <div className="kv"><span>관심 활동</span><b>{g ? g.name : '미정'}</b></div>
          </div>
          <div className="btns"><button className="primary" onClick={ui.closeModal}>확인</button></div>
        </>,
      );
    } catch (e) { ui.fail(e); } finally { setSending(false); }
  };
  return (
    <>
      <h3>상담 문의</h3>
      <p className="s">문의 내용은 담당 컨설턴트에게 전달됩니다. 비용과 기간은 상담에서 안내합니다.</p>
      <div className="field"><label htmlFor="qType">문의 유형</label>
        <select className="sel" id="qType" value={f.type} onChange={e => set('type', e.target.value)}>
          {Object.entries(TYPE_NAME).filter(([k]) => k !== 'PLAN' || me?.paywall || f.type === 'PLAN').map(([k, n]) => <option key={k} value={k}>{n}</option>)}
        </select></div>
      {groups.length > 0 && <div className="field"><label htmlFor="qGroup">관심 활동</label>
        <select className="sel" id="qGroup" value={f.activityGroup} onChange={e => set('activityGroup', e.target.value)}>
          {options.map(([code, name]) => <option key={code} value={code}>{name}</option>)}
          <option value="">아직 정하지 않았습니다</option>
        </select></div>}
      <div className="row2 contact">
        <div className="field"><label htmlFor="qName">담당자</label><input className="inp" id="qName" value={f.contactName} onChange={e => set('contactName', e.target.value)} /></div>
        <div className="field"><label htmlFor="qMail">이메일</label><input className="inp" id="qMail" type="email" value={f.email} onChange={e => set('email', e.target.value)} /></div>
      </div>
      <div className="field"><label htmlFor="qWhen">희망 시작 시기</label>
        <select className="sel" id="qWhen" value={f.wishPeriod} onChange={e => set('wishPeriod', e.target.value)}>{PERIODS.map(p => <option key={p}>{p}</option>)}</select></div>
      <div className="field"><label htmlFor="qMsg">문의 내용</label>
        <textarea className="inp" id="qMsg" placeholder="예산, 대상 부지, 일정 등 문의 내용을 작성하세요" value={f.message} onChange={e => set('message', e.target.value)} /></div>
      <label className="chk"><input type="checkbox" checked={f.agree} onChange={e => set('agree', e.target.checked)} /> 문의 처리를 위한 개인정보 수집·이용에 동의합니다</label>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary" disabled={sending} onClick={send}>문의 보내기</button></div>
    </>
  );
}

/**
 * 못 채운 근거항목의 설명: 해당 없음(사유), 측정 불가(사유와 개선 계획), 추정값(산출 방법과 가정).
 * 설명 완료는 전체 항목 수에 포함하고 충족 건수에서는 제외한다. orgQ 는 직원이 고른 고객사의 주소 조각.
 * 사업장별 근거항목은 site 로 그 사업장의 사유를 적는다.
 */
export function ExplainModal({ row, framework, orgQ, site, onSaved }: {
  row: IndicatorRow; framework: string; orgQ: string; site?: { siteId: number; siteName: string } | null; onSaved: () => void;
}) {
  const ui = useUI();
  const api = useBoundApi();
  const ex = site ? row.sites.find(s => s.siteId === site.siteId)?.explanation ?? null : row.explanation;
  const [kind, setKind] = useState<'NOT_MATERIAL' | 'NOT_MEASURABLE' | 'ESTIMATE'>(ex?.kind ?? 'NOT_MATERIAL');
  const [estimate, setEstimate] = useState(ex?.estimateValue ?? '');
  const [reason, setReason] = useState(ex?.reason ?? '');
  const [method, setMethod] = useState(ex?.method ?? '');
  const [assumption, setAssumption] = useState(ex?.assumption ?? '');
  const [plan, setPlan] = useState(ex?.plan ?? '');
  const [saving, setSaving] = useState(false);
  const q = query(orgQ, site?.siteId);
  const save = async () => {
    setSaving(true);
    try {
      await api.put(`/evidence/indicators/${row.indicatorId}/explanation${q}`, {
        kind, reason: kind === 'ESTIMATE' ? null : reason.trim(), plan: kind === 'NOT_MEASURABLE' ? plan.trim() : null,
        estimateValue: kind === 'ESTIMATE' ? estimate.trim() : null,
        method: kind === 'ESTIMATE' ? method.trim() : null, assumption: kind === 'ESTIMATE' ? assumption.trim() : null,
      });
      api.assertCurrent();
      ui.closeModal();
      ui.toast('사유 또는 추정값을 저장했습니다');
      onSaved();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  const remove = async () => {
    setSaving(true);
    try {
      await api.del(`/evidence/indicators/${row.indicatorId}/explanation${q}`);
      api.assertCurrent();
      ui.closeModal();
      ui.toast('설명을 삭제했습니다');
      onSaved();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  const needPlan = kind === 'NOT_MEASURABLE';
  const isEstimate = kind === 'ESTIMATE';
  return (
    <>
      <h3>사유 또는 추정값 입력</h3>
      <p className="s">{framework} {row.disclosureCode} · {row.name}{site ? ` · ${site.siteName}` : ''}</p>
      <p className="note">사유나 추정값만 등록한 항목은 "설명 완료"로 구분합니다. 전체 항목 수에는 포함되지만 충족 건수에는 포함되지 않아 대응률은 올라가지 않습니다.</p>
      <div className="field"><div className="fl">설명 유형</div>
        <div className="seg">
          <button className={kind === 'NOT_MATERIAL' ? 'on' : ''} onClick={() => setKind('NOT_MATERIAL')}>해당 없음(중요하지 않음)</button>
          <button className={kind === 'NOT_MEASURABLE' ? 'on' : ''} onClick={() => setKind('NOT_MEASURABLE')}>측정 불가</button>
          <button className={kind === 'ESTIMATE' ? 'on' : ''} onClick={() => setKind('ESTIMATE')}>추정값</button>
        </div></div>
      {isEstimate && <p className="hint">추정값은 Potential(예측)로 표시합니다.</p>}
      {isEstimate && <div className="field"><label htmlFor="exEst">추정값 <small>단위 포함. 예: 약 12 ha</small></label>
        <input className="inp" id="exEst" maxLength={200} value={estimate} onChange={e => setEstimate(e.target.value)} /></div>}
      {isEstimate ? <>
        {ex?.kind === 'ESTIMATE' && !ex.method && ex.reason && <p className="note">이전에 입력한 산출 방법과 가정: {ex.reason}</p>}
        <div className="field"><label htmlFor="exMethod">산출 방법</label><textarea className="inp" id="exMethod" rows={3} maxLength={2000} value={method} onChange={e => setMethod(e.target.value)} placeholder="예: 위성영상 판독 면적 × 토지피복 비율" /></div>
        <div className="field"><label htmlFor="exAssumption">가정</label><textarea className="inp" id="exAssumption" rows={3} maxLength={2000} value={assumption} onChange={e => setAssumption(e.target.value)} placeholder="예: 현장 측정 전이며 2024년 토지피복 비율이 유지된 것으로 가정" /></div>
      </> : <div className="field"><label htmlFor="exReason">사유</label>
        <textarea className="inp" id="exReason" rows={3} maxLength={2000} placeholder={isEstimate ? '예: 위성영상 판독 면적 × 2024년 토지피복 비율로 추정. 현장 측정 전 값' : needPlan ? '예: 사업장 단위 배출 자료를 아직 따로 모으지 않습니다' : '예: 이 사업장 업종에는 해당하는 활동이 없습니다'}
          value={reason} onChange={e => setReason(e.target.value)} /></div>}
      {needPlan && <div className="field"><label htmlFor="exPlan">개선 계획 <small>필수</small></label>
        <textarea className="inp" id="exPlan" rows={3} maxLength={2000} placeholder="예: 내년 상반기부터 사업장별로 측정합니다" value={plan} onChange={e => setPlan(e.target.value)} /></div>}
      <div className="btns">{ex && <button className="ghost" disabled={saving} onClick={remove}>설명 삭제</button>}
        <button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={saving || (isEstimate ? !estimate.trim() || !method.trim() || !assumption.trim() : !reason.trim()) || (needPlan && !plan.trim())} onClick={save}>설명 저장</button></div>
    </>
  );
}

/**
 * 기업 입력 근거: 작성 안내를 보면서 글 · 숫자를 적거나 근거 파일을 첨부한다(자동 추출 없음).
 * 입력 칸은 대조표 07 의 input_type 을 따른다: text 글, number 숫자, file 근거 파일. 첨부만으로 검증 수준은 올라가지 않는다.
 */
export function InputModal({ row, framework, orgQ = '', site, onSaved, draft, doc }: {
  row: IndicatorRow; framework: string; orgQ?: string; site?: { siteId: number; siteName: string } | null; onSaved: () => void;
  /** AI 문서 분석 후보에서 가져온 초안(저장 전). 되돌리면 가져오기 전 값으로 돌아간다 */
  draft?: Draft | null;
  /** 초안이 나온 사업장 문서 파일 · 쪽(저장하면 근거의 출처로 남는다) */
  doc?: { fileId: number; page: number; title?: string } | null;
}) {
  const ui = useUI();
  const api = useBoundApi();
  const mine = row.evidence.find(e => e.origin === 'manual' && (site ? e.siteId === site.siteId : e.siteId == null));
  const kind = row.inputType === 'number' ? 'number' : row.inputType === 'file' ? 'file' : 'text';
  const number = numericParts(mine?.valueText, mine?.valueNum, mine?.unit);
  const before = { text: kind === 'number' ? number.number : mine?.valueText ?? '', unit: number.unit };
  const [applied, setApplied] = useState(!!draft);
  // 숫자 초안은 단위가 없어도 기존 단위를 비운다(다른 단위가 남아 뜻이 바뀌지 않게)
  const [text, setText] = useState(draft ? (kind === 'number' ? draft.number : draft.text || before.text) : before.text);
  const [unit, setUnit] = useState(draft && kind === 'number' ? draft.unit : before.unit);
  const [file, setFile] = useState<File | null>(null);
  const [over, setOver] = useState(false);
  const [saving, setSaving] = useState(false);
  const [dropFile, setDropFile] = useState(false);
  const q = query(orgQ, site?.siteId);
  const keptFile = !!mine?.fileName && !dropFile;
  // 사업장 문서에서 가져온 초안은 그 문서가 근거 파일이다(서버도 같은 규칙)
  const hasFile = !!file || keptFile || (applied && !!doc);
  // 저장하면 충족이 되는지: 숫자는 숫자, 파일은 파일, 글은 글이나 파일(서버와 같은 규칙)
  const fills = kind === 'number' ? validEvidenceNumber(text) : kind === 'file' ? hasFile : !!text.trim() || hasFile;
  const save = async () => {
    if (kind === 'number' && text.trim() && !validEvidenceNumber(text)) return ui.toast('정수 14자리, 소수 4자리까지 입력하세요. 단위는 별도 칸에 입력하세요.');
    if (file && (file.size > 30 * 1024 * 1024 || !/\.(csv|xlsx|pdf|doc|docx)$/i.test(file.name))) return ui.toast('CSV, XLSX, PDF, DOC, DOCX 파일을 30MB 이하로 첨부하세요.');
    if (kind === 'file' && text.trim() && !hasFile) return ui.toast('이 근거항목은 근거 파일을 첨부해야 합니다');
    setSaving(true);
    try {
      let uploadId: number | null = null;
      if (file) {
        const form = new FormData();
        form.append('file', file);
        uploadId = (await api.upload<{ id: number }>('/uploads', form)).id;
      }
      await api.put(`/evidence/indicators/${row.indicatorId}${q}`, {
        valueText: kind === 'number' ? null : text.trim() || null,
        valueNum: kind === 'number' && text.trim() ? Number(text) : null,
        unit: kind === 'number' && text.trim() ? unit.trim() || null : null,
        uploadId, removeFile: dropFile && !file,
        // 근거 하나에는 원문 출처 하나: 파일을 새로 첨부하면 그 파일이 출처다(문서 출처는 보내지 않는다)
        materialFileId: applied && doc && !file ? doc.fileId : null, pageRef: applied && doc && !file ? `${doc.page}쪽` : null,
      });
      api.assertCurrent();
      ui.closeModal();
      ui.toast(fills ? '근거를 저장했습니다' : '입력 내용을 저장했습니다. 준비 상태는 보고서에서 확인하세요.');
      onSaved();
    } catch (e) { ui.fail(e); } finally { setSaving(false); }
  };
  return (
    <>
      <h3>근거 입력</h3>
      <p className="s">{framework} {row.disclosureCode} · {row.name}{site ? ` · ${site.siteName}` : ''}</p>
      {row.guide && <div className="guide"><b>입력 안내</b>{row.guide}</div>}
      {draft && applied && <div className="draft-note" role="status">
        <p><b>AI 분석 후보에서 가져온 초안입니다.</b> 원문과 맞는지 확인하고 저장해야 반영됩니다. 저장해도 Verified(검증 완료)가 되지는 않습니다.</p>
        <p className="src">{draft.source}</p>
        {draft.caution && <p className="warn">{draft.caution}</p>}
        <button className="linkbtn" onClick={() => { setText(before.text); setUnit(before.unit); setApplied(false); }}>가져오기 전 값으로 되돌리기</button>
      </div>}
      {kind === 'number'
        ? <div className="row2"><div className="field"><label htmlFor="inNum">숫자 값 <small>소수 4자리까지</small></label>
          <input className="inp" id="inNum" inputMode="decimal" placeholder="예: 1200" value={text} onChange={e => setText(e.target.value)} /></div>
          <div className="field"><label htmlFor="inUnit">단위 <small>선택</small></label><input className="inp" id="inUnit" maxLength={30} placeholder="예: m³" value={unit} onChange={e => setUnit(e.target.value)} /></div></div>
        : <div className="field"><label htmlFor="inTxt">내용 {kind === 'file' && <small>선택. 첨부 파일에 대한 설명</small>}</label>
          <textarea className="inp" id="inTxt" rows={kind === 'file' ? 2 : 5} placeholder={kind === 'file' ? '예: 2025년 이사회 회의록' : '관련 정책, 담당 조직, 운영 방식 등을 입력하세요'}
            value={text} onChange={e => setText(e.target.value)} /></div>}
      <div className="field"><div className="fl">근거 파일 <small>{kind === 'file' ? '충족에 필요' : '선택'}</small></div>
        <small className="hint">CSV, XLSX, PDF, DOC, DOCX. 30MB 이하</small>
        <label className={`drop ${over ? 'over' : ''}`}
          onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={() => setOver(false)}
          onDrop={e => { e.preventDefault(); setOver(false); setFile(e.dataTransfer.files[0] ?? null); }}>
          <input type="file" accept=".csv,.xlsx,.pdf,.doc,.docx" hidden onChange={e => setFile(e.target.files?.[0] ?? null)} />
          <span>{file ? <><b>{file.name}</b> ({(file.size / 1024).toFixed(0)} KB)</> : applied && doc ? <><b>{doc.title ?? '사업장 문서'} · {doc.page}쪽</b> (이 문서가 근거 출처가 됩니다. 다른 파일을 고르면 그 파일로 바뀝니다)</> : keptFile ? <><b>{mine?.fileName}</b> (현재 첨부 파일. 다시 선택하면 교체)</> : <><b>파일 선택</b> 또는 이곳에 끌어다 놓기</>}</span>
        </label>
        {applied && doc && !file && keptFile && <small className="hint">지금 첨부된 {mine?.fileName}은(는) 저장하면 떨어지고, 위 문서가 출처로 남습니다.</small>}
        {(file || (keptFile && !(applied && doc))) && <button className="linkbtn" onClick={() => { setFile(null); if (mine?.fileName) setDropFile(true); }}>첨부 해제</button>}
        {dropFile && !file && <small className="hint">저장하면 이 근거에서 파일 첨부를 해제합니다.</small>}
        <small className="hint">여기 첨부한 파일은 AI로 분석하지 않습니다. AI 근거 찾기는 사업장 문서에 올린 문서에서 합니다. 파일 첨부만으로 Verified(검증 완료)가 되지는 않습니다.</small></div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={saving || (kind === 'file' && !!text.trim() && !hasFile) || (!text.trim() && !hasFile && !mine)} onClick={save}>근거 저장</button></div>
    </>
  );
}

/** 주소 뒤 조각: 컨설턴트가 고른 고객사(orgQ)와 사업장별 근거항목의 사업장 */
function query(orgQ: string, siteId?: number) {
  const parts = [orgQ, siteId != null ? `siteId=${siteId}` : ''].filter(Boolean);
  return parts.length ? `?${parts.join('&')}` : '';
}

/** 첫 설정 뒤 보고서의 공시 기준 바꾸기(기업 단위, 하나 이상). 첫 설정 화면과 같은 고르기 칸 */
export function FrameworksModal({ all, onDone }: { all: Framework[]; onDone: (m: Me) => void }) {
  const ui = useUI();
  const api = useBoundApi();
  const { me } = useAuth();
  const choices = frameworkChoices(all, me?.frameworks ?? []);
  const [pick, setPick] = useState<Set<string>>(new Set(choices.initial));
  const [busy, setBusy] = useState(false);
  const canSave = canSaveFrameworks(all, pick);
  const save = async () => {
    setBusy(true);
    try {
      const m = await api.put<Me>('/me/frameworks', { frameworks: [...pick].sort(byFw) });
      api.assertCurrent();
      ui.closeModal(); ui.toast('공시 기준을 변경했습니다'); onDone(m);
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return (
    <>
      <h3>공시 기준 변경</h3>
      <p className="s">보고서에 표시할 공시 기준을 선택하세요. 기업 전체에 적용됩니다.</p>
      <div className="fwo">{[...choices.shown].sort((a, b) => byFw(a.code, b.code)).map(f => (
        <button key={f.code} className={pick.has(f.code) ? 'on' : ''} onClick={() => setPick(p => { const n = new Set(p); if (n.has(f.code)) n.delete(f.code); else n.add(f.code); return n; })}>
          <span className="bx" /><span><b>{f.name}</b><small>{fwShort(f.code)} {f.version}{f.indicator_count === 0 && ' · 근거항목 없음'}</small></span>
        </button>
      ))}</div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={busy || !canSave} data-hint={!canSave ? '근거항목이 있는 공시 기준을 하나 이상 선택하세요' : undefined} onClick={save}>공시 기준 저장</button></div>
    </>
  );
}

export function ConfirmModal({ title, body, ok, onOk }: { title: string; body: string; ok: string; onOk: () => void }) {
  const ui = useUI();
  return (
    <>
      <h3>{title}</h3><p className="s">{body}</p>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button><button className="primary danger" onClick={() => { ui.closeModal(); onOk(); }}>{ok}</button></div>
    </>
  );
}
