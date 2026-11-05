// 못 채운 이유 적기 창(#82, 화면명세서 S-18): 종류 하나를 고르고 그 종류의 필수 칸을 채운다.
//   해당 없음: 사유 / 측정 불가: 사유 · 개선 계획 / 추정값: 추정값 · 산출 방법 · 가정(Potential)
// 고른 종류의 칸이 비어 있으면(공백만 있어도) 저장하지 않고 빈 칸을 알려 준다. 숨겨진 칸 값은 보내지 않는다(null).
// 설명 완료 여부는 서버가 판정해 돌려준 값으로만 보인다.

import { useState, type FormEvent } from 'react';
import { Modal } from '../components/Modal';
import { ApiError, reportApi, type ExplanationKind, type ExplanationInput, type ReportItem, type ReportScope } from '../lib/api';
import { EXPLANATION_FIELDS, EXPLANATION_KIND_DESC, EXPLANATION_KIND_NAME, REPORT_TEXT as T } from '../copy/report';

type Field = keyof typeof EXPLANATION_FIELDS;

/** 종류별 필수 칸(보이는 칸). 이 순서대로 그린다 */
const KIND_FIELDS: Record<ExplanationKind, Field[]> = {
  NOT_MATERIAL: ['reason'],
  NOT_MEASURABLE: ['reason', 'plan'],
  ESTIMATE: ['estimateValue', 'method', 'assumption'],
};
const KINDS = Object.keys(KIND_FIELDS) as ExplanationKind[];
/** 칸마다 최대 글자 수. 추정값은 DB estimate_value VARCHAR(200) */
const MAX_LEN: Record<Field, number> = { reason: 2000, plan: 2000, estimateValue: 200, method: 2000, assumption: 2000 };

/** 못 채운 이유 대화상자. 저장에 성공하면 onSaved, 실패하면 열어 둔 채 입력값을 지킨다 */
export function ExplanationModal({ item, scope, onClose, onSaved }: {
  item: ReportItem;
  scope: ReportScope;
  onClose: () => void;
  onSaved: () => void;
}) {
  return (
    <Modal title={T.explainTitle} className="report-modal" onClose={onClose}>
      <ExplanationForm item={item} scope={scope} onCancel={onClose} onSaved={onSaved} />
    </Modal>
  );
}

function ExplanationForm({ item, scope, onCancel, onSaved }: {
  item: ReportItem;
  scope: ReportScope;
  onCancel: () => void;
  onSaved: () => void;
}) {
  const x = item.explanation;
  const [kind, setKind] = useState<ExplanationKind | null>(x?.kind ?? null);
  // 종류를 바꿔도 적던 값은 남겨 둔다(보내는 것은 고른 종류의 칸만)
  const [values, setValues] = useState<Record<Field, string>>({
    reason: x?.reason ?? '',
    plan: x?.plan ?? '',
    estimateValue: x?.estimateValue ?? '',
    method: x?.method ?? '',
    assumption: x?.assumption ?? '',
  });
  const [errors, setErrors] = useState<Partial<Record<Field | 'kind', string>>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const idOf = (f: Field | 'kind') => `ex-${item.id}-${f}`;

  const pickKind = (k: ExplanationKind) => {
    setKind(k);
    setErrors({});
    setFormError(null);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;
    if (!kind) {
      setErrors({ kind: T.kindRequired });
      document.getElementById(`${idOf('kind')}-${KINDS[0]}`)?.focus();
      return;
    }
    const empty = KIND_FIELDS[kind].filter(f => !values[f].trim());
    if (empty.length) {
      setErrors(Object.fromEntries(empty.map(f => [f, EXPLANATION_FIELDS[f].required])));
      setFormError(T.emptyFields(empty.map(f => EXPLANATION_FIELDS[f].label)));
      document.getElementById(idOf(empty[0]))?.focus();
      return;
    }
    const shown = new Set(KIND_FIELDS[kind]);
    const pick = (f: Field) => (shown.has(f) ? values[f].trim() : null);
    const body: ExplanationInput = {
      kind,
      reason: pick('reason'),
      plan: pick('plan'),
      estimateValue: pick('estimateValue'),
      method: pick('method'),
      assumption: pick('assumption'),
    };
    setErrors({});
    setBusy(true);
    setFormError(null);
    try {
      await reportApi.saveExplanation(item.id, body, scope);
      onSaved();
    } catch (err) {
      setFormError(err instanceof ApiError ? err.message : T.saveError);
      setBusy(false);
    }
  };

  return (
    <form className="report-form" onSubmit={submit} noValidate>
      <p className="report-form-item">
        <b>{item.name}</b> <small>{item.code}</small>
        {scope.site != null && <small>사업장: {item.sites?.find(site => site.siteId === scope.site)?.siteName ?? '선택한 사업장'}</small>}
      </p>

      <fieldset className={`report-kinds${errors.kind ? ' invalid' : ''}`}
        aria-describedby={errors.kind ? `${idOf('kind')}-err` : undefined}>
        <legend>{T.explainKind}</legend>
        {KINDS.map(k => (
          <label key={k} className={kind === k ? 'on' : undefined}>
            <input type="radio" id={`${idOf('kind')}-${k}`} name={idOf('kind')} value={k} checked={kind === k}
              onChange={() => pickKind(k)} />
            <span>
              <b>{EXPLANATION_KIND_NAME[k]}</b>
              <small>{EXPLANATION_KIND_DESC[k]}</small>
            </span>
          </label>
        ))}
        {errors.kind && <p id={`${idOf('kind')}-err`} className="field-error">{errors.kind}</p>}
      </fieldset>

      {kind && KIND_FIELDS[kind].map(f => {
        const meta = EXPLANATION_FIELDS[f];
        const err = errors[f];
        const errId = `${idOf(f)}-err`;
        const props = {
          id: idOf(f),
          className: 'inp',
          value: values[f],
          maxLength: MAX_LEN[f],
          placeholder: meta.placeholder,
          'aria-invalid': !!err,
          'aria-describedby': err ? errId : undefined,
          onChange: (ev: { target: { value: string } }) => {
            const v = ev.target.value;
            setValues(prev => ({ ...prev, [f]: v }));
          },
        };
        return (
          <div key={f} className={`field${err ? ' invalid' : ''}`}>
            <label htmlFor={idOf(f)}>{meta.label}</label>
            {f === 'estimateValue' ? <input {...props} /> : <textarea rows={3} {...props} />}
            {err && <p id={errId} className="field-error">{err}</p>}
          </div>
        );
      })}

      {kind === 'ESTIMATE' && <p className="report-notice">{T.estimateNotice}</p>}
      <p className="report-meta">{T.explainNotice}</p>
      {formError && <p className="form-error" role="alert">{formError}</p>}
      <div className="form-btns">
        <button type="button" className="btn" onClick={onCancel}>{T.cancel}</button>
        <button type="submit" className="btn primary" disabled={busy}>{busy ? T.saving : T.save}</button>
      </div>
    </form>
  );
}
