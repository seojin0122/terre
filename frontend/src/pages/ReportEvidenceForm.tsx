// 근거 입력 창: 입력 방식이 file이면 파일로 제출하고, text·number의 첨부는 선택이다.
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
  uploadMaxBytes,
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
  const pendingRef = useRef(false);
  // 취소·×·Esc 모두 같은 잠금을 확인한다. 렌더 전 연속 제출도 이 ref로 막는다.
  const requestClose = () => { if (!pendingRef.current) onClose(); };
  return (
    <Modal title={T.evidenceTitle} className="report-modal" onClose={requestClose}>
      <EvidenceForm item={item} scope={scope} pendingRef={pendingRef} onCancel={requestClose} onSaved={onSaved} />
    </Modal>
  );
}

type FieldErrors = { value?: string; file?: string };
/** 쉼표를 뺀 숫자 글: 부호 · 소수점만 */
const NUMBER_RE = /^[-+]?(\d+(\.\d*)?|\.\d+)$/;

/** 예전 숫자·단위 문자열도 수정 창에서 유지한다. 읽을 수 없는 값은 빈칸으로 지우지 않고 검사를 받는다. */
function numericDraft(valueNum: number | null | undefined, unit: string | null | undefined, legacy: string | null | undefined) {
  const match = /^\s*([-+]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)\s*([^\d\s.,].*)?\s*$/.exec(legacy ?? '');
  // 서버 valueText는 BigDecimal로 만든 원문이다. JSON의 valueNum에서 자릿수가 줄어도 원문을 우선한다.
  if (match) return { number: match[1].replaceAll(',', ''), unit: match[2]?.trim() ?? unit ?? '' };
  return { number: valueNum != null ? String(valueNum) : legacy ?? '', unit: unit ?? '' };
}

/** JSON 숫자로 보내면서 자릿수를 잃지 않는지 확인한다. DB 계약은 정수14자리·소수4자리다. */
function numberProblem(text: string): string | null {
  if (!NUMBER_RE.test(text)) return T.numberInvalid;
  const unsigned = text.replace(/^[-+]/, '');
  const [integer, fraction = ''] = unsigned.split('.');
  if (integer.replace(/^0+/, '').length > 14 || fraction.length > 4) return T.numberRange;
  const value = Number(text);
  if (!Number.isFinite(value)) return T.numberRange;
  const normalized = (raw: string) => {
    const negative = raw.startsWith('-');
    const [whole, decimal = ''] = raw.replace(/^[-+]/, '').split('.');
    const digits = `${whole.replace(/^0+/, '') || '0'}${decimal.replace(/0+$/, '') ? `.${decimal.replace(/0+$/, '')}` : ''}`;
    return negative && digits !== '0' ? `-${digits}` : digits;
  };
  return normalized(text) === normalized(String(value)) ? null : T.numberPrecision;
}

/** 파일 형식 · 크기를 먼저 본다. 괜찮으면 null */
function fileProblem(f: File): string | null {
  const ext = f.name.split('.').pop()?.toLowerCase() ?? '';
  if (!UPLOAD_EXTENSIONS.includes(ext)) return T.fileType;
  if (f.size <= 0) return T.fileEmpty;
  if (f.size > uploadMaxBytes(f.name)) return T.fileSize;
  return null;
}

function EvidenceForm({ item, scope, pendingRef, onCancel, onSaved }: {
  item: ReportItem;
  scope: ReportScope;
  pendingRef: { current: boolean };
  onCancel: () => void;
  onSaved: () => void;
}) {
  const ev = item.evidence;
  // 숫자 근거항목은 숫자 + 단위, 그 밖에는 글 칸 하나
  const numeric = item.inputType === 'number';
  const fileRequired = item.inputType === 'file';
  const hasExisting = ev?.sourceKind === 'MANUAL';
  const originalNumber = numericDraft(ev?.valueNum, ev?.unit, ev?.valueText);
  // 기존 값을 채워 둔다. 숫자는 받은 자릿수 그대로
  const [text, setText] = useState(ev?.valueText ?? '');
  const [num, setNum] = useState(originalNumber.number);
  const [unit, setUnit] = useState(originalNumber.unit);
  /** 이미 붙어 있는 파일. 빼면 null */
  const [current, setCurrent] = useState(ev?.uploadId != null ? { id: ev.uploadId, fileName: ev.fileName ?? T.attachedFile } : null);
  const originalFile = ev?.uploadId != null ? { id: ev.uploadId, fileName: ev.fileName ?? T.attachedFile } : null;
  // 근거 전체 삭제는 빈 칸을 추측하지 않고 명시적으로 선택한다. 취소하면 작성 중 값까지 그대로 돌아온다.
  const [clearing, setClearing] = useState(false);
  /** 새로 고른 파일 */
  const [file, setFile] = useState<File | null>(null);
  /** 이미 올린 파일과 받은 번호. 고른 파일이 바로 그 파일일 때만 다시 쓴다(늦게 온 이전 파일의 응답을 새 파일에 쓰지 않게) */
  const [uploaded, setUploaded] = useState<{ file: File; res: UploadedFile } | null>(null);
  const [errors, setErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const valueRef = useRef<HTMLInputElement & HTMLTextAreaElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);

  const edit = (change: () => void) => { if (!pendingRef.current && !clearing) change(); };

  const pickFile = (e: ChangeEvent<HTMLInputElement>) => {
    if (pendingRef.current || clearing) return;
    const f = e.target.files?.[0] ?? null;
    // 파일 선택 창을 취소해도 이미 선택한 새 파일이나 기존 첨부를 잃지 않는다.
    if (!f) return;
    if (f && fileProblem(f)) {
      setErrors(er => ({ ...er, file: fileProblem(f)! }));
      e.target.value = '';
      return;
    }
    setErrors(er => ({ ...er, file: undefined }));
    setFile(f);
    if (uploaded?.file !== f) setUploaded(null);
  };

  const cancelNewFile = () => edit(() => {
    setFile(null); setUploaded(null); setErrors(er => ({ ...er, file: undefined }));
    if (fileRef.current) fileRef.current.value = '';
  });

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (pendingRef.current) return;
    const numText = num.trim().replace(/,/g, '');
    // 보통 숫자만 받는다(0x10 · 1e5 같은 표기는 다른 값으로 읽혀서 막는다)
    const numericError = numeric && numText ? numberProblem(numText) : null;
    const valueNum = numeric && numText && !numericError ? Number(numText) : null;
    const hasValue = numeric ? !!numText : !!text.trim();
    const next: FieldErrors = {};
    if (!clearing) {
      if (numericError) next.value = numericError;
      else if (numeric && !hasValue) next.value = hasExisting ? T.evidenceClearRequired : T.evidenceNumberRequired;
      else if (!hasValue && !file && !current) next.value = hasExisting ? T.evidenceClearRequired : T.evidenceEmpty;
      if (fileRequired && !file && !current) next.file = T.evidenceFileRequired;
      if (file && fileProblem(file)) next.file = fileProblem(file)!;
    }
    setErrors(next);
    if (next.value) return valueRef.current?.focus();
    if (next.file) return fileRef.current?.focus();

    pendingRef.current = true;
    setBusy(true);
    setFormError(null);
    try {
      let uploadId = clearing ? null : current?.id ?? null;
      if (!clearing && file) {
        const up = uploaded?.file === file ? uploaded.res : await uploadApi.upload(file);
        if (!Number.isSafeInteger(up?.id) || up.id <= 0) throw new Error('첨부 파일 번호를 받지 못했습니다.');
        setUploaded({ file, res: up });
        uploadId = up.id;
      }
      await reportApi.saveEvidence(item.id, {
        valueText: clearing || numeric ? null : text.trim() || null,
        valueNum: clearing ? null : valueNum,
        unit: !clearing && valueNum != null ? unit.trim() || null : null,
        uploadId,
      }, scope);
      onSaved();
    } catch (err) {
      setFormError(err instanceof ApiError ? err.message : T.saveError);
    } finally {
      pendingRef.current = false;
      setBusy(false);
    }
  };

  const valueErrId = `ev-${item.id}-value-err`;
  const fileErrId = `ev-${item.id}-file-err`;
  return (
    <form className="report-form" onSubmit={submit} noValidate>
      <p className="report-form-item">
        <b>{item.name}</b> <small>{item.code}</small>
        {scope.site != null && <small>사업장: {item.sites?.find(site => site.siteId === scope.site)?.siteName ?? '선택한 사업장'}</small>}
      </p>
      <div className="report-guide">
        <b>{T.evidenceGuide}</b>
        <p>{item.requiredData ?? T.noGuide}</p>
      </div>

      {hasExisting && <div className="report-file">
        <button type="button" className="text-btn" disabled={busy} onClick={() => {
          if (pendingRef.current) return;
          setClearing(value => !value); setErrors({}); setFormError(null);
        }}>{clearing ? T.evidenceClearCancel : T.evidenceClear}</button>
        {clearing && <span role="status">{T.evidenceClearPending}</span>}
      </div>}

      <fieldset className="report-fields" disabled={busy || clearing}>

      {numeric ? (
        <div className={`field${errors.value ? ' invalid' : ''}`}>
          <label htmlFor={`ev-${item.id}-num`}>{T.evidenceNumber}</label>
          <div className="report-num">
            <input ref={valueRef} id={`ev-${item.id}-num`} className="inp" inputMode="decimal" value={num}
              aria-invalid={!!errors.value} aria-describedby={errors.value ? valueErrId : undefined}
              onChange={e => edit(() => setNum(e.target.value))} />
            <input id={`ev-${item.id}-unit`} className="inp" aria-label={T.evidenceUnit} value={unit} maxLength={30}
              placeholder={T.evidenceUnitPlaceholder} onChange={e => edit(() => setUnit(e.target.value))} />
          </div>
          {errors.value && <p id={valueErrId} className="field-error">{errors.value}</p>}
        </div>
      ) : (
        <div className={`field${errors.value ? ' invalid' : ''}`}>
          <label htmlFor={`ev-${item.id}-text`}>{fileRequired ? T.evidenceFileDescription : T.evidenceText}</label>
          <textarea ref={valueRef} id={`ev-${item.id}-text`} className="inp" rows={4} maxLength={4000} value={text}
            placeholder={T.evidenceTextPlaceholder}
            aria-invalid={!!errors.value} aria-describedby={errors.value ? valueErrId : undefined}
            onChange={e => edit(() => setText(e.target.value))} />
          {errors.value && <p id={valueErrId} className="field-error">{errors.value}</p>}
        </div>
      )}

      <div className={`field${errors.file ? ' invalid' : ''}`}>
        <label htmlFor={`ev-${item.id}-file`}>
          {T.evidenceFile} <small>{fileRequired ? T.evidenceFileRequiredLabel : T.optional}</small>
        </label>
        {current && !file && (
          <p className="report-file">
            <span>{T.fileCurrent}: {current.fileName}</span>
            <button type="button" className="text-btn" disabled={busy} onClick={() => edit(() => setCurrent(null))}>{T.fileRemove}</button>
          </p>
        )}
        {!current && originalFile && <p className="report-file">
          <span>{T.fileRemovePending}</span>
          <button type="button" className="text-btn" disabled={busy} onClick={() => edit(() => setCurrent(originalFile))}>{T.fileRemoveCancel}</button>
        </p>}
        {file && <p className="report-file">
          <span>{T.fileSelected}: {file.name}</span>
          <button type="button" className="text-btn" disabled={busy} onClick={cancelNewFile}>{T.fileSelectionCancel}</button>
        </p>}
        <input ref={fileRef} id={`ev-${item.id}-file`} className="inp" type="file"
          accept={UPLOAD_EXTENSIONS.map(x => `.${x}`).join(',')}
          aria-invalid={!!errors.file} aria-describedby={`ev-${item.id}-file-hint${errors.file ? ` ${fileErrId}` : ''}`}
          disabled={busy} onChange={pickFile} />
        <small id={`ev-${item.id}-file-hint`} className="hint">{T.fileHint}</small>
        {errors.file && <p id={fileErrId} className="field-error">{errors.file}</p>}
      </div>
      </fieldset>

      <p className="report-notice">{T.fileNotice}</p>
      {formError && <p className="form-error" role="alert">{formError}</p>}
      <div className="form-btns">
        <button type="button" className="btn" disabled={busy} onClick={onCancel}>{T.cancel}</button>
        <button type="submit" className="btn primary" disabled={busy}>{busy ? T.saving : T.save}</button>
      </div>
    </form>
  );
}
