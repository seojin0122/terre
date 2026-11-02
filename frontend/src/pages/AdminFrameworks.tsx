// 관리자 공시 기준(#17, API #16). 대조표(/admin/tables) · ISIC5 연계 · 종 정보 화면과 섞지 않는 전용 화면이다.
//   ① 새 공시 기준 등록(코드 · 이름 · 판 · 정렬)  ② 등록된 목록과 행별 수정(코드는 바꿀 수 없다)
// 코드 중복 · 키 충돌(공백 · 밑줄 · 가운뎃점 · 대소문자만 다름)은 화면에서도 미리 알려 주지만 최종 판단은 서버가 한다.
// 목록은 서버에서 다시 받은 것만 그린다. 성공하면 다시 받고, 실패하면 화면이 먼저 바꾸지 않는다.
// 연결이 끊기거나 5xx 면 서버에 반영됐을 수도 있어(응답만 잃은 경우) 결과를 단정하지 않고 목록을 다시 받는다.
// 요청 하나가 도는 동안에는 등록 · 수정 · 저장 버튼을 모두 막는다(요청이 겹치지 않게).

import { useRef, useState, type FormEvent } from 'react';
import { adminFrameworkApi, ApiError, type AdminFramework } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { failureIsKnown } from '../lib/isic5Mapping';
import {
  EMPTY_FORM,
  formOf,
  formProblems,
  hasProblems,
  nextSort,
  registerBody,
  updateBody,
  type FormProblems,
  type FrameworkForm,
} from '../lib/frameworkAdmin';
import { LoadError } from '../components/LoadError';
import { FRAMEWORK_TEXT as T } from '../copy/frameworks';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';
import '../styles/admin.css';

export type Busy = { kind: 'register' } | { kind: 'update'; code: string } | null;
type Notice = { tone: 'ok' | 'error'; text: string };
/** 수정 중인 행. tried 는 저장을 한 번 눌렀는지(그 뒤로는 입력할 때마다 문제를 보인다) */
export type Editing = { code: string; form: FrameworkForm; tried: boolean };

const errMsg = (e: unknown, fallback: string) => (e instanceof ApiError ? `${fallback} ${e.message}` : fallback);

export function AdminFrameworks() {
  usePageTitle(T.title);
  const list = useLoad('admin-frameworks', adminFrameworkApi.list, T.listError);
  const [form, setForm] = useState<FrameworkForm>(EMPTY_FORM);
  const [tried, setTried] = useState(false);
  const [editing, setEditing] = useState<Editing | null>(null);
  const [busy, setBusy] = useState<Busy>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  // 같은 틱에 두 번 눌러도 요청이 하나만 가게 한다(busy 상태는 다음 렌더에야 보인다)
  const sending = useRef(false);

  const start = (next: Busy) => {
    sending.current = true;
    setBusy(next);
    setNotice(null);
  };
  const finish = () => {
    sending.current = false;
    setBusy(null);
  };

  const register = async (e: FormEvent) => {
    e.preventDefault();
    if (sending.current) return;
    setTried(true);
    if (hasProblems(formProblems(form, 'register', list.data))) return;
    const body = registerBody(form);
    start({ kind: 'register' });
    try {
      await adminFrameworkApi.register(body);
      setForm(EMPTY_FORM);
      setTried(false);
      setNotice({ tone: 'ok', text: T.registered(body.code) });
      list.retry();
    } catch (err) {
      const known = failureIsKnown(err);
      setNotice({ tone: 'error', text: errMsg(err, known ? T.registerError : T.registerUnknown) });
      if (!known) list.retry();
    }
    finish();
  };

  const save = async () => {
    if (sending.current || !editing) return;
    const { code } = editing;
    setEditing({ ...editing, tried: true });
    if (hasProblems(formProblems(editing.form, 'update', list.data))) return;
    start({ kind: 'update', code });
    try {
      await adminFrameworkApi.update(code, updateBody(editing.form));
      setEditing(null);
      setNotice({ tone: 'ok', text: T.updated(code) });
      list.retry();
    } catch (err) {
      // 실패하면 입력한 값은 그대로 두고 다시 저장할 수 있게 한다
      const known = failureIsKnown(err);
      setNotice({ tone: 'error', text: errMsg(err, known ? T.updateError : T.updateUnknown) });
      if (!known) list.retry();
    }
    finish();
  };

  const startEdit = (f: AdminFramework) => {
    if (sending.current) return;
    setEditing({ code: f.code, form: formOf(f), tried: false });
    setNotice(null);
  };

  return (
    <section className="page projects frameworks">
      <h1 className="page-title">{T.title}</h1>
      <p className="page-desc">{T.desc}</p>

      {notice && (
        <p className={notice.tone === 'ok' ? 'projects-notice' : 'isic5-notice-error'} role={notice.tone === 'ok' ? 'status' : 'alert'}>
          {notice.text}
        </p>
      )}

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.registerTitle}</h2>
        <RegisterForm form={form} problems={tried ? formProblems(form, 'register', list.data) : {}} busy={busy}
          next={nextSort(list.data)} onChange={setForm} onSubmit={register} />
      </div>

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.listTitle}</h2>
        <FrameworkList loading={list.loading} error={list.error} items={list.data} editing={editing} busy={busy}
          onRetry={list.retry} onEdit={startEdit} onEditChange={f => editing && setEditing({ ...editing, form: f })}
          onSave={save} onCancel={() => setEditing(null)} />
      </div>
    </section>
  );
}

export function RegisterForm({ form, problems, busy, next, onChange, onSubmit }: {
  form: FrameworkForm;
  problems: FormProblems;
  busy: Busy;
  next: number | null;
  onChange: (form: FrameworkForm) => void;
  onSubmit: (e: FormEvent) => void;
}) {
  const set = (k: keyof FrameworkForm) => (v: string) => onChange({ ...form, [k]: v });
  return (
    <form className="projects-form" onSubmit={onSubmit} noValidate>
      <p className="hint">{T.registerGuide}</p>
      <div className="fw-fields">
        <Field id="fw-code" field="code" label={T.code} value={form.code} problem={problems.code}
          placeholder={T.codePlaceholder} disabled={!!busy} onChange={set('code')} />
        <Field id="fw-name" field="name" label={T.name} value={form.name} problem={problems.name}
          placeholder={T.namePlaceholder} disabled={!!busy} onChange={set('name')} />
        <Field id="fw-version" field="version" label={T.version} value={form.version} problem={problems.version}
          placeholder={T.versionPlaceholder} disabled={!!busy} onChange={set('version')} />
        <Field id="fw-sort" field="sort" label={T.sort} value={form.sort} problem={problems.sort} numeric
          placeholder={T.sortPlaceholder(next)} hint={T.sortHint} disabled={!!busy} onChange={set('sort')} />
      </div>
      <div className="form-btns">
        <button type="submit" className="btn primary" disabled={!!busy}>
          {busy?.kind === 'register' ? T.registering : T.register}
        </button>
      </div>
    </form>
  );
}

function Field({ id, field, label, value, problem, numeric, placeholder, hint, disabled, onChange }: {
  id: string;
  field: keyof FrameworkForm;
  label: string;
  value: string;
  problem?: FormProblems[keyof FrameworkForm];
  numeric?: boolean;
  placeholder?: string;
  hint?: string;
  disabled: boolean;
  onChange: (v: string) => void;
}) {
  const errId = `${id}-err`;
  return (
    <div className={`field${problem ? ' invalid' : ''}`}>
      <label htmlFor={id}>{label}</label>
      {/* 길이는 maxLength 로 자르지 않고 formProblems 문구로 알린다(앞뒤 공백은 보낼 때 자르므로 길이에 넣지 않는다) */}
      <input id={id} className="inp" value={value} disabled={disabled} placeholder={placeholder}
        inputMode={numeric ? 'numeric' : undefined}
        aria-invalid={!!problem} aria-describedby={problem ? errId : undefined}
        onChange={e => onChange(e.target.value)} />
      {hint && !problem && <p className="hint">{hint}</p>}
      {problem && <p id={errId} className="field-error" role="alert">{T.problem(field, problem)}</p>}
    </div>
  );
}

export function FrameworkList({ loading, error, items, editing, busy, onRetry, onEdit, onEditChange, onSave, onCancel }: {
  loading: boolean;
  error?: string;
  items: AdminFramework[] | undefined;
  editing: Editing | null;
  busy: Busy;
  onRetry: () => void;
  onEdit: (f: AdminFramework) => void;
  onEditChange: (form: FrameworkForm) => void;
  onSave: () => void;
  onCancel: () => void;
}) {
  if (loading) return <p className="projects-empty">{T.listLoading}</p>;
  if (error || !items) return <LoadError message={error ?? T.listError} retryLabel={T.retry} onRetry={onRetry} />;
  if (!items.length) return <p className="projects-empty">{T.listEmpty}</p>;
  const noSort = items.some(f => f.sort == null);
  return (
    <>
      {noSort && <p className="hint">{T.listNoSort}</p>}
      <div className="projects-scroll">
        <table className="projects-tbl fw-tbl">
          <thead>
            <tr>
              <th scope="col">{T.colCode}</th>
              <th scope="col">{T.colName}</th>
              <th scope="col">{T.colVersion}</th>
              <th scope="col" className="r">{T.colSort}</th>
              <th scope="col"><span className="sr-only">{T.edit}</span></th>
            </tr>
          </thead>
          <tbody>
            {items.map(f =>
              editing?.code === f.code ? (
                <EditRow key={f.code} editing={editing} items={items} busy={busy}
                  onChange={onEditChange} onSave={onSave} onCancel={onCancel} />
              ) : (
                <tr key={f.code}>
                  <td className="num">{f.code}</td>
                  <td>{f.name}</td>
                  <td>{f.version ?? <span className="muted">{T.none}</span>}</td>
                  <td className="num r">{f.sort ?? <span className="muted">{T.none}</span>}</td>
                  <td className="r">
                    <button type="button" className="btn" disabled={!!busy} aria-label={T.editFor(f.code)} onClick={() => onEdit(f)}>
                      {T.edit}
                    </button>
                  </td>
                </tr>
              ),
            )}
          </tbody>
        </table>
      </div>
    </>
  );
}

function EditRow({ editing, items, busy, onChange, onSave, onCancel }: {
  editing: Editing;
  items: AdminFramework[];
  busy: Busy;
  onChange: (form: FrameworkForm) => void;
  onSave: () => void;
  onCancel: () => void;
}) {
  const { code, form } = editing;
  const problems = editing.tried ? formProblems(form, 'update', items) : {};
  const saving = busy?.kind === 'update' && busy.code === code;
  const cell = (k: 'name' | 'version' | 'sort', label: string) => {
    const id = `fw-edit-${k}`;
    const p = problems[k];
    return (
      <td>
        <input id={id} className="inp" value={form[k]} disabled={!!busy} aria-label={`${code} ${label}`}
          inputMode={k === 'sort' ? 'numeric' : undefined}
          aria-invalid={!!p} aria-describedby={p ? `${id}-err` : undefined}
          onChange={e => onChange({ ...form, [k]: e.target.value })}
          onKeyDown={e => { if (e.key === 'Enter') onSave(); if (e.key === 'Escape' && !busy) onCancel(); }} />
        {p && <p id={`${id}-err`} className="field-error" role="alert">{T.problem(k, p)}</p>}
      </td>
    );
  };
  return (
    <tr className="fw-editing">
      <td className="num">
        {code}
        <div className="muted">{T.editingCaption}</div>
      </td>
      {cell('name', T.name)}
      {cell('version', T.version)}
      {cell('sort', T.sort)}
      <td className="r fw-actions">
        <button type="button" className="btn" disabled={!!busy} onClick={onCancel}>{T.cancel}</button>
        <button type="button" className="btn primary" disabled={!!busy} onClick={onSave}>
          {saving ? T.saving : T.save}
        </button>
      </td>
    </tr>
  );
}
