// 개발용 실제 EvidenceModal 검사. 기존59/공유 서버/계정/저장소를 사용하지 않는다.
import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { ApiError, reportApi, uploadApi, USE_MOCK, type EvidenceInput, type ReportItem, type UploadedFile } from '../src/lib/api';
import { EvidenceModal } from '../src/pages/ReportEvidenceForm';
import '../src/styles/global.css';
import '../src/styles/report.css';

const enabled = import.meta.env.DEV && import.meta.env.VITE_MOCK_API === 'true' && USE_MOCK;
type Mode = 'file-existing' | 'file-new' | 'text' | 'number';
let mode: Mode = 'file-existing';
let saved: ReportItem;
let notify: (() => void) | undefined;
const events: string[] = [];
const files = new Map<number, UploadedFile>();
let sequence = 100, uploadCount = 0, saveCount = 0;
let failUpload = false, failSave = false, holdUpload = false, holdSave = false;
const release: (() => void)[] = [];
const original = { id: 77, fileName: '기존_회의록.pdf', sizeBytes: 24 };
function row(next: Mode): ReportItem {
  return { id: 141, code: 'SYN-141', name: '합성 근거 항목', pillar: null, disclosureCode: 'A', disclosureName: '합성 공시', leapStage: 'P',
    evidenceClass: 'CORP_INPUT', inputType: next === 'number' ? 'number' : next === 'text' ? 'text' : 'file',
    requiredData: '파일 항목은 근거 파일로 제출합니다. 합성 자료만 선택해 주세요.', status: next === 'file-existing' ? 'met' : 'unmet', explanation: null,
    evidence: next === 'file-existing' ? { sourceKind: 'MANUAL', valueText: '기존 내용 보존', valueNum: null, unit: null,
      sourceLabel: '합성 기업', verification: 'VERIFIED', uploadId: original.id, fileName: original.fileName, updatedAt: '2026-11-04T00:00:00+09:00' } : null };
}
const record = (text: string) => { events.push(text); notify?.(); };
const wait = () => new Promise<void>(resolve => release.push(resolve));
function reset(next: Mode) {
  mode = next; saved = row(next); files.clear(); files.set(original.id, original);
  events.length = 0; uploadCount = 0; saveCount = 0; failUpload = failSave = holdUpload = holdSave = false;
}
if (enabled) {
  reset(mode);
  uploadApi.upload = async file => {
    record(`UPLOAD ${++uploadCount}: ${file.name}`);
    if (holdUpload) await wait();
    if (failUpload) { failUpload = false; record('UPLOAD 503'); throw new ApiError(503, '합성 업로드 실패. 입력은 유지됩니다.'); }
    const value = { id: ++sequence, fileName: file.name, sizeBytes: file.size };
    files.set(value.id, value); record(`UPLOAD 201 id=${value.id}`); return value;
  };
  reportApi.saveEvidence = async (id: number, body: EvidenceInput) => {
    record(`PUT ${++saveCount}: ${JSON.stringify(body)}`);
    if (holdSave) await wait();
    if (failSave) { failSave = false; record('PUT 503'); throw new ApiError(503, '합성 근거 저장 실패. 같은 파일로 다시 저장해 주세요.'); }
    const file = body.uploadId != null ? files.get(body.uploadId) : null;
    if (body.uploadId != null && !file) throw new ApiError(400, '첨부한 파일을 찾을 수 없습니다.');
    if (saved.inputType === 'file' && body.valueText?.trim() && !file) throw new ApiError(400, '이 근거항목은 근거 파일을 첨부해야 합니다.');
    const filled = saved.inputType === 'file' ? !!file : saved.inputType === 'number' ? body.valueNum != null : !!body.valueText?.trim() || !!file;
    saved = { ...saved, id, evidenceClass: filled ? 'SECURED' : 'CORP_INPUT', status: filled ? 'met' : 'unmet',
      evidence: { ...body, sourceKind: 'MANUAL', sourceLabel: '합성 기업', verification: saved.evidence?.verification ?? 'POTENTIAL',
        fileName: file?.fileName ?? null, updatedAt: '2026-11-04T00:00:00+09:00' } };
    record(`PUT 200: ${saved.status} / ${saved.evidence?.verification}`); return structuredClone(saved);
  };
}

export function EvidenceFixture() {
  const [, refresh] = useState(0);
  const [open, setOpen] = useState(false);
  useEffect(() => { notify = () => refresh(value => value + 1); return () => { notify = undefined; }; }, []);
  if (!enabled) return <p>개발 서버에서 VITE_MOCK_API=true일 때만 실행합니다.</p>;
  const choose = (next: Mode) => { reset(next); refresh(value => value + 1); };
  return <main style={{ padding: 24, maxWidth: 1000, margin: 'auto' }}>
    <h1>141 근거 입력 합성 검사</h1>
    <p>실제 근거 입력 대화상자와 60번 저장 규칙을 따르는 메모리 대역입니다. 공유 API와 DB를 호출하지 않습니다.</p>
    <fieldset disabled={open} style={{ margin: '16px 0', padding: 12 }}><legend>시작 자료</legend>
      <button onClick={() => choose('file-existing')}>기존 파일 근거</button>{' '}
      <button onClick={() => choose('file-new')}>새 파일 근거</button>{' '}
      <button onClick={() => choose('text')}>새 글 근거</button>{' '}
      <button onClick={() => choose('number')}>새 숫자 근거</button>
    </fieldset>
    <fieldset disabled={open} style={{ margin: '16px 0', padding: 12 }}><legend>다음 요청 조건 (열기 전에 선택)</legend>
      <label><input type="checkbox" checked={failUpload} onChange={e => { failUpload = e.target.checked; refresh(value => value + 1); }} />업로드 한 번 실패</label>{' '}
      <label><input type="checkbox" checked={failSave} onChange={e => { failSave = e.target.checked; refresh(value => value + 1); }} />근거 저장 한 번 실패</label>{' '}
      <label><input type="checkbox" checked={holdUpload} onChange={e => { holdUpload = e.target.checked; refresh(value => value + 1); }} />업로드 보류</label>{' '}
      <label><input type="checkbox" checked={holdSave} onChange={e => { holdSave = e.target.checked; refresh(value => value + 1); }} />저장 보류</label>
    </fieldset>
    <button className="btn primary" onClick={() => setOpen(true)}>근거 입력 열기</button>
    <p>선택: {mode} / 업로드 {uploadCount}회 / 저장 {saveCount}회</p>
    <p>보류 풀기: 대화상자가 열린 상태에서도 키보드 Alt+R을 누를 수 있습니다.</p>
    <p>Shift+F8: 열린 양식에 페이지가 만든 ‘합성근거.csv’를 넣습니다. OS 파일 선택기 검사가 아닌 합성 File 입력 검사입니다.</p>
    <pre style={{ whiteSpace: 'pre-wrap' }}>{JSON.stringify(saved, null, 2)}</pre>
    <h2>요청 기록</h2><pre style={{ whiteSpace: 'pre-wrap' }}>{events.join('\n')}</pre>
    {open && <EvidenceModal key={mode} item={saved} scope={{ org: 141 }} onClose={() => setOpen(false)} onSaved={() => { setOpen(false); refresh(value => value + 1); }} />}
  </main>;
}
if (enabled) {
  const controls = (event: KeyboardEvent) => {
    if (event.altKey && event.key.toLowerCase() === 'r') {
      event.preventDefault(); holdUpload = holdSave = false; release.splice(0).forEach(resolve => resolve()); record('대기 요청 해제');
    }
    if (event.shiftKey && event.key === 'F8') {
      event.preventDefault();
      const input = document.querySelector<HTMLInputElement>('dialog[open] input[type="file"]');
      if (!input || input.matches(':disabled')) { record('합성 파일 입력 불가: 양식을 열거나 전송 완료를 확인하세요.'); return; }
      const transfer = new DataTransfer();
      transfer.items.add(new File(['항목,내용\nSYN141,합성 근거\n'], '합성근거.csv', { type: 'text/csv' }));
      input.files = transfer.files;
      input.dispatchEvent(new Event('change', { bubbles: true }));
      record('Shift+F8: 페이지 생성 합성근거.csv 선택 (OS 선택기 아님)');
    }
  };
  document.addEventListener('keydown', controls);
  import.meta.hot?.dispose(() => document.removeEventListener('keydown', controls));
}
createRoot(document.getElementById('root')!).render(<StrictMode><EvidenceFixture /></StrictMode>);
