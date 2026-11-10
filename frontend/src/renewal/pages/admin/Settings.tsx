import { useState } from 'react';
import { Loading, Spinner } from '../../components/Common';
import { PageHead } from '../../layout/Shell';
import { useAuth } from '../../lib/auth';
import { useLoad } from '../../lib/useLoad';
import { useUI } from '../../lib/ui';
import { serviceSettingsApi, type ServiceSettingsUpdate, type ServiceSettingsView, type SpeciesRole } from '../../lib/serviceSettings';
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
  const allGroups = form.freeIssueGroups.includes('ALL');
  const changeGroup = (key: string, checked: boolean) => setForm(prev => ({ ...prev,
    freeIssueGroups: checked ? [...prev.freeIssueGroups.filter(g => g !== 'ALL'), key] : prev.freeIssueGroups.filter(g => g !== key),
  }));
  const changeField = (role: SpeciesRole, key: string, checked: boolean) => setForm(prev => ({ ...prev,
    speciesFieldsByRole: { ...prev.speciesFieldsByRole, [role]: checked
      ? [...prev.speciesFieldsByRole[role], key] : prev.speciesFieldsByRole[role].filter(v => v !== key) },
  }));
  const reset = () => { setForm(editable(saved)); setLimit(String(saved.freeIssueLimit)); };
  const save = async () => {
    if (!/^\d+$/.test(limit) || Number(limit) > 1000) return ui.toast('무료 이슈 수를 0부터 1,000까지의 정수로 입력하세요');
    if (!form.freeIssueGroups.length) return ui.toast('무료 열람 그룹을 하나 이상 선택하세요');
    setBusy(true);
    try {
      const value = await serviceSettingsApi.save({ ...form, freeIssueLimit: Number(limit) });
      onSaved(value); setForm(editable(value)); setLimit(String(value.freeIssueLimit));
      await auth.refresh();
      ui.toast('서비스 설정을 저장했습니다');
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };
  return <div className="page service-settings">
    <PageHead title="서비스 설정" desc="기업의 열람 범위와 사용자 역할별 지도 종 정보 표시 항목을 설정합니다." />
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
      <p className="note">원본 데이터는 보관하고, 역할별로 지도에 표시할 항목을 선택합니다. 선택을 해제한 항목은 해당 역할의 지도에서 숨깁니다. 진단 근거의 종 목록은 별도로 제공하며, 기업 화면에는 정확한 관측 위치를 공개하지 않습니다.</p>
      <div className="settings-roles">{ROLES.map(role => <fieldset key={role.key} disabled={busy}>
        <legend>{role.label}</legend>
        <div className="settings-field-options">{saved.availableSpeciesFields.map(field => <label key={field.key} className="chk">
          <input type="checkbox" checked={form.speciesFieldsByRole[role.key].includes(field.key)}
              onChange={e => changeField(role.key, field.key, e.target.checked)} />{field.key.startsWith('source.') ? `원본: ${field.label}` : field.label}</label>)}</div>
      </fieldset>)}</div>
    </section>
    <div className="settings-save"><span className="muted" role="status">{dirty ? '저장하지 않은 변경사항이 있습니다.' : '저장된 설정입니다.'}</span>
      <div className="btns"><button className="ghost" disabled={busy || !dirty} onClick={reset}>변경 취소</button>
        <button className="primary" disabled={busy || !dirty} onClick={save}>{busy && <Spinner />}설정 저장</button></div></div>
  </div>;
}
