// 업종 고르기: 한국표준산업분류(KSIC) 5자리 업종을 이름·코드로 찾는다. 발전업처럼 발전원을 골라야 하는 업종이면 발전원도 고른다.

import { useEffect, useRef, useState } from 'react';
import { api, getReference, type IndustryHit, type Site } from '../lib/api';
import { Term } from '../lib/format';
import { latestOnly } from '../lib/latestOnly';
import { ENERGY_AUTO_NOTE, ENERGY_SELECT_HINT, IND_NONE, IND_SEARCH_HINT } from '../copy/diagnosis';
import { IndustryBadges } from './Diagnosis';
import { Spinner } from './Common';
import { IndustryMappingInfo } from './IndustryMappingInfo';

/** 사업장에 저장된 업종을 고르기 값으로. 예전 업종(KSIC 가 아님)이면 null 이라 다시 골라야 한다 */
export const industryOf = (s: Pick<Site, 'industryCode' | 'industryName' | 'industryScheme' | 'multiIsic' | 'energyMode'> | null | undefined): IndustryHit | null =>
  s?.industryCode && s.industryScheme === 'KSIC11'
    ? { code: s.industryCode, name: s.industryName ?? s.industryCode, isicCodes: null, isicNames: null, multiIsic: s.multiIsic, encoreRows: null, energyMode: s.energyMode }
    : null;

/** 압력 값이 ENCORE 활동 여러 개의 최댓값인지(발전원이 정해진 업종은 발전원 값을 쓴다) */
export const multiActivityOf = (h: IndustryHit) => (h.encoreRows ?? 0) >= 2 && h.energyMode !== 'auto';

export function IndustryPicker({ value, onChange, energy, onEnergy, disabled = false, id = 'ind' }: {
  value: IndustryHit | null; onChange: (v: IndustryHit | null) => void;
  energy: string | null; onEnergy: (code: string | null) => void; disabled?: boolean; id?: string;
}) {
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<IndustryHit[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [info, setInfo] = useState<IndustryHit | null>(null);
  const [sources, setSources] = useState<{ code: string; name: string }[]>([]);
  const timer = useRef(0);
  const latest = useRef(latestOnly()).current;

  useEffect(() => { getReference().then(r => setSources(r.energySources ?? [])).catch(() => undefined); }, []);
  useEffect(() => () => clearTimeout(timer.current), []);
  // 저장된 업종은 국제 업종(ISIC) 연결까지 찾아 채워 보여 준다
  useEffect(() => {
    if (!value || value.isicCodes != null) return;
    let live = true;
    api.get<IndustryHit[]>(`/reference/industries?q=${encodeURIComponent(value.code)}`)
      .then(r => { const h = r.find(x => x.code === value.code); if (live && h) setInfo(h); }).catch(() => undefined);
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value?.code]);

  const search = (v: string) => {
    setQ(v);
    clearTimeout(timer.current);
    const isLatest = latest.begin();
    if (!v.trim()) { setHits(null); setBusy(false); return; }
    setBusy(true);
    timer.current = window.setTimeout(async () => {
      const r = await api.get<IndustryHit[]>(`/reference/industries?q=${encodeURIComponent(v.trim())}`).catch(() => [] as IndustryHit[]);
      if (isLatest()) { setHits(r); setBusy(false); }
    }, 250);
  };
  const pick = (h: IndustryHit) => { latest.cancel(); setBusy(false); setInfo(h); onChange(h); onEnergy(null); setQ(''); setHits(null); };
  const shown = value && info?.code === value.code ? info : value;

  return (
    <>
      <div className="field"><label htmlFor={id}>업종 <small>한국표준산업분류(KSIC)</small> <Term k="KSIC" /></label>
        {shown ? (
          <div className="ind-sel">
            <div><b>{shown.code} · {shown.name}</b>
              <IndustryBadges multiIsic={shown.multiIsic} multiActivity={multiActivityOf(shown)} /></div>
            {!disabled && <button className="mini" onClick={() => { onChange(null); onEnergy(null); }}>업종 변경</button>}
          </div>
        ) : disabled ? <div className="inp ro">입력 전</div> : <>
          <input id={id} className="inp" placeholder={IND_SEARCH_HINT} value={q} autoComplete="off" onChange={e => search(e.target.value)} />
          {busy && <small className="hint"><Spinner />검색 중…</small>}
          {!busy && hits && (hits.length ? (
            <div className="ind-hits" role="listbox" aria-label="업종 검색 결과">
              {hits.map(h => (
                <button key={h.code} role="option" aria-selected={false} onClick={() => pick(h)}>
                  <b>{h.code} · {h.name}</b>
                  <IndustryMappingInfo mapping={h.industryMapping} compact />
                  {h.energyMode === 'select' && <small>발전원 선택 필요</small>}
                  <IndustryBadges multiIsic={h.multiIsic} multiActivity={multiActivityOf(h)} />
                </button>
              ))}
            </div>
          ) : <small className="hint">{IND_NONE}</small>)}
        </>}
      </div>
      {shown && <IndustryMappingInfo mapping={shown.industryMapping} />}
      {shown?.energyMode === 'select' && <div className="field"><label htmlFor={`${id}-energy`}>발전원</label>
        <select id={`${id}-energy`} className="sel" value={energy ?? ''} disabled={disabled} onChange={e => onEnergy(e.target.value || null)}>
          <option value="">발전원 선택</option>{sources.map(s => <option key={s.code} value={s.code}>{s.name}</option>)}
        </select>
        <small className="hint">{ENERGY_SELECT_HINT}</small></div>}
      {shown?.energyMode === 'auto' && <p className="note">{ENERGY_AUTO_NOTE}</p>}
    </>
  );
}
