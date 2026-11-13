import { useState } from 'react';
import { Loading, Spinner } from '../../components/Common';
import { PageHead } from '../../layout/Shell';
import { useAuth } from '../../lib/auth';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { useUnsavedChanges } from '../../lib/unsaved';
import { serviceSettingsApi, type ServiceSettingsUpdate, type ServiceSettingsView, type SpeciesRole } from '../../lib/serviceSettings';
import { settingsSaveState } from '../../lib/settingsState';
import '../../styles/service-settings.css';

const ROLES: { key: SpeciesRole; label: string }[] = [
  { key: 'CORP', label: '기업 담당자' }, { key: 'CONSULTANT', label: '컨설턴트' }, { key: 'ADMIN', label: '관리자' },
];
const GROUPS = [
  { key: 'FIRST', label: '우선 확인' }, { key: 'CHECK', label: '확인' },
  { key: 'REFERENCE', label: '참고' }, { key: 'INCALCULABLE', label: '산정 불가' },
];

const editable = (v: ServiceSettingsView): ServiceSettingsUpdate => ({
  paywallEnabled: v.paywallEnabled,
  freeIssueGroups: [...v.freeIssueGroups],
  freeIssueLimit: v.freeIssueLimit,
  speciesFieldsByRole: {
    CORP: [...v.speciesFieldsByRole.CORP],
    CONSULTANT: [...v.speciesFieldsByRole.CONSULTANT],
    ADMIN: [...v.speciesFieldsByRole.ADMIN],
  },
});

export function AdminSettings() {
  const { data, error, setData } = useLoad(serviceSettingsApi.get);
  if (!data) return <Loading error={error} />;
  return <SettingsForm saved={data} onSaved={setData} />;
}

function SettingsForm({ saved, onSaved }: { saved: ServiceSettingsView; onSaved: (v: ServiceSettingsView) => void }) {
  const ui = useUI();
  const auth = useAuth();
  const [form, setForm] = useState(() => editable(saved));
  const [limit, setLimit] = useState(String(saved.freeIssueLimit));
  const [busy, setBusy] = useState(false);
  const dirty = JSON.stringify(form) !== JSON.stringify(editable(saved)) || limit !== String(saved.freeIssueLimit);
  useUnsavedChanges(dirty);
  const allGroups = form.freeIssueGroups.includes('ALL');
  const changeGroup = (key: string, checked: boolean) => setForm(prev => ({ ...prev,
    freeIssueGroups: checked ? [...prev.freeIssueGroups.filter(g => g !== 'ALL'), key] : prev.freeIssueGroups.filter(g => g !== key),
  }));
  const changeField = (role: SpeciesRole, key: string, checked: boolean) => setForm(prev => ({ ...prev,
    speciesFieldsByRole: { ...prev.speciesFieldsByRole, [role]: checked
      ? [...prev.speciesFieldsByRole[role], key] : prev.speciesFieldsByRole[role].filter(v => v !== key) },
  }));
  const reset = () => { setForm(editable(saved)); setLimit(String(saved.freeIssueLimit)); };
  // 기본 표시 항목(종 번호 · 국명 · 학명 · 분류군). 원본(source.) 항목은 필요할 때만 더한다. '초기화'는 그 역할을 이 항목으로 되돌린다(이미 같으면 막는다)
  const baseFields = saved.availableSpeciesFields.filter(f => !f.key.startsWith('source.')).map(f => f.key);
  const isBase = (keys: string[]) => keys.length === baseFields.length && baseFields.every(k => keys.includes(k));
  // 저장값이 잘못된 상태(INVALID)면 화면 값은 서버의 대체값이다. 고치지 않아도 지금 값으로 다시 저장할 수 있어야 한다
  const invalid = saved.status === 'INVALID';
  const [saveError, setSaveError] = useState<string | null>(null);
  const state = settingsSaveState({ dirty, invalid, saveError });
  const save = async () => {
    if (!/^\d+$/.test(limit) || Number(limit) > 1000) return setSaveError('무료 열람 이슈 수를 0부터 1,000까지의 정수로 입력하세요.');
    if (!form.freeIssueGroups.length) return setSaveError('무료 열람 그룹을 하나 이상 선택하세요.');
    setBusy(true); setSaveError(null);
    try {
      const value = await serviceSettingsApi.save({ ...form, freeIssueLimit: Number(limit) });
      onSaved(value); setForm(editable(value)); setLimit(String(value.freeIssueLimit));
      await auth.refresh();
      ui.toast('서비스 설정을 저장했습니다');
    } catch (e) { setSaveError(`저장하지 못했습니다. ${(e as { message?: string }).message ?? ''} 값은 그대로 두었으니 다시 저장하세요.`.replace(/\s+/g, ' ').trim()); }
    finally { setBusy(false); }
  };
  return <div className="page service-settings">
    <PageHead title="서비스 설정" />
    {invalid && <div className="notebox warn" role="alert"><span><b>저장된 설정 일부가 올바르지 않습니다.</b> 지금은 아래의 안전한 값으로 동작합니다. 값을 확인하고 설정 저장을 누르면 저장값이 바로잡힙니다.</span></div>}
    <section className="card">
      <div className="card-h"><h2>무료 열람 범위</h2><strong className={form.paywallEnabled ? 'settings-limited' : 'settings-open'}>
        {form.paywallEnabled ? '열람 제한 사용' : '전체 무료'}</strong></div>
      <label className="chk"><input type="checkbox" checked={form.paywallEnabled} disabled={busy}
        onChange={e => {
          const enabled = e.target.checked;
          setForm({ ...form, paywallEnabled: enabled,
            freeIssueGroups: !enabled && !form.freeIssueGroups.length ? saved.freeIssueGroups : form.freeIssueGroups });
          if (!enabled && (!/^\d+$/.test(limit) || Number(limit) > 1000)) setLimit(String(saved.freeIssueLimit));
        }} />열람 제한 사용</label>
      <p className="note">제한을 끄면 모든 기업이 전체 이슈와 근거 세부를 열람하고 PDF·Excel을 내려받을 수 있습니다. 역할별 권한과 실행 계약 조건은 유지됩니다.</p>
      <fieldset disabled={!form.paywallEnabled || busy} className="settings-policy">
        <legend>제한을 사용할 때의 무료 범위</legend>
        <p className="note">무료 기업에 공개할 이슈를 선택합니다. 설정 범위 밖의 이슈와 근거 세부, 보고서 내보내기는 제한되며 상담 문의로 연결됩니다.</p>
        <label className="chk"><input type="checkbox" checked={allGroups} onChange={e => setForm({ ...form,
          freeIssueGroups: e.target.checked ? ['ALL'] : ['FIRST'],
        })} />모든 확인 우선 그룹에서 선택</label>
        <div className="settings-options">{GROUPS.map(g => <label className="chk" key={g.key}>
          <input type="checkbox" checked={allGroups || form.freeIssueGroups.includes(g.key)} disabled={allGroups}
            onChange={e => changeGroup(g.key, e.target.checked)} />{g.label}</label>)}</div>
        <div className="field settings-count"><label htmlFor="freeIssueLimit">무료 열람 이슈 수</label>
          <div className="inp-unit"><input className="inp num" id="freeIssueLimit" type="number" min="0" max="1000" step="1"
            value={limit} onChange={e => setLimit(e.target.value)} /><span>건</span></div>
          <small className="hint">선택한 그룹에서 기존 표시 순서대로 공개합니다. 0건이면 모든 이슈를 제한합니다.</small></div>
      </fieldset>
    </section>
    <section className="card">
      <div className="card-h"><h2>지도 종 정보 표시 항목</h2></div>
      <p className="note">고르지 않은 항목은 그 역할의 종 카드에서만 숨기고, 원본 자료는 그대로 둡니다.</p>
      <table className="tbl admin-table settings-matrix">
        <thead><tr><th>표시 항목</th>{ROLES.map(role => <th key={role.key} className="c">
          <span>{role.label}</span><small>{form.speciesFieldsByRole[role.key].length}개 선택</small>
          <button type="button" className="mini" disabled={busy || isBase(form.speciesFieldsByRole[role.key])}
            onClick={() => setForm(prev => ({ ...prev, speciesFieldsByRole: { ...prev.speciesFieldsByRole, [role.key]: [...baseFields] } }))}>초기화</button>
        </th>)}</tr></thead>
        <tbody>
          {[{ title: '기본 항목', fields: saved.availableSpeciesFields.filter(f => !f.key.startsWith('source.')) },
            { title: '국가생물종목록 원본 항목', fields: saved.availableSpeciesFields.filter(f => f.key.startsWith('source.')) }]
            .filter(g => g.fields.length).map(g => [
              <tr key={g.title} className="grp"><th colSpan={ROLES.length + 1}>{g.title}</th></tr>,
              ...g.fields.map(field => <tr key={field.key}>
                <td>{field.label}</td>
                {ROLES.map(role => <td key={role.key} className="c"><input type="checkbox" disabled={busy}
                  aria-label={`${role.label} · ${field.label}`} checked={form.speciesFieldsByRole[role.key].includes(field.key)}
                  onChange={e => changeField(role.key, field.key, e.target.checked)} /></td>)}
              </tr>),
            ])}
        </tbody>
      </table>
    </section>
    <div className="settings-save">
      {state.alert ? <span className="settings-error" role="alert">{state.text}</span> : <span className="muted" role="status">{state.text}</span>}
      <div className="btns"><button className="ghost" disabled={busy || !dirty} onClick={() => { reset(); setSaveError(null); }}>변경 취소</button>
        <button className="primary" disabled={busy || (!dirty && !invalid)} onClick={save}>{busy && <Spinner />}설정 저장</button></div></div>
  </div>;
}
