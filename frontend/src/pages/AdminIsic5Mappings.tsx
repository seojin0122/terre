// 관리자 ISIC5 연계 파일(#128, API #107). 압력 대조표 · 공시 기준 · 종 정보 화면과 섞지 않는 전용 화면이다.
//   ① 파일을 고르고 검증(apply=false, DB 변경 없음) → 수 · 지문 · 오류 · 전체 후보 미리보기 → 취소 또는 적용(apply=true)
//   ② 현재 적용 중인 버전과 버전 이력. 이전 버전을 활성화한다
// "적용됨"은 서버가 applied=true 를 준 뒤 다시 받은 버전 이력으로만 보인다. 미리보기 · 실패한 요청은 이력을 화면이 먼저 바꾸지 않는다.
// 적용 · 활성화가 실패하면 서버에 반영됐을 수도 있어(응답만 잃은 경우) 이력을 다시 받는다. 다시 받기 전 · 실패하면 현재 상태를 단정하지 않는다.
// 복수 후보는 서버가 준 그대로 모두 보이고 화면에서 하나로 정하지 않는다(mappedCode=null).
// 요청 하나가 도는 동안에는 검증 · 적용 · 활성화 버튼을 모두 막는다(요청이 겹치지 않게).

import { useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import {
  ApiError,
  isic5MappingApi,
  type IndustryMapping,
  type IndustryMappingUpload,
  type IndustryMappingVersion,
} from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { applyOutcome, failureIsKnown, fileProblem, type FileProblem } from '../lib/isic5Mapping';
import { LoadError } from '../components/LoadError';
import { ISIC5_TEXT as T } from '../copy/isic5';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';
import '../styles/admin.css';

export type Busy = { kind: 'validate' } | { kind: 'apply' } | { kind: 'activate'; id: number } | null;
type Filter = 'ALL' | IndustryMapping['status'];
type Notice = { tone: 'ok' | 'error'; text: string };

const FILTERS: Filter[] = ['ALL', 'AUTO_MAPPED', 'REQUIRES_ACTIVITY_DETAIL', 'UNMAPPED'];
const PAGE = 100;
const APPLIED_TEXT = {
  new: T.appliedNew, sameActive: T.appliedSameActive, sameRestored: T.appliedSameRestored, applied: T.appliedUnknown,
};

const errMsg = (e: unknown, fallback: string) => (e instanceof ApiError ? `${fallback} ${e.message}` : fallback);
const when = (iso: string) => new Date(iso).toLocaleString('ko-KR');

const FILE_TEXT: Record<FileProblem, string> = { required: T.fileRequired, notXlsx: T.fileNotXlsx, tooBig: T.fileTooBig };

function checkFile(f: File | null): string | null {
  const problem = fileProblem(f);
  return problem ? FILE_TEXT[problem] : null;
}

export function AdminIsic5Mappings() {
  usePageTitle(T.title);
  const versions = useLoad('isic5-versions', isic5MappingApi.versions, T.historyError);
  const fileRef = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const [label, setLabel] = useState('');
  const [fileError, setFileError] = useState<string | null>(null);
  const [preview, setPreview] = useState<IndustryMappingUpload | null>(null);
  const [busy, setBusy] = useState<Busy>(null);
  const [notice, setNotice] = useState<Notice | null>(null);

  const resetFile = () => {
    setFile(null);
    setPreview(null);
    setFileError(null);
    if (fileRef.current) fileRef.current.value = '';
  };

  const pick = (e: ChangeEvent<HTMLInputElement>) => {
    const f = e.target.files?.[0] ?? null;
    setFile(f);
    setPreview(null);
    setNotice(null);
    setFileError(f ? checkFile(f) : null);
  };

  const validate = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;
    const bad = checkFile(file);
    if (bad || !file) {
      setFileError(bad);
      fileRef.current?.focus();
      return;
    }
    setBusy({ kind: 'validate' });
    setNotice(null);
    try {
      setPreview(await isic5MappingApi.upload(file, { label, apply: false }));
    } catch (err) {
      setNotice({ tone: 'error', text: errMsg(err, T.validateError) });
    }
    setBusy(null);
  };

  const apply = async () => {
    if (busy || !file || !preview?.valid) return;
    // 적용 전 이력. 같은 파일을 다시 적용했는지 가리는 데만 쓰고 화면의 적용 상태는 다시 받은 이력으로 그린다
    const before = versions.data;
    setBusy({ kind: 'apply' });
    setNotice(null);
    try {
      const res = await isic5MappingApi.upload(file, { label, apply: true });
      const out = applyOutcome(res, before);
      if (out.kind === 'rejected') {
        // 서버가 다시 검증해서 틀렸다(그 사이 업종 목록이 바뀐 경우 등). 새 오류를 보이고 적용은 막는다
        setPreview(res);
        setNotice({ tone: 'error', text: T.applyRejected });
      } else if (out.kind === 'notApplied') {
        setNotice({ tone: 'error', text: T.applyNotApplied });
      } else {
        // 같은 파일을 실수로 다시 적용하지 않게 고른 파일과 미리보기를 비운다
        resetFile();
        setNotice({ tone: 'ok', text: APPLIED_TEXT[out.kind](out.versionId) });
        versions.retry();
      }
    } catch (err) {
      setNotice({ tone: 'error', text: errMsg(err, failureIsKnown(err) ? T.applyError : T.applyUnknown) });
      versions.retry();
    }
    setBusy(null);
  };

  const activate = async (id: number) => {
    if (busy) return;
    setBusy({ kind: 'activate', id });
    setNotice(null);
    try {
      await isic5MappingApi.activate(id);
      setNotice({ tone: 'ok', text: T.activated(id) });
      versions.retry();
    } catch (err) {
      setNotice({ tone: 'error', text: errMsg(err, failureIsKnown(err) ? T.activateError : T.activateUnknown) });
      versions.retry();
    }
    setBusy(null);
  };

  const locked = !!busy || !!preview;

  return (
    <section className="page projects isic5">
      <h1 className="page-title">{T.title}</h1>
      <p className="page-desc">{T.desc}</p>

      {notice && (
        <p className={notice.tone === 'ok' ? 'projects-notice' : 'isic5-notice-error'} role={notice.tone === 'ok' ? 'status' : 'alert'}>
          {notice.text}
        </p>
      )}

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.uploadTitle}</h2>
        <form className="projects-form" onSubmit={validate} noValidate>
          <p className="hint">{T.uploadGuide}</p>
          <div className={`field${fileError ? ' invalid' : ''}`}>
            <label htmlFor="isic5-file">{T.file}</label>
            <input ref={fileRef} id="isic5-file" className="inp" type="file" disabled={locked}
              accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
              aria-invalid={!!fileError} aria-describedby={fileError ? 'isic5-file-err' : undefined} onChange={pick} />
            {fileError && <p id="isic5-file-err" className="field-error" role="alert">{fileError}</p>}
          </div>
          <div className="field">
            <label htmlFor="isic5-label">{T.label}</label>
            <input id="isic5-label" className="inp" maxLength={200} disabled={locked} placeholder={T.labelPlaceholder}
              value={label} onChange={e => setLabel(e.target.value)} />
          </div>
          {!preview && (
            <div className="form-btns">
              <button type="submit" className="btn primary" disabled={!!busy || !file || !!fileError}>
                {busy?.kind === 'validate' ? T.validating : T.validate}
              </button>
            </div>
          )}
        </form>

        {preview && (
          <Preview result={preview} fileName={file?.name ?? ''} busy={busy} onCancel={resetFile} onApply={apply} />
        )}
      </div>

      <Current versions={versions.data} error={versions.error} onRetry={versions.retry} />

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.historyTitle}</h2>
        {versions.loading ? (
          <p className="projects-empty">{T.historyLoading}</p>
        ) : versions.error ? (
          <LoadError message={versions.error} retryLabel={T.retry} onRetry={versions.retry} />
        ) : !versions.data?.length ? (
          <p className="projects-empty">{T.historyEmpty}</p>
        ) : (
          <History versions={versions.data} busy={busy} onActivate={activate} />
        )}
      </div>
    </section>
  );
}

export function Preview({ result, fileName, busy, onCancel, onApply }: {
  result: IndustryMappingUpload;
  fileName: string;
  busy: Busy;
  onCancel: () => void;
  onApply: () => void;
}) {
  const [filter, setFilter] = useState<Filter>('ALL');
  const [limit, setLimit] = useState(PAGE);
  const rows = filter === 'ALL' ? result.mappings : result.mappings.filter(m => m.status === filter);
  const count = (f: Filter) => (f === 'ALL' ? result.mappings.length : result.mappings.filter(m => m.status === f).length);

  return (
    <div className="isic5-preview">
      <p className={`isic5-badge ${result.valid ? 'preview' : 'invalid'}`}>{result.valid ? T.previewBadge : T.previewInvalidBadge}</p>

      <Counts v={result} />
      <dl className="isic5-meta">
        <dt>{T.fileName}</dt><dd>{fileName}</dd>
        <dt>{T.versionLabel}</dt><dd>{result.label}</dd>
        <dt>{T.fileSha256}</dt><dd className="isic5-sha">{result.fileSha256}</dd>
      </dl>
      <p className="hint">{T.previewNote}</p>

      {result.errors.length > 0 && (
        <div className="projects-rejected" role="alert">
          <p className="projects-rejected-h"><b>{T.errorsTitle(result.errors.length)}</b></p>
          {result.errors.length >= 100 && <p className="hint">{T.errorsCapped}</p>}
          <ul className="isic5-list">{result.errors.map((x, i) => <li key={i}>{x}</li>)}</ul>
        </div>
      )}
      {result.warnings.length > 0 && (
        <div className="isic5-warn">
          <p><b>{T.warningsTitle(result.warnings.length)}</b></p>
          <ul className="isic5-list">{result.warnings.map((x, i) => <li key={i}>{x}</li>)}</ul>
        </div>
      )}

      <p className="hint">{T.multiNote}</p>
      <div className="isic5-filters" role="group" aria-label={T.colStatus}>
        {FILTERS.map(f => (
          <button key={f} type="button" className={`btn${filter === f ? ' primary' : ''}`} aria-pressed={filter === f}
            onClick={() => { setFilter(f); setLimit(PAGE); }}>
            {f === 'ALL' ? T.filterAll : T.status[f]} {count(f).toLocaleString()}
          </button>
        ))}
      </div>
      {!rows.length ? (
        <p className="projects-empty">{T.filteredEmpty}</p>
      ) : (
        <>
          <div className="projects-scroll">
            <table className="projects-tbl compact">
              <thead>
                <tr>
                  <th scope="col">{T.colCode}</th>
                  <th scope="col">{T.colName}</th>
                  <th scope="col">{T.colStatus}</th>
                  <th scope="col">{T.colCandidates}</th>
                  <th scope="col">{T.colMapped}</th>
                </tr>
              </thead>
              <tbody>
                {rows.slice(0, limit).map(m => (
                  <tr key={m.code}>
                    <td className="num">{m.code}</td>
                    <td>{m.name}</td>
                    <td><span className={`isic5-status ${m.status}`}>{T.status[m.status]}</span></td>
                    <td>
                      {m.candidates.length ? (
                        <ul className="isic5-cands">
                          {m.candidates.map(c => <li key={c.code}><b>{c.code}</b> {c.title}</li>)}
                        </ul>
                      ) : <span className="muted">{T.noCandidates}</span>}
                    </td>
                    <td className="num">{m.mappedCode ?? <span className="muted">{T.mappedNone}</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="isic5-more">
            <span className="hint">{T.shown(Math.min(limit, rows.length), rows.length)}</span>
            {limit < rows.length && <button type="button" className="btn" onClick={() => setLimit(l => l + PAGE)}>{T.more}</button>}
          </div>
        </>
      )}

      <div className="form-btns">
        <button type="button" className="btn" disabled={!!busy} onClick={onCancel}>{T.cancel}</button>
        <button type="button" className="btn primary" disabled={!!busy || !result.valid} onClick={onApply}>
          {busy?.kind === 'apply' ? T.applying : T.apply}
        </button>
      </div>
    </div>
  );
}

function Counts({ v }: { v: Pick<IndustryMappingUpload, 'rowCount' | 'industryCount' | 'candidateCount' | 'autoMappedCount' | 'requiresActivityDetailCount'> }) {
  const items: [string, number][] = [
    [T.rowCount, v.rowCount],
    [T.industryCount, v.industryCount],
    [T.candidateCount, v.candidateCount],
    [T.autoMappedCount, v.autoMappedCount],
    [T.requiresActivityDetailCount, v.requiresActivityDetailCount],
  ];
  return (
    <dl className="isic5-counts">
      {items.map(([k, n]) => (
        <div key={k}><dt>{k}</dt><dd>{n.toLocaleString()}</dd></div>
      ))}
    </dl>
  );
}

function Sources({ sources }: { sources: Record<string, string> }) {
  const entries = Object.entries(sources);
  if (!entries.length) return <p className="hint">{T.sourcesNone}</p>;
  return (
    <dl className="isic5-meta">
      {entries.map(([k, v]) => (
        <div key={k} className="isic5-meta-row"><dt>{T.sourceName[k] ?? k}</dt><dd>{v}</dd></div>
      ))}
    </dl>
  );
}

/**
 * 현재 적용 중인 버전. 서버에서 받은 이력만 보고 그린다. 다시 받는 중이거나 받지 못했으면
 * 이전에 보던 버전을 적용 중으로 남기지 않고 확인 중 · 확인 필요로 보인다
 */
export function Current({ versions, error, onRetry }: {
  versions: IndustryMappingVersion[] | undefined;
  error?: string;
  onRetry: () => void;
}) {
  const active = versions?.find(v => v.active);
  return (
    <div className="projects-card isic5-card">
      <h2 className="isic5-h">{T.currentTitle}</h2>
      {error ? (
        <LoadError message={T.currentError} retryLabel={T.retry} onRetry={onRetry} />
      ) : !versions ? (
        <p className="projects-empty">{T.currentLoading}</p>
      ) : !active ? (
        <p className="projects-empty">{T.currentNone}</p>
      ) : (
        <>
          <p className="isic5-current-name"><b>#{active.id}</b> {active.label} <span className="isic5-badge active">{T.activeBadge}</span></p>
          <Counts v={active} />
          <dl className="isic5-meta">
            <dt>{T.fileName}</dt><dd>{active.fileName ?? T.mappedNone}</dd>
            <dt>{T.uploadedAt}</dt><dd>{when(active.uploadedAt)}</dd>
            <dt>{T.fileSha256}</dt><dd className="isic5-sha">{active.fileSha256}</dd>
          </dl>
          <h3 className="isic5-h3">{T.sources}</h3>
          <Sources sources={active.sources} />
        </>
      )}
    </div>
  );
}

export function History({ versions, busy, onActivate }: {
  versions: IndustryMappingVersion[];
  busy: Busy;
  onActivate: (id: number) => void;
}) {
  return (
    <div className="projects-scroll">
      <table className="projects-tbl">
        <thead>
          <tr>
            <th scope="col">{T.colVersion}</th>
            <th scope="col">{T.colUploadedAt}</th>
            <th scope="col" className="r">{T.colCounts}</th>
            <th scope="col">{T.colSha}</th>
            <th scope="col"><span className="sr-only">{T.activate}</span></th>
          </tr>
        </thead>
        <tbody>
          {versions.map(v => (
            <tr key={v.id}>
              <td>
                <b>#{v.id}</b> {v.label}
                {v.fileName && <div className="muted">{v.fileName}</div>}
                {/* 읽기 전용. 펼쳐도 요청을 보내지 않고 그 행의 sources 만 보인다(복원 불가 이력도 볼 수 있게) */}
                <details className="isic5-details">
                  <summary>{T.detailsFor(v.id)}</summary>
                  <dl className="isic5-meta">
                    <dt>{T.fileSha256}</dt><dd className="isic5-sha">{v.fileSha256}</dd>
                  </dl>
                  <Sources sources={v.sources} />
                </details>
              </td>
              <td className="num">{when(v.uploadedAt)}</td>
              <td className="num r">{T.counts(v.autoMappedCount, v.requiresActivityDetailCount)}</td>
              <td className="num isic5-sha-short" title={v.fileSha256}>{v.fileSha256.slice(0, 12)}…</td>
              <td className="r">
                {v.active ? (
                  <span className="isic5-badge active">{T.activeBadge}</span>
                ) : !v.canActivate ? (
                  <span className="muted" title={T.cannotActivateHint}>{T.cannotActivate}</span>
                ) : (
                  <button type="button" className="btn" disabled={!!busy} aria-label={T.activateFor(v.id)} onClick={() => onActivate(v.id)}>
                    {busy?.kind === 'activate' && busy.id === v.id ? T.activating : T.activate}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
