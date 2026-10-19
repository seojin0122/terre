// 사업장 등록 · 수정(기능명세 9행): 이름, 위치(지역을 찾은 뒤 지도에서 점 · 영역 · 원), 면적(ha), 업종(KSIC), 활동 내용.
// 주소를 좌표로 바꾸는 지오코딩은 쓰지 않는다. 영역을 그리면 서버가 위치를 영역 안의 점으로 바꾸고, 면적을 비우면 영역 면적으로 저장한다.

import { useState, type FormEvent } from 'react';
import { Modal } from '../../components/Modal';
import { api, ApiError, type Area, type IndustryHit, type RegionHit, type Site, type SiteBody, type SiteDetail } from '../../lib/api';
import type { LngLat } from '../../lib/map';
import { RegionSearchBox } from '../RegionSearchBox';
import { IndustryPicker } from './IndustryPicker';
import { RegionSteps } from './RegionSteps';
import { SiteMapPicker, type Focus } from './SiteMapPicker';

/** 사업장 등록(site 없음) · 수정 대화상자. 저장하면 onSaved 로 저장된 사업장을 알린다 */
export function SiteModal({ site, onClose, onSaved }: { site?: SiteDetail; onClose: () => void; onSaved: (s: Site) => void }) {
  return (
    <Modal title={site ? '사업장 수정' : '사업장 등록'} className="wide" onClose={onClose}>
      <SiteForm initial={site} onCancel={onClose} onSaved={onSaved} />
    </Modal>
  );
}

/** 저장된 업종을 고르기 값으로(국제 업종 연결은 다시 찾을 때 채워진다) */
const industryOf = (s?: SiteDetail): IndustryHit | null =>
  s?.industryCode
    ? { code: s.industryCode, name: s.industryName ?? s.industryCode, isicCodes: null, isicNames: null, multiIsic: false, encoreRows: null, energyMode: s.energyMode }
    : null;

function SiteForm({ initial, onCancel, onSaved }: { initial?: SiteDetail; onCancel: () => void; onSaved: (s: Site) => void }) {
  const [name, setName] = useState(initial?.name ?? '');
  const [point, setPoint] = useState<LngLat | null>(initial ? [initial.lng, initial.lat] : null);
  const [area, setArea] = useState<Area | null>(initial?.boundary ?? null);
  const [focus, setFocus] = useState<Focus | null>(null);
  // 이름으로 찾으면 차례 고르기 칸을 비운다(두 곳에 서로 다른 지역이 남지 않게)
  const [stepsKey, setStepsKey] = useState(0);
  const [ind, setInd] = useState<IndustryHit | null>(industryOf(initial));
  const [energy, setEnergy] = useState<string | null>(initial?.energySource ?? null);
  const [ha, setHa] = useState(initial?.areaHa == null ? '' : String(initial.areaHa));
  const [note, setNote] = useState(initial?.activityNote ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const goTo = (h: RegionHit) => setFocus({ code: h.code, level: h.level, bbox: h.bbox, n: Date.now() });

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return setError('사업장 이름을 적어 주세요.');
    if (!point) return setError('지도를 눌러 위치를 찍거나 영역을 그려 주세요.');
    const haNum = ha.trim() ? Number(ha.replace(/,/g, '')) : null;
    if (haNum != null && !(haNum >= 0)) return setError('면적은 0 이상의 숫자로 적어 주세요.');
    const body: SiteBody = {
      name: name.trim(), lat: point[1], lng: point[0], industryCode: ind?.code ?? null, areaHa: haNum, boundary: area,
      energySource: ind?.energyMode === 'select' ? energy : null, activityNote: note.trim() || null,
      // 이 양식에 없는 값(진단 화면에서 적는 공정 · 규모 · 원료)은 그대로 다시 보낸다
      processText: initial?.processText ?? null, scaleText: initial?.scaleText ?? null, materialText: initial?.materialText ?? null,
    };
    setBusy(true);
    setError(null);
    try {
      onSaved(initial ? await api.put<Site>(`/sites/${initial.id}`, body) : await api.post<Site>('/sites', body));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '저장하지 못했어요.');
      setBusy(false);
    }
  };

  return (
    <form className="site-form" onSubmit={submit} noValidate>
      <div className="sf-map">
        <RegionSearchBox className="full" label="지역 찾기" placeholder="시군구 · 읍면동 이름으로 찾기 (예: 순천 해룡)"
          onPick={h => { goTo(h); setStepsKey(k => k + 1); }} />
        <RegionSteps key={stepsKey} onPick={goTo} />
        <SiteMapPicker point={point} area={area} focus={focus}
          onPoint={setPoint}
          onArea={(a, c) => {
            setArea(a);
            // 영역을 새로 그리거나 지우면 면적도 비운다(예전 영역의 면적이 직접 적은 값처럼 저장되지 않게)
            setHa('');
            if (c) setPoint(c);
          }} />
        {point && (
          <small className="hint">
            {area ? '그린 영역 · 저장하면 영역 안의 한 점을 사업장 위치로 써요' : `찍은 위치 ${point[1].toFixed(4)} N, ${point[0].toFixed(4)} E`}
          </small>
        )}
      </div>
      <div className="sf-fields">
        <div className="field">
          <label htmlFor="sfName">사업장 이름</label>
          <input className="inp" id="sfName" value={name} maxLength={200} placeholder="예: 순천 제1공장" onChange={e => setName(e.target.value)} />
        </div>
        <IndustryPicker id="sfInd" value={ind} energy={energy} onEnergy={setEnergy}
          onChange={v => {
            setInd(v);
            if (v?.code !== ind?.code) setEnergy(null);
          }} />
        <div className="field">
          <label htmlFor="sfArea">면적 <small>선택</small></label>
          <div className="inp-unit">
            <input id="sfArea" className="inp" inputMode="decimal" value={ha} placeholder={area ? '비워 두면 그린 영역 면적' : ''} onChange={e => setHa(e.target.value)} />
            <span>ha</span>
          </div>
          <small className="hint">영역을 그리면 면적을 자동으로 계산해요.</small>
        </div>
        <div className="field">
          <label htmlFor="sfNote">활동 내용 <small>선택</small></label>
          <textarea className="inp" id="sfNote" rows={3} maxLength={1000} placeholder="예: 에틸렌 · 프로필렌 생산" value={note} onChange={e => setNote(e.target.value)} />
        </div>
        {error && <p className="form-error" role="alert">{error}</p>}
        <div className="form-btns">
          <button type="button" className="btn" onClick={onCancel}>취소</button>
          <button type="submit" className="btn primary" disabled={busy}>{busy ? '저장하고 있어요…' : initial ? '저장' : '등록'}</button>
        </div>
      </div>
    </form>
  );
}
