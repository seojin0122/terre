import { useRef, useState, type SubmitEvent } from 'react';
import { ApiError } from '../lib/api';
import { actionApi } from '../lib/actionApi';
import type { ActionGroup, InquiryCreated, InquiryInput } from '../lib/actionPanel';
import { Modal } from './Modal';

export function ActionInquiry({ siteId, groups, group, initialMessage, contactName, email, assessmentId, issueCode, activityCode, messageForGroup, onClose }: {
  siteId: number; groups: ActionGroup[]; group?: string; initialMessage: string;
  contactName: string; email: string; assessmentId?: number; issueCode?: string; activityCode?: string;
  messageForGroup?: (selected?: ActionGroup) => string; onClose: () => void;
}) {
  const [form, setForm] = useState<InquiryInput>({ type: 'PROJECT', activityGroup: group ?? null, siteId,
    contactName, email, wishPeriod: '미정', message: initialMessage, agree: false,
    ...(assessmentId == null ? {} : { assessmentId }), ...(issueCode ? { issueCode } : {}), ...(activityCode ? { activityCode } : {}) });
  const [sending, setSending] = useState(false);
  const pending = useRef(false);
  const [error, setError] = useState<string | null>(null);
  const [receipt, setReceipt] = useState<InquiryCreated | null>(null);
  const [generatedMessage, setGeneratedMessage] = useState(initialMessage);
  // 취소뿐 아니라 ×·Esc도 같은 요청 잠금을 확인해, 재열기로 중복 전송을 우회하지 못하게 한다.
  const requestClose = () => { if (!pending.current) onClose(); };
  const set = <K extends keyof InquiryInput>(key: K, value: InquiryInput[K]) => setForm(f => ({ ...f, [key]: value }));
  const chooseGroup = (code: string) => {
    // 같은 그룹명이 여러 이슈에 있어도 처음 선택한 이슈와 활동의 연결을 유지한다.
    const candidate = groups.find(value => value.code === code && value.issueCode === issueCode)
      ?? groups.find(value => value.code === code);
    const nextMessage = messageForGroup?.(candidate);
    setForm(f => ({ ...f, activityGroup: code || null, issueCode: candidate?.issueCode ?? issueCode,
      activityCode: code === group && candidate?.issueCode === issueCode ? activityCode : undefined,
      message: nextMessage != null && f.message === generatedMessage ? nextMessage : f.message }));
    if (nextMessage != null) setGeneratedMessage(nextMessage);
  };
  const send = async (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (pending.current) return;
    if (!form.agree) { setError('개인정보 수집·이용에 동의해 주세요.'); return; }
    pending.current = true; setSending(true); setError(null);
    try { setReceipt(await actionApi.inquire({ ...form, contactName: form.contactName.trim(), email: form.email.trim() })); }
    catch (e) { setError(e instanceof ApiError ? e.message : '문의를 보내지 못했습니다. 다시 시도해 주세요.'); }
    finally { pending.current = false; setSending(false); }
  };
  const options = [...new Map(groups.map(g => [g.code, g.name])).entries()];
  return <Modal title={receipt ? '문의가 접수되었습니다' : '프로젝트 문의'} onClose={requestClose}>
    {receipt ? <div className="action-inquiry">
      <p>담당 컨설턴트가 확인하고 적어 주신 이메일로 연락드립니다. 비용과 기간은 상담에서 안내합니다.</p>
      <p role="status">접수번호 <strong>{receipt.ticketNo}</strong></p>
      <button type="button" className="btn primary" onClick={requestClose}>확인</button>
    </div> : <form className="action-inquiry" onSubmit={send}>
      <p>남겨 주신 내용은 담당 컨설턴트에게 전달됩니다. 비용과 기간은 상담에서 안내합니다.</p>
      <fieldset disabled={sending}>
        <label>문의 유형<select className="sel" value={form.type} onChange={e => set('type', e.target.value as InquiryInput['type'])}>
          <option value="PROJECT">보전·복원 프로젝트</option><option value="CONSULTING">공시 컨설팅</option></select></label>
        {options.length > 0 && <label>관심 활동<select className="sel" value={form.activityGroup ?? ''} onChange={e => chooseGroup(e.target.value)}>
          <option value="">아직 정하지 않았습니다</option>{options.map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label>}
        <label>담당자<input className="inp" required maxLength={100} value={form.contactName} onChange={e => set('contactName', e.target.value)} /></label>
        <label>이메일<input className="inp" required type="email" value={form.email} onChange={e => set('email', e.target.value)} /></label>
        <label>희망 시작 시기<input className="inp" maxLength={60} value={form.wishPeriod} onChange={e => set('wishPeriod', e.target.value)} /></label>
        <label>문의 내용<textarea className="inp" maxLength={3000} rows={6} value={form.message} onChange={e => set('message', e.target.value)} /></label>
        <label className="action-consent"><input type="checkbox" checked={form.agree} onChange={e => set('agree', e.target.checked)} />문의 처리를 위한 개인정보 수집·이용에 동의합니다</label>
      </fieldset>
      {error && <p className="form-error" role="alert">{error}</p>}
      <div className="action-buttons"><button type="button" className="btn" disabled={sending} onClick={requestClose}>취소</button>
        <button type="submit" className="btn primary" disabled={sending}>{sending ? '보내는 중…' : '문의 보내기'}</button></div>
    </form>}
  </Modal>;
}
