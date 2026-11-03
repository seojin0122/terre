// 관리자 서비스 설정(#98, API #97). 코드를 고치지 않고 관리자 화면에서 바꾸는 두 가지(기능명세 D15 · D17):
//   ① 무료 열람 범위(무료 기업이 여는 이슈 그룹 · 건수, 기본은 전체 무료)  ② 역할별 종 정보 표시 항목(기본 4개)
// 서버는 네 항목을 한 묶음으로 저장하므로 저장 버튼도 하나다. 잠금 · 숨김은 서버가 응답에서 빼서 적용한다.
// 이 화면은 설정만 저장하고, 기업 화면에서 값을 가리는 일을 대신하지 않는다.
// 저장에 성공하면 서버가 돌려준 값으로 다시 그린다. 실패하면 입력은 그대로 두고, 연결이 끊기거나 5xx 면
// 반영됐을 수도 있어(응답만 잃은 경우) 결과를 단정하지 않고 설정을 다시 받는다.

import { useRef, useState, type FormEvent } from 'react';
import {
  adminServiceSettingsApi,
  ApiError,
  DEFAULT_SPECIES_FIELDS,
  SPECIES_FIELD_ROLES,
  type ServiceSettings,
} from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { failureIsKnown } from '../lib/isic5Mapping';
import { ROLE_NAME } from '../lib/roles';
import {
  FREE_GROUPS,
  formOf,
  formProblems,
  hasProblems,
  isChanged,
  requestBody,
  toggleField,
  toggleGroup,
  type SettingsForm,
  type SettingsProblems,
  type SpeciesRole,
} from '../lib/serviceSettings';
import { LoadError } from '../components/LoadError';
import { SERVICE_SETTINGS_TEXT as T } from '../copy/serviceSettings';
import { usePageTitle } from './usePageTitle';
import '../styles/projects.css';
import '../styles/admin.css';

type Notice = { tone: 'ok' | 'error'; text: string };

function saveError(err: unknown): string {
  if (err instanceof ApiError && err.status === 403) return T.forbidden;
  if (!failureIsKnown(err)) return T.saveUnknown;
  return err instanceof ApiError ? `${T.saveError} ${err.message}` : T.saveError;
}

export function AdminServiceSettings() {
  usePageTitle(T.title);
  const load = useLoad('admin-service-settings', adminServiceSettingsApi.get, T.loadError);
  // 저장에 성공하면 서버가 돌려준 값을 쓴다. 다시 받을 때는 지운다
  const [saved, setSaved] = useState<ServiceSettings | null>(null);
  // 입력 중인 값. null 이면 서버 값 그대로
  const [draft, setDraft] = useState<SettingsForm | null>(null);
  const [tried, setTried] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  // 같은 틱에 두 번 눌러도 요청이 하나만 가게 한다(busy 상태는 다음 렌더에야 보인다)
  const sending = useRef(false);

  const settings = saved ?? load.data;
  const reload = () => {
    setSaved(null);
    load.retry();
  };

  const save = async (e: FormEvent) => {
    e.preventDefault();
    if (sending.current || !settings || !draft) return;
    setTried(true);
    if (hasProblems(formProblems(draft))) return;
    sending.current = true;
    setBusy(true);
    setNotice(null);
    try {
      const next = await adminServiceSettingsApi.update(requestBody(draft));
      setSaved(next);
      setDraft(null);
      setTried(false);
      setNotice({ tone: 'ok', text: T.saved });
    } catch (err) {
      setNotice({ tone: 'error', text: saveError(err) });
      if (!failureIsKnown(err)) reload();
    }
    sending.current = false;
    setBusy(false);
  };

  const discard = () => {
    if (sending.current) return;
    setDraft(null);
    setTried(false);
    setNotice(null);
  };

  return (
    <section className="page projects service-settings">
      <h1 className="page-title">{T.title}</h1>
      <p className="page-desc">{T.desc}</p>

      {notice && (
        <p className={notice.tone === 'ok' ? 'projects-notice' : 'isic5-notice-error'} role={notice.tone === 'ok' ? 'status' : 'alert'}>
          {notice.text}
        </p>
      )}

      {settings ? (
        <ServiceSettingsForm settings={settings} form={draft ?? formOf(settings)} tried={tried} busy={busy}
          onChange={setDraft} onSubmit={save} onDiscard={discard} />
      ) : load.loading ? (
        <p className="projects-empty">{T.loading}</p>
      ) : (
        <LoadError message={load.error ?? T.loadError} retryLabel={T.retry} onRetry={reload} />
      )}
    </section>
  );
}

export function ServiceSettingsForm({ settings, form, tried, busy, onChange, onSubmit, onDiscard }: {
  settings: ServiceSettings;
  form: SettingsForm;
  /** 저장을 한 번 눌렀는지(그 뒤로는 입력할 때마다 문제를 보인다) */
  tried: boolean;
  busy: boolean;
  onChange: (form: SettingsForm) => void;
  onSubmit: (e: FormEvent) => void;
  onDiscard: () => void;
}) {
  const problems = tried ? formProblems(form) : {};
  const changed = isChanged(form, settings);
  return (
    <form className="projects-form" onSubmit={onSubmit} noValidate>
      {settings.status === 'INVALID' && <p className="isic5-notice-error" role="alert">{T.invalid}</p>}

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.freeTitle}</h2>
        <FreeRange form={form} problems={problems} busy={busy} onChange={onChange} />
      </div>

      <div className="projects-card isic5-card">
        <h2 className="isic5-h">{T.speciesTitle}</h2>
        <p className="hint">{T.speciesDesc}</p>
        <p className="hint">{T.speciesOrder}</p>
        {settings.availableSpeciesFields.length ? (
          <div className="ss-roles">
            {SPECIES_FIELD_ROLES.map(role => (
              <RoleFields key={role} role={role} selected={form.fields[role]} available={settings.availableSpeciesFields}
                busy={busy} onChange={fields => onChange({ ...form, fields: { ...form.fields, [role]: fields } })} />
            ))}
          </div>
        ) : (
          <p className="projects-empty">{T.speciesNoCatalog}</p>
        )}
      </div>

      <div className="form-btns">
        {!changed && <p className="hint">{T.unchanged}</p>}
        <button type="button" className="btn" disabled={busy || !changed} onClick={onDiscard}>{T.discard}</button>
        <button type="submit" className="btn primary" disabled={busy || !changed}>{busy ? T.saving : T.save}</button>
      </div>
    </form>
  );
}

function FreeRange({ form, problems, busy, onChange }: {
  form: SettingsForm;
  problems: SettingsProblems;
  busy: boolean;
  onChange: (form: SettingsForm) => void;
}) {
  const groupOptions = ['ALL', ...FREE_GROUPS] as const;
  return (
    <div className="ss-free">
      <label className="check">
        <input type="checkbox" checked={form.paywallEnabled} disabled={busy}
          onChange={e => onChange({ ...form, paywallEnabled: e.target.checked })} />
        <b>{T.paywall}</b>
      </label>
      <p className="hint">{form.paywallEnabled ? T.paywallOn : T.paywallOff}</p>
      <p className="hint">{T.paywallAlways}</p>

      <div className={`ss-range${form.paywallEnabled ? '' : ' off'}`}>
        {!form.paywallEnabled && <p className="hint">{T.paywallStored}</p>}
        <fieldset className="choice" aria-describedby={problems.groups ? 'ss-groups-err' : 'ss-groups-hint'}>
          <legend>{T.groups}</legend>
          <div className="choice-list">
            {groupOptions.map(g => (
              <label key={g} className={`choice-item${form.groups.includes(g) ? ' on' : ''}`}>
                <input type="checkbox" value={g} checked={form.groups.includes(g)} disabled={busy}
                  onChange={() => onChange({ ...form, groups: toggleGroup(form.groups, g) })} />
                <b>{T.groupName(g)}</b>
              </label>
            ))}
          </div>
          {problems.groups
            ? <p id="ss-groups-err" className="field-error" role="alert">{T.problem[problems.groups]}</p>
            : <p id="ss-groups-hint" className="hint">{T.groupsHint}</p>}
        </fieldset>

        <div className={`field${problems.limit ? ' invalid' : ''}`}>
          <label htmlFor="ss-limit">{T.limit}</label>
          <div className="inp-unit ss-limit">
            <input id="ss-limit" className="inp" value={form.limit} disabled={busy} inputMode="numeric"
              aria-invalid={!!problems.limit} aria-describedby={problems.limit ? 'ss-limit-err' : 'ss-limit-hint'}
              onChange={e => onChange({ ...form, limit: e.target.value })} />
            <span>{T.limitUnit}</span>
          </div>
          {problems.limit
            ? <p id="ss-limit-err" className="field-error" role="alert">{T.problem[problems.limit]}</p>
            : <p id="ss-limit-hint" className="hint">{T.limitHint}</p>}
        </div>
      </div>
    </div>
  );
}

function RoleFields({ role, selected, available, busy, onChange }: {
  role: SpeciesRole;
  selected: string[];
  available: ServiceSettings['availableSpeciesFields'];
  busy: boolean;
  onChange: (fields: string[]) => void;
}) {
  const defaults = available.map(f => f.key).filter(k => DEFAULT_SPECIES_FIELDS.includes(k));
  const isDefault = selected.length === defaults.length && selected.every((k, i) => k === defaults[i]);
  return (
    <fieldset className="choice ss-role">
      <legend>
        {T.speciesLegend(ROLE_NAME[role])} <small>{T.speciesCount(selected.length)}</small>
      </legend>
      <div className="choice-list">
        {available.map(f => (
          <label key={f.key} className={`choice-item${selected.includes(f.key) ? ' on' : ''}`}>
            <input type="checkbox" value={f.key} checked={selected.includes(f.key)} disabled={busy}
              onChange={() => onChange(toggleField(selected, f.key, available))} />
            <b>{f.label}</b>
          </label>
        ))}
      </div>
      {!selected.length && <p className="hint">{T.speciesEmpty}</p>}
      <div className="ss-role-btns">
        <button type="button" className="btn" disabled={busy || isDefault} onClick={() => onChange(defaults)}>
          {T.speciesDefault}
        </button>
      </div>
    </fieldset>
  );
}
