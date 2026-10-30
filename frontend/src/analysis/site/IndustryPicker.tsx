// 업종 고르기(기능명세 12행): 한국표준산업분류(KSIC) 5자리 업종을 이름 · 코드로 찾는다.
// 기타 발전업처럼 발전원을 골라야 하는 업종이면 발전원도 고른다(진단이 그 발전원의 압력 수준을 쓴다).

import { useEffect, useRef, useState } from 'react';
import { api, ApiError, type DiagnosisReference, type IndustryHit } from '../../lib/api';
import { IndustryMappingInfo } from './IndustryMappingInfo';

export function IndustryOption({ hit, onPick }: { hit: IndustryHit; onPick: (hit: IndustryHit) => void }) {
  return <button type="button" role="option" aria-selected={false} onClick={() => onPick(hit)}>
    <b>{hit.code} · {hit.name}</b>
    <IndustryMappingInfo mapping={hit.industryMapping} compact />
    {hit.isicCodes && <small title={hit.isicNames ?? undefined}>압력 산정 근거(ISIC Rev.4) {hit.isicCodes}</small>}
    {hit.energyMode === 'select' && <small>발전원을 함께 고릅니다</small>}
  </button>;
}

export function IndustryPicker({ id, value, onChange, energy, onEnergy }: {
  id: string;
  value: IndustryHit | null;
  onChange: (v: IndustryHit | null) => void;
  energy: string | null;
  onEnergy: (code: string | null) => void;
}) {
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<IndustryHit[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [sources, setSources] = useState<DiagnosisReference['energySources']>([]);
  const timer = useRef(0);
  const seq = useRef(0);

  useEffect(() => {
    let live = true;
    api.get<DiagnosisReference>('/reference/diagnosis')
      .then(r => live && setSources(r.energySources))
      .catch(() => undefined); // 못 받으면 발전원 목록이 비어 고를 수 없다(업종 저장은 된다)
    return () => {
      live = false;
      clearTimeout(timer.current);
    };
  }, []);

  const search = (v: string) => {
    setQ(v);
    clearTimeout(timer.current);
    const my = ++seq.current; // 늦게 온 예전 검색 결과는 버린다
    if (!v.trim()) {
      setHits(null);
      setBusy(false);
      return;
    }
    setBusy(true);
    timer.current = window.setTimeout(async () => {
      try {
        const found = await api.get<IndustryHit[]>(`/reference/industries?q=${encodeURIComponent(v.trim())}`);
        if (my !== seq.current) return;
        setHits(found);
        setError(null);
      } catch (e) {
        if (my !== seq.current) return;
        setHits([]);
        setError(e instanceof ApiError ? `업종을 찾지 못했습니다. ${e.message}` : '업종을 찾지 못했습니다.');
      }
      setBusy(false);
    }, 250);
  };

  const pick = (h: IndustryHit) => {
    ++seq.current;
    onChange(h);
    onEnergy(null);
    setQ('');
    setHits(null);
  };

  return (
    <>
      <div className="field">
        <label htmlFor={id}>
          업종 <small>한국표준산업분류(KSIC) 5자리</small>
        </label>
        {value ? (
          <div className="ind-sel">
            <div>
              <b>{value.code} · {value.name}</b>
              {value.isicCodes && <small title={value.isicNames ?? undefined}>압력 산정 근거(ISIC Rev.4) {value.isicCodes}</small>}
            </div>
            <button type="button" className="mini" onClick={() => { onChange(null); onEnergy(null); }}>다시 고르기</button>
          </div>
        ) : (
          <>
            <input id={id} className="inp" placeholder="업종 이름이나 5자리 코드로 찾기 (예: 제철, 20111)" value={q} autoComplete="off"
              onChange={e => search(e.target.value)} onKeyDown={e => e.key === 'Enter' && e.preventDefault()} />
            {busy && <small className="hint">찾는 중…</small>}
            {!busy && hits && (hits.length ? (
              <div className="ind-hits" role="listbox" aria-label="업종 검색 결과">
                {hits.map(h => (
                  <IndustryOption key={h.code} hit={h} onPick={pick} />
                ))}
              </div>
            ) : (
              <small className="hint">{error ?? '찾는 업종이 없습니다. 다른 말이나 더 짧은 말로 찾아 주세요.'}</small>
            ))}
          </>
        )}
      </div>
      {value && <IndustryMappingInfo mapping={value.industryMapping} />}
      {value?.energyMode === 'select' && (
        <div className="field">
          <label htmlFor={`${id}-energy`}>발전원</label>
          {/* 발전원 목록이 늦게 와도 저장된 발전원이 골라진 채 보이게, 목록이 오면 다시 그린다 */}
          <select key={sources.length} id={`${id}-energy`} className="inp" value={energy ?? ''} onChange={e => onEnergy(e.target.value || null)}>
            <option value="">골라 주세요</option>
            {sources.map(s => <option key={s.code} value={s.code}>{s.name}</option>)}
          </select>
          <small className="hint">발전원을 고르면 그 발전원의 압력 수준으로 진단합니다.</small>
        </div>
      )}
      {value?.energyMode === 'auto' && <p className="hint">이 업종은 발전원이 정해져 있어 그 발전원의 압력 수준으로 진단합니다.</p>}
    </>
  );
}
