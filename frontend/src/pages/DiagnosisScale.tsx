import { DIAGNOSIS_TEXT as T } from '../copy/diagnosis';
import { cancelScaleChange, changeScaleUnit, deleteLegacyScale, editScale, replaceLegacyScale, scaleSquareMetres, type ScaleDraft } from '../lib/activityScale';

export function DiagnosisScale({ value, onChange, disabled }: {
  value: ScaleDraft;
  onChange: (value: ScaleDraft) => void;
  disabled: boolean;
}) {
  const keeping = value.legacy && !value.replacing && !value.deleting;
  const m2 = scaleSquareMetres(value);
  return (
    <div className="field dg-scale">
      <label htmlFor="dg-scale">{T.scale} <small>선택</small></label>
      {value.legacy && (
        <div className="notebox warn">
          <p className="dg-scale-legacy">{T.scaleLegacy}: <b>{value.original}</b></p>
          <p role={value.deleting ? 'status' : undefined}>{value.deleting ? T.scaleDeletePending : T.scaleLegacyHint}</p>
          <div className="dg-scale-actions">
            <button type="button" className="mini" disabled={disabled} onClick={() => onChange(keeping ? replaceLegacyScale(value) : cancelScaleChange(value))}>
              {value.deleting ? T.scaleDeleteCancel : keeping ? T.scaleReplace : T.scaleKeep}
            </button>
            {!value.deleting && <button type="button" className="mini" disabled={disabled} onClick={() => onChange(deleteLegacyScale(value))}>
              {T.scaleDelete}
            </button>}
          </div>
        </div>
      )}
      <div className="dg-scale-input">
        <input id="dg-scale" className="inp" inputMode="decimal" maxLength={200}
          value={value.text} placeholder={T.scalePh} disabled={disabled || keeping || value.deleting}
          aria-invalid={!!value.error} aria-describedby={`dg-scale-hint${value.error ? ' dg-scale-error' : ''}`}
          onChange={e => onChange(editScale(value, e.target.value))} />
        <select className="inp" aria-label={T.scaleUnit} value={value.unit} disabled={disabled || keeping || value.deleting || (!!value.error && value.error !== 'replacementRequired')}
          onChange={e => onChange(changeScaleUnit(value, e.target.value === 'pyeong' ? 'pyeong' : 'm2'))}>
          <option value="m2">㎡</option>
          <option value="pyeong">평</option>
        </select>
      </div>
      <small id="dg-scale-hint" className="hint">{T.scaleHint}</small>
      {!keeping && !value.error && m2 != null && <small className="hint" aria-live="polite">{T.scaleConverted(m2)}</small>}
      {value.error && <p id="dg-scale-error" className="form-error" role="alert">{T.scaleErrors[value.error]}</p>}
    </div>
  );
}
