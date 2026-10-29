// 새 프로젝트 창(#67, 화면명세서 S-21 ②): 실행 계약 중인 고객사 · 대상지 읍면동 · 시작월로 프로젝트를 만든다.
// 화면이 빈 칸 · 읍면동이 아닌 지역 · 월 형식을 먼저 막지만, 최종 판정은 서버다. 서버가 거절하면 그 이유를 해당 칸에 보인다.
// 대상지는 지역 검색(#44, RegionSearchBox)을 그대로 쓴다. 검색은 시군구도 돌려주므로 읍면동만 받는다.
// 만드는 동안에는 다시 누르기 · 취소 · × · Esc 를 막는다(요청이 겹치지 않게, #102 와 같은 방식).

import { useState, type FormEvent } from 'react';
import { Modal } from '../components/Modal';
import { LoadError } from '../components/LoadError';
import { RegionSearchBox } from '../analysis/RegionSearchBox';
import { ApiError, projectApi, type Project, type RegionHit } from '../lib/api';
import { useLoad } from '../lib/useLoad';
import { PROJECTS_TEXT as T } from '../copy/projects';

type Field = 'org' | 'region' | 'month';
/** 서버 거절 code → 이유를 보일 칸. 모르는 code 는 창 아래에 보인다 */
// TODO(API 협의): 거절 code 이름(#103). api.ts 의 projectApi.create 주석과 같이 바꾼다
const REJECT_FIELD: Record<string, Field> = { CUSTOMER_NOT_ACTIVE: 'org', REGION_NOT_FOUND: 'region', INVALID_MONTH: 'month' };
const MONTH_RE = /^\d{4}-(0[1-9]|1[0-2])$/;

/** 이번 달 yyyy-MM. 시작월 기본값 */
function thisMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`;
}

/** 새 프로젝트 대화상자. 만들면 onCreated(서버가 돌려준 프로젝트), 실패하면 열어 둔 채 입력값을 지킨다 */
export function ProjectCreateModal({ onClose, onCreated }: { onClose: () => void; onCreated: (p: Project) => void }) {
  const [busy, setBusy] = useState(false);
  const close = () => {
    if (!busy) onClose();
  };
  return (
    <Modal title={T.createTitle} className="projects-modal" onClose={close}>
      <ProjectCreateForm busy={busy} setBusy={setBusy} onCancel={close} onCreated={onCreated} />
    </Modal>
  );
}

function ProjectCreateForm({ busy, setBusy, onCancel, onCreated }: {
  busy: boolean;
  setBusy: (busy: boolean) => void;
  onCancel: () => void;
  onCreated: (p: Project) => void;
}) {
  const customers = useLoad('project-customers', projectApi.customers, T.customersError);
  const [orgId, setOrgId] = useState('');
  const [region, setRegion] = useState<RegionHit | null>(null);
  const [month, setMonth] = useState(thisMonth);
  const [errors, setErrors] = useState<Partial<Record<Field, string>>>({});
  const [formError, setFormError] = useState<string | null>(null);

  const clear = (f: Field) => {
    setErrors(es => ({ ...es, [f]: undefined }));
    setFormError(null);
  };

  const pickRegion = (h: RegionHit) => {
    clear('region');
    if (h.level === 'EMD') setRegion(h);
    else {
      setRegion(null);
      setErrors(es => ({ ...es, region: T.regionNotEmd }));
    }
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (busy) return;
    const found: Partial<Record<Field, string>> = {};
    if (!orgId) found.org = T.customerRequired;
    if (!region) found.region = errors.region ?? T.regionRequired;
    if (!MONTH_RE.test(month.trim())) found.month = T.startMonthInvalid;
    setErrors(found);
    setFormError(null);
    const first = (['org', 'region', 'month'] as Field[]).find(f => found[f]);
    if (first) {
      document.getElementById(`pj-${first}`)?.querySelector<HTMLElement>('select, input')?.focus();
      return;
    }
    setBusy(true);
    try {
      onCreated(await projectApi.create({ orgId: Number(orgId), regionCode: region!.code, startMonth: month.trim() }));
      setBusy(false);
    } catch (err) {
      const field = err instanceof ApiError && err.code ? REJECT_FIELD[err.code] : undefined;
      const message = err instanceof ApiError ? err.message : T.createError;
      if (field) setErrors({ [field]: message });
      else setFormError(message);
      setBusy(false);
    }
  };

  const fieldProps = (f: Field) => ({
    id: `pj-${f}`,
    className: `field${errors[f] ? ' invalid' : ''}`,
  });
  const errorOf = (f: Field) => errors[f] && <p id={`pj-${f}-err`} className="field-error" role="alert">{errors[f]}</p>;

  return (
    <form className="projects-form" onSubmit={submit} noValidate>
      <div {...fieldProps('org')}>
        <label htmlFor="pj-org-sel">{T.customer}</label>
        {customers.error ? (
          <LoadError message={customers.error} retryLabel={T.retry} onRetry={customers.retry} />
        ) : (
          <select id="pj-org-sel" className="inp" value={orgId} disabled={busy || !customers.data?.length}
            aria-invalid={!!errors.org} aria-describedby={errors.org ? 'pj-org-err' : 'pj-org-hint'}
            onChange={e => { setOrgId(e.target.value); clear('org'); }}>
            <option value="">
              {customers.loading ? T.customersLoading : customers.data?.length ? T.customerPick : T.noCustomers}
            </option>
            {customers.data?.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
          </select>
        )}
        <small id="pj-org-hint" className="hint">{T.customerHint}</small>
        {errorOf('org')}
      </div>

      <div {...fieldProps('region')}>
        <span className="field-label" id="pj-region-label">{T.region}</span>
        {/* 고르는 동안에는 막을 수 없어(검색칸이 disabled 를 받지 않음) 만드는 중에는 숨긴다 */}
        {!busy && <RegionSearchBox className="full" label={T.region} placeholder={T.regionPlaceholder} onPick={pickRegion} />}
        {region && <p className="projects-picked">{T.regionPicked(region.fullName)}</p>}
        {errorOf('region')}
      </div>

      <div {...fieldProps('month')}>
        <label htmlFor="pj-month-inp">{T.startMonth}</label>
        {/* type=month 를 모르는 브라우저는 글자 칸이 된다. 그래도 같은 형식(yyyy-MM)으로 검사한다 */}
        <input id="pj-month-inp" className="inp" type="month" value={month} disabled={busy} placeholder="2026-10"
          aria-invalid={!!errors.month} aria-describedby={errors.month ? 'pj-month-err' : 'pj-month-hint'}
          onChange={e => { setMonth(e.target.value); clear('month'); }} />
        <small id="pj-month-hint" className="hint">{T.startMonthHint}</small>
        {errorOf('month')}
      </div>

      {formError && <p className="form-error" role="alert">{formError}</p>}
      <div className="form-btns">
        <button type="button" className="btn" disabled={busy} onClick={onCancel}>{T.cancel}</button>
        <button type="submit" className="btn primary" disabled={busy || !customers.data}>{busy ? T.creating : T.create}</button>
      </div>
    </form>
  );
}
