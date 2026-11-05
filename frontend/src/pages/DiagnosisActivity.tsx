// 사업 활동 정보(기능명세 12행): 업종(KSIC, 발전원을 고르는 업종이면 발전원) · 주요 공정 · 사업장 규모 · 주요 원료.
// "저장하고 진단"은 사업장 정보를 저장한 뒤 지금 정보로 진단한다. 진단에 실패해도 저장한 정보는 남고, 예전 진단 안내가 뜬다.

import { useState, type FormEvent } from 'react';
import { DIAGNOSIS_TEXT as T } from '../copy/diagnosis';
import { api, ApiError, diagnosisApi, industryOf, siteBody, type IndustryHit, type SiteDetail } from '../lib/api';
import { IndustryPicker } from '../analysis/site/IndustryPicker';
import { createScaleDraft, scaleStorage } from '../lib/activityScale';
import { DiagnosisScale } from './DiagnosisScale';

const reason = (e: unknown) => (e instanceof ApiError ? e.message : '');

export function DiagnosisActivity({ site, hasResult, open, onStart, onDone }: {
  site: SiteDetail;
  hasResult: boolean;
  /** 처음에 펼칠지(진단 전이거나 예전 진단이면 펼친다) */
  open: boolean;
  /** "저장하고 진단"을 누름(예전 진단 실패 문구를 지운다) */
  onStart: () => void;
  /** 저장했음. 진단이 실패했으면 그 이유(화면이 입력 카드 밖에 보여 준다) */
  onDone: (runError: string | null) => void;
}) {
  const [ind, setInd] = useState<IndustryHit | null>(industryOf(site));
  const [energy, setEnergy] = useState<string | null>(site.energySource);
  const [f, setF] = useState({ processText: site.processText ?? '', materialText: site.materialText ?? '' });
  const [scale, setScale] = useState(() => createScaleDraft(site.scaleText));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const run = async (e: FormEvent) => {
    e.preventDefault();
    if (!ind) return setError(T.needIndustry);
    if (ind.energyMode === 'select' && !energy) return setError(T.needEnergy);
    if (scale.error) {
      setError(null); // 규모 입력 바로 아래에 원인을 표시한다.
      return;
    }
    setBusy(true);
    setError(null);
    onStart();
    try {
      await api.put(`/sites/${site.id}`, siteBody(site, {
        industryCode: ind.code, energySource: ind.energyMode === 'select' ? energy : null,
        processText: f.processText.trim() || null, scaleText: scaleStorage(scale), materialText: f.materialText.trim() || null,
      }));
    } catch (err) {
      setError(`${T.saveFailed} ${reason(err)}`);
      setBusy(false);
      return;
    }
    let runError: string | null = null;
    try {
      await diagnosisApi.run(site.id);
    } catch (err) {
      runError = `${T.runFailed} ${reason(err)}`;
    }
    setBusy(false);
    onDone(runError);
  };

  const field = (k: keyof typeof f, label: string, ph: string, max: number) => (
    <div className="field">
      <label htmlFor={`dg-${k}`}>{label} <small>선택</small></label>
      <input className="inp" id={`dg-${k}`} maxLength={max} placeholder={ph} value={f[k]} disabled={busy} onChange={e => setF(x => ({ ...x, [k]: e.target.value }))} />
    </div>
  );

  return (
    <details className="card fold-card activity-card dg-card" id="diagnosis-input" open={open}>
      <summary>
        <strong>{hasResult ? '사업 활동 정보 확인 · 수정' : '진단할 사업 활동 정보'}</strong>
        <span>{hasResult ? '업종 · 공정 · 규모 · 원료' : '업종을 확인하고 진단을 시작하세요'}</span>
      </summary>
      <form className="dg-body" onSubmit={run} noValidate>
        <dl className="kvs">
          <div>
            <dt>{T.location}</dt>
            <dd>{site.regionName ?? T.outside}</dd>
          </div>
          <div><dt>면적</dt><dd>{site.areaHa == null ? '입력 전' : `${site.areaHa.toLocaleString()} ha (${(site.areaHa / 100).toLocaleString(undefined, { maximumFractionDigits: 3 })} km²)`}{site.hasBoundary ? ' · 그린 영역' : ''}</dd></div>
          {site.activityNote && <div><dt>활동 내용</dt><dd>{site.activityNote}</dd></div>}
        </dl>
        <IndustryPicker id="dgInd" value={ind} energy={energy} onEnergy={setEnergy}
          onChange={v => {
            setInd(v);
            if (v?.code !== ind?.code) setEnergy(null);
          }} />
        {field('processText', T.process, T.processPh, 500)}
        <div className="row2"><DiagnosisScale value={scale} onChange={setScale} disabled={busy} />
          {field('materialText', T.material, T.materialPh, 500)}</div>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="form-btns">
          <button type="submit" className="btn primary" disabled={busy || !ind}>{busy ? T.running : hasResult ? T.rerun : T.run}</button>
        </div>
      </form>
    </details>
  );
}
