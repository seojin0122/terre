// 사업장 등록 · 수정(기능명세 9행): 이름, 위치(행정구역을 찾은 뒤 지도 클릭 좌표 또는 폴리곤), 면적(ha), 업종(KSIC), 활동 내용.
// 주소를 좌표로 바꾸는 지오코딩은 쓰지 않는다. 영역을 그리면 서버가 위치를 영역 안의 점으로 바꾸고, 면적을 비우면 영역 면적으로 저장한다.

import { lazy, Suspense, useEffect, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router';
import type { IndustryHit, RegionHit, Site, SiteBody, SiteDetail } from '../lib/api';
import { useBoundApi } from '../lib/useBoundApi';
import { useUI } from '../lib/ui';
import { AREA_HINT } from '../copy/diagnosis';
import { IndustryPicker, industryOf } from './IndustryPicker';
import { isLegacyIndustry, LegacyIndustryNote } from './Diagnosis';
import { RegionSearch } from './RegionSearch';
import { RegionSteps } from './RegionSteps';
import { Spinner } from './Common';
import type { Area } from './SiteMapPicker';

// 지도 라이브러리는 이 양식을 열 때 따로 받는다
const SiteMapPicker = lazy(() => import('./SiteMapPicker'));

export function SiteForm({ initial, submitLabel, onSubmit }: {
  initial?: SiteDetail; submitLabel: string; onSubmit: (body: SiteBody) => Promise<void>;
}) {
  const ui = useUI();
  const [name, setName] = useState(initial?.name ?? '');
  const [point, setPoint] = useState<[number, number] | null>(initial ? [initial.lng, initial.lat] : null);
  const [area, setArea] = useState<Area | null>(initial?.boundary ?? null);
  const [region, setRegion] = useState<RegionHit | null>(null);
  const [focus, setFocus] = useState<{ code: string; level: string; bbox: number[]; n: number } | null>(null);
  const [stepsKey, setStepsKey] = useState(0);
  const [ind, setInd] = useState<IndustryHit | null>(industryOf(initial));
  const [energy, setEnergy] = useState<string | null>(initial?.energySource ?? null);
  const [ha, setHa] = useState(initial?.areaHa == null ? '' : String(initial.areaHa));
  const [note, setNote] = useState(initial?.activityNote ?? '');
  const [busy, setBusy] = useState(false);
  const legacy = isLegacyIndustry(initial) && !ind;

  const submit = async () => {
    if (!name.trim()) return ui.toast('사업장 이름을 입력하세요.');
    if (!point) return ui.toast('지도에서 위치를 지정하거나 영역을 그리세요.');
    const haNum = ha.trim() ? Number(ha.replace(/,/g, '')) : null;
    if (haNum != null && (Number.isNaN(haNum) || haNum < 0)) return ui.toast('사업장 면적은 0 이상의 숫자로 입력하세요.');
    setBusy(true);
    try {
      await onSubmit({
        name: name.trim(), lat: point[1], lng: point[0], industryCode: ind?.code ?? null, areaHa: haNum, boundary: area,
        energySource: ind?.energyMode === 'select' ? energy : null, activityNote: note.trim() || null,
        processText: initial?.processText ?? null, scaleText: initial?.scaleText ?? null, materialText: initial?.materialText ?? null,
        scaleM2: initial?.scaleM2 ?? null,
      });
    } catch (e) { ui.fail(e); } finally { setBusy(false); }
  };

  const goTo = (h: RegionHit) => { setRegion(h); setFocus({ code: h.code, level: h.level, bbox: h.bbox, n: Date.now() }); };
  return (
    <div className="site-form">
      <div className="sf-map">
        <RegionSearch id="sfRegion" label="지역 찾기" value={region} placeholder="시군구 · 읍면동 이름 (예: 화순군 동면)"
          onPick={h => { goTo(h); setStepsKey(k => k + 1); }} />
        <RegionSteps key={stepsKey} initial={region} onPick={goTo} />
        <Suspense fallback={<div className="pick-map" />}>
          <SiteMapPicker point={point} area={area} focus={focus}
            onPoint={(lng, lat) => setPoint([lng, lat])}
            onArea={(a, c) => { setArea(a); setHa(''); if (c) setPoint(c); }} />
        </Suspense>
        {point && <small className="hint">{area ? '저장하면 지정한 영역 안의 한 점을 사업장 위치로 사용합니다.' : `지도에서 지정한 위치: ${point[1].toFixed(4)} N, ${point[0].toFixed(4)} E`}</small>}
      </div>
      <div className="sf-fields">
      <div className="field"><label htmlFor="sfName">사업장 이름</label>
        <input className="inp" id="sfName" value={name} maxLength={200} onChange={e => setName(e.target.value)} placeholder="예: 여수 제1공장" /></div>
      {legacy && <LegacyIndustryNote action={<small>예전 업종: {initial?.industryName}</small>} />}
      <IndustryPicker id="sfInd" value={ind} energy={energy} onEnergy={setEnergy}
        onChange={v => { setInd(v); if (v?.code !== ind?.code) setEnergy(null); }} />
      <div className="field"><label htmlFor="sfArea">사업장 면적 <small>선택</small></label>
        <div className="inp-unit"><input id="sfArea" className="inp num" inputMode="decimal" value={ha} placeholder={area ? '비워 두면 영역 면적' : ''} onChange={e => setHa(e.target.value)} /><span>ha</span></div>
        <small className="hint">{AREA_HINT}</small></div>
      <div className="field"><label htmlFor="sfNote">활동 내용 <small>선택</small></label>
        <textarea className="inp" id="sfNote" rows={2} maxLength={1000} placeholder="예: 에틸렌 · 프로필렌 생산" value={note} onChange={e => setNote(e.target.value)} /></div>
      <div className="btns"><button className="ghost" onClick={ui.closeModal}>취소</button>
        <button className="primary" disabled={busy} onClick={submit}>{busy ? <><Spinner />저장 중…</> : submitLabel}</button></div>
      </div>
    </div>
  );
}

/** 사업장 등록 후 같은 사업장의 문서 첨부로 이어 간다 */
export function AddSiteModal({ onDone }: { onDone: (s: Site, select?: boolean) => void }) {
  const ui = useUI();
  const api = useBoundApi();
  const loc = useLocation();
  const [saved, setSaved] = useState<Site | null>(null);
  const active = useRef(true);
  const openedAt = useRef(loc.key);
  const departed = useRef(false);
  useEffect(() => {
    // 창을 닫거나 다른 방문 기록으로 이동한 뒤에는 늦은 응답이 선택과 완료 창을 되살리지 않는다.
    if (loc.key !== openedAt.current) departed.current = true;
    active.current = !departed.current;
    return () => { active.current = false; };
  }, [loc.key]);
  const save = async (body: SiteBody) => {
    const s = await api.post<Site>('/sites', body);
    api.assertCurrent();
    // 창을 닫아도 서버 저장은 끝날 수 있다. 목록 반영과 후속 화면 선택을 구분한다.
    const select = active.current;
    onDone(s, select);
    if (select) setSaved(s);
  };
  if (saved) return (
    <>
      <h3>사업장을 등록했습니다</h3>
      <p className="s"><b>{saved.name}</b>에 보고서나 조사 자료를 올릴 수 있습니다.</p>
      <div className="btns">
        <button className="ghost" onClick={ui.closeModal}>나중에</button>
        <Link className="primary" to={`/materials?site=${saved.id}&org=${saved.orgId}&add=DOCUMENT`} onClick={ui.closeModal}>문서 올리기</Link>
      </div>
    </>
  );
  return <><h3>사업장 등록</h3><SiteForm submitLabel="등록" onSubmit={save} /></>;
}

export function EditSiteModal({ s, onDone }: { s: SiteDetail; onDone: () => void }) {
  const ui = useUI();
  const api = useBoundApi();
  const save = async (body: SiteBody) => {
    await api.put(`/sites/${s.id}`, body);
    api.assertCurrent();
    ui.closeModal();
    ui.toast('사업장 정보를 저장했습니다. 진단 입력이 바뀌었다면 다시 진단하세요.');
    onDone();
  };
  return <><h3>사업장 수정</h3><SiteForm initial={s} submitLabel="저장" onSubmit={save} /></>;
}
