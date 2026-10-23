// 근거 입력 창(#82, 화면명세서 S-17): 입력 안내(필요한 자료)를 보고 글이나 숫자 값을 적고, 근거 파일을 붙인다(선택).
// 충족 · 신뢰도(Potential/Verified)는 서버가 판정해 돌려준 값으로만 보인다. 화면은 저장만 하고 상태를 바꾸지 않는다.
// 파일은 저장할 때 먼저 올리고(POST /uploads) 받은 번호를 근거와 같이 보낸다. 근거 저장이 실패해도 올린 파일은 기억해 두고, 같은 파일로 다시 저장할 때는 다시 올리지 않는다.
// 저장하는 동안에는 파일 바꾸기 · 첨부 빼기를 막는다(올리는 파일과 고른 파일이 달라지지 않게).

import { useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { Modal } from '../components/Modal';
import {
  ApiError,
  reportApi,
  uploadApi,
  UPLOAD_EXTENSIONS,
  UPLOAD_MAX_BYTES,
  type ReportItem,
  type ReportScope,
  type UploadedFile,
} from '../lib/api';
import { REPORT_TEXT as T } from '../copy/report';

/** 근거 입력 대화상자. 저장에 성공하면 onSaved, 실패하면 열어 둔 채 입력값을 지킨다 */
export function EvidenceModal({ item, scope, onClose, onSaved }: {
  item: ReportItem;
  scope: ReportScope;
  onClose: () => void;
  onSaved: () => void;
}) {
  return (
    <Modal title={T.evidenceTitle} className="report-modal" onClose={onClose}>
      <EvidenceForm item={item} scope={scope} onCancel={onClose} onSaved={onSaved} />
    </Modal>
  );
}

type FieldErrors = { value?: string; file?: string };
/** 쉼표를 뺀 숫자 글: 부호 · 소수점만 */
const NUMBER_RE = /^-?(\d+(\.\d*)?|\.\d+)$/;

/** 파일 형식 · 크기를 먼저 본다. 괜찮으면 null */
function fileProblem(f: File): string | null {
  const ext = f.name.split('.').pop()?.toLowerCase() ?? '';
  if (!UPLOAD_EXTENSIONS.includes(ext)) return T.fileType;
  if (f.size > UPLOAD_MAX_BYTES) return T.fileSize;
  return null;
}

function EvidenceForm({ item, scope, onCancel, onSaved }: {
  item: ReportItem;
  scope: ReportScope;
  onCancel: () => void;
  onSaved: () => void;
}) {
  const ev = item.evidence;
  // 숫자 근거항목은 숫자 + 단위, 그 밖에는 글 칸 하나
  const numeric = item.inputType === 'number';
  // 기존 값을 채워 둔다. 숫자는 받은 자릿수 그대로
  const [text, setText] = useState(ev?.valueText ?? '');
  const [num, setNum] = useState(ev?.valueNum != null ? String(ev.valueNum) : '');
  const [unit, setUnit] = useState(ev?.unit ?? '');
  /** 이미 붙어 있는 파일. 빼면 null */
  const [current, setCurrent] = useState(ev?.uploadId != null ? { id: ev.uploadId, fileName: ev.fileName ?? T.attachedFile } : null);
  /** 새로 고른 파일 */
  const [file, setFile] = useState<File | null>(null);
  /** 이미 올린 파일과 받은 번호. 고른 파일이 바로 그 파일일 때만 다시 쓴다(늦게 온 이전 파일의 응답을 새 파일에 쓰지 않게) */
  const [uploaded, setUploaded] = useState<{ file: File; res: UploadedFile } | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const valueRef = useRef<HTMLInputElement & HTMLTextAreaElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);

  const pickFile = (e: ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files?.[0] ?? null;
    if (f && fileProblem(f)) {
      setErrors(er => ({ ...er, file: fileProblem(f)! }));
      setFile(null);
      e.target.value = '';
      return;
    }
    setErrors(er => ({ ...er, file: undefined }));
    setFile(f);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;
    const numText = num.trim().replace(/,/g, '');
    // 보통 숫자만 받는다(0x10 · 1e5 같은 표기는 다른 값으로 읽혀서 막는다)
    const numOk = NUMBER_RE.test(numText);
    const valueNum = numeric && numText && numOk ? Number(numText) : null;
    const hasValue = numeric ? !!numText : !!text.trim();
    const next: FieldErrors = {};
    if (numeric && numText && !numOk) next.value = T.numberInvalid;
    else if (!hasValue && !file && !current) next.value = T.evidenceEmpty;
    if (file && fileProblem(file)) next.file = fileProblem(file)!;
    setErrors(next);
    if (next.value) return valueRef.current?.focus();
    if (next.file) return fileRef.current?.focus();

    setBusy(true);
    setFormError(null);
    try {
      let uploadId = current?.id ?? null;
      if (file) {
        const up = uploaded?.file === file ? uploaded.res : await uploadApi.upload(file);
        setUploaded({ file, res: up });
        uploadId = up.id;
      }
      await reportApi.saveEvidence(item.id, {
        valueText: numeric ? null : text.trim() || null,
        valueNum,
        unit: valueNum != null ? unit.trim() || null : null,
        uploadId,
      }, scope);
      onSaved();
    } catch (err) {
      setFormError(err instanceof ApiError ? err.message : T.saveError);
      setBusy(false);
    }
  };

  const valueErrId = `ev-${item.id}-value-err`;
  const fileErrId = `ev-${item.id}-file-err`;
  return (
    <form className="report-form" onSubmit={submit} noValidate>
      <p className="report-form-item">
        <b>{item.name}</b> <small>{item.code}</small>
      </p>
      <div className="report-guide">
        <b>{T.evidenceGuide}</b>
        <p>{item.requiredData ?? T.noGuide}</p>
      </div>

      {numeric ? (
        <div className={`field${errors.value ? ' invalid' : ''}`}>
          <label htmlFor={`ev-${item.id}-num`}>{T.evidenceNumber}</label>
          <div className="report-num">
            <input ref={valueRef} id={`ev-${item.id}-num`} className="inp" inputMode="decimal" value={num}
              aria-invalid={!!errors.value} aria-describedby={errors.value ? valueErrId : undefined}
              onChange={e => setNum(e.target.value)} />
            <input id={`ev-${item.id}-unit`} className="inp" aria-label={T.evidenceUnit} value={unit} maxLength={30}
              placeholder={T.evidenceUnitPlaceholder} onChange={e => setUnit(e.target.value)} />
          </div>
          {errors.value && <p id={valueErrId} className="field-error">{errors.value}</p>}
        </div>
      ) : (
        <div className={`field${errors.value ? ' invalid' : ''}`}>
          <label htmlFor={`ev-${item.id}-text`}>{T.evidenceText}</label>
          <textarea ref={valueRef} id={`ev-${item.id}-text`} className="inp" rows={4} maxLength={4000} value={text}
            placeholder={T.evidenceTextPlaceholder}
            aria-invalid={!!errors.value} aria-describedby={errors.value ? valueErrId : undefined}
            onChange={e => setText(e.target.value)} />
          {errors.value && <p id={valueErrId} className="field-error">{errors.value}</p>}
        </div>
      )}

      <div className={`field${errors.file ? ' invalid' : ''}`}>
        <label htmlFor={`ev-${item.id}-file`}>
          {T.evidenceFile} <small>{T.optional}</small>
        </label>
        {current && !file && (
          <p className="report-file">
            <span>{T.fileCurrent}: {current.fileName}</span>
            <button type="button" className="text-btn" disabled={busy} onClick={() => setCurrent(null)}>{T.fileRemove}</button>
          </p>
        )}
        <input ref={fileRef} id={`ev-${item.id}-file`} className="inp" type="file"
          accept={UPLOAD_EXTENSIONS.map(x => `.${x}`).join(',')}
          aria-invalid={!!errors.file} aria-describedby={`ev-${item.id}-file-hint${errors.file ? ` ${fileErrId}` : ''}`}
          disabled={busy} onChange={pickFile} />
        <small id={`ev-${item.id}-file-hint`} className="hint">{T.fileHint}</small>
        {errors.file && <p id={fileErrId} className="field-error">{errors.file}</p>}
      </div>

      <p className="report-notice">{T.fileNotice}</p>
      {formError && <p className="form-error" role="alert">{formError}</p>}
      <div className="form-btns">
        <button type="button" className="btn" onClick={onCancel}>{T.cancel}</button>
        <button type="submit" className="btn primary" disabled={busy}>{busy ? T.saving : T.save}</button>
      </div>
    </form>
  );
}
