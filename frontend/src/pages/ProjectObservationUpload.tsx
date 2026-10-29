// 종 관측 기록 올리기 창(#67, 기능명세 F-26): 프로젝트 하나에 CSV(종명 · 위도 · 경도 · 관측일)를 올린다.
// 한 행이라도 틀리면 서버가 아무것도 저장하지 않는다. 그때는 "저장되지 않았습니다"와 틀린 행 번호 · 이유를 표로 보인다.
// 행 수 상한 · 형식은 화면이 미리 세어 막지 않고 서버 판정에 맡긴다(따옴표 안 줄바꿈처럼 줄 수로는 행 수를 셀 수 없어서).
// 보호등급 · 좌표 판정도 서버가 하고 화면은 계산하지 않는다.
// 올리는 동안에는 다시 올리기 · 닫기를 막는다(요청이 겹치지 않게). 성공하면 onUploaded 로 목록 · 상세를 다시 받게 하고 결과는 창에 남긴다.

import { useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { Modal } from '../components/Modal';
import { ApiError, projectApi, type ObservationUploadRejected, type ObservationUploadSaved, type Project } from '../lib/api';
import { PROJECTS_TEXT as T } from '../copy/projects';

type Result =
  | { kind: 'saved'; detail: ObservationUploadSaved }
  | { kind: 'rejected'; detail: ObservationUploadRejected };

/** 서버가 준 틀린 행 응답인지(OBSERVATION_UPLOAD 의 가정. 모양이 다르면 일반 오류로 보인다) */
function isRejected(data: unknown): data is ObservationUploadRejected {
  const d = data as Partial<ObservationUploadRejected> | null;
  return !!d && d.saved === false && Array.isArray(d.errors) && typeof d.errorCount === 'number';
}

export function ObservationUploadModal({ project, onClose, onUploaded }: {
  project: Project;
  onClose: () => void;
  onUploaded: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const close = () => {
    if (!busy) onClose();
  };
  return (
    <Modal title={T.uploadFor(project.orgName, project.regionName)} className="projects-modal" onClose={close}>
      <UploadForm project={project} busy={busy} setBusy={setBusy} onClose={close} onUploaded={onUploaded} />
    </Modal>
  );
}

function UploadForm({ project, busy, setBusy, onClose, onUploaded }: {
  project: Project;
  busy: boolean;
  setBusy: (busy: boolean) => void;
  onClose: () => void;
  onUploaded: () => void;
}) {
  const fileRef = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [result, setResult] = useState<Result | null>(null);

  const pick = (e: ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files?.[0] ?? null;
    setFile(f);
    setResult(null);
    setFormError(null);
    setFileError(f && !f.name.toLowerCase().endsWith('.csv') ? T.fileNotCsv : null);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;
    if (!file || fileError) {
      setFileError(fileError ?? T.fileRequired);
      fileRef.current?.focus();
      return;
    }
    setBusy(true);
    setFormError(null);
    setResult(null);
    try {
      const saved = await projectApi.uploadObservations(project.id, file);
      setResult({ kind: 'saved', detail: saved });
      // 같은 파일을 실수로 다시 올리지 않게 고른 파일을 비운다
      setFile(null);
      if (fileRef.current) fileRef.current.value = '';
      onUploaded();
    } catch (err) {
      if (err instanceof ApiError && isRejected(err.data)) setResult({ kind: 'rejected', detail: err.data });
      else setFormError(err instanceof ApiError ? err.message : T.uploadError);
    }
    setBusy(false);
  };

  const rejected = result?.kind === 'rejected' ? result.detail : null;

  return (
    <form className="projects-form" onSubmit={submit} noValidate>
      <div className="projects-guide">
        <p>{T.uploadGuide}</p>
        <p>{T.uploadLimit}</p>
        <p className="hint">{T.uploadServerNote}</p>
      </div>

      <div className={`field${fileError ? ' invalid' : ''}`}>
        <label htmlFor="obs-file">{T.file}</label>
        <input ref={fileRef} id="obs-file" className="inp" type="file" accept=".csv,text/csv" disabled={busy}
          aria-invalid={!!fileError} aria-describedby={fileError ? 'obs-file-err' : undefined} onChange={pick} />
        {fileError && <p id="obs-file-err" className="field-error" role="alert">{fileError}</p>}
      </div>

      {formError && <p className="form-error" role="alert">{formError}</p>}

      {result?.kind === 'saved' && (
        <div className="projects-saved" role="status">
          <p>{T.saved(result.detail.rows)}</p>
          <p className="projects-saved-sub">{T.savedDetail(result.detail)}</p>
        </div>
      )}

      {rejected && (
        <div className="projects-rejected" role="alert">
          <p className="projects-rejected-h"><b>{T.notSaved}</b> {T.notSavedDesc(rejected.errorCount)}</p>
          {rejected.errorCount > rejected.errors.length && <p className="hint">{T.errorsShown(rejected.errors.length)}</p>}
          {rejected.errors.length > 0 && (
            <div className="projects-errors">
              <table className="projects-tbl compact">
                <thead>
                  <tr>
                    <th scope="col" className="r">{T.colRow}</th>
                    <th scope="col">{T.colReason}</th>
                  </tr>
                </thead>
                <tbody>
                  {rejected.errors.map(x => (
                    <tr key={`${x.row}-${x.reason}`}>
                      <td className="num r">{x.row.toLocaleString()}</td>
                      <td>{x.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      <div className="form-btns">
        <button type="button" className="btn" disabled={busy} onClick={onClose}>{T.close}</button>
        <button type="submit" className="btn primary" disabled={busy || !file || !!fileError}>{busy ? T.sending : T.send}</button>
      </div>
    </form>
  );
}
