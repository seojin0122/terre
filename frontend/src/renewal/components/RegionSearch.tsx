// 행정구역 검색(시군구 · 읍면동 이름). 주소를 좌표로 바꾸는 지오코딩은 쓰지 않는다(기능명세 6행).
// 고객 프로젝트 대상지(읍면동)와 사업장 등록의 지도 이동에 같이 쓴다.

import { useEffect, useRef, useState } from 'react';
import { api, type RegionHit } from '../lib/api';
import { latestOnly } from '../lib/latestOnly';

const LEVEL_NAME: Record<string, string> = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' };
/** 지역을 못 찾았을 때. 주소 검색(지오코딩)은 쓰지 않으므로 주소로는 찾을 수 없다고 알린다 */
export const NO_HIT = '검색 결과가 없습니다. 도로명이나 지번 대신 시군구 또는 읍면동 이름으로 검색하세요.';

export function RegionSearch({ id, label, level, value, onPick, placeholder = '시군구 · 읍면동 이름으로 찾기' }: {
  id: string; label?: string; level?: 'SGG' | 'EMD'; value?: RegionHit | null; onPick: (r: RegionHit) => void; placeholder?: string;
}) {
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<RegionHit[]>([]);
  const [open, setOpen] = useState(false);
  const [idx, setIdx] = useState(0);
  const timer = useRef(0);
  const latest = useRef(latestOnly()).current;
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const close = (e: MouseEvent) => { if (!box.current?.contains(e.target as Node)) setOpen(false); };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);
  const search = (v: string) => {
    setQ(v);
    // 새 응답을 기다리는 동안에는 이전 목록이 Enter 로 골리지 않게 강조를 뺀다
    setIdx(-1);
    clearTimeout(timer.current);
    const isLatest = latest.begin();
    if (!v.trim()) { setHits([]); setOpen(false); return; }
    timer.current = window.setTimeout(async () => {
      const r = await api.get<RegionHit[]>(`/regions?q=${encodeURIComponent(v.trim())}${level ? `&level=${level}` : ''}`).catch(() => [] as RegionHit[]);
      if (!isLatest()) return;
      setHits(level ? r.filter(h => h.level === level) : r);
      setIdx(0);
      setOpen(true);
    }, 180);
  };
  const pick = (h: RegionHit) => { latest.cancel(); setQ(''); setHits([]); setOpen(false); onPick(h); };
  return (
    <div className="field rsearch" ref={box}>
      {label && <label htmlFor={id}>{label}</label>}
      {value && <div className="rs-cur"><b>{value.fullName}</b><small>{LEVEL_NAME[value.level]}</small></div>}
      <input className="inp" id={id} value={q} placeholder={value ? '다른 지역 검색' : placeholder} autoComplete="off" aria-label={label ?? '행정구역 검색'}
        onChange={e => search(e.target.value)} onFocus={() => hits.length && setOpen(true)}
        onKeyDown={e => {
          if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); setIdx(i => Math.max(0, Math.min(hits.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1)))); }
          if (e.key === 'Enter' && hits[idx]) { e.preventDefault(); pick(hits[idx]); }
          // 목록만 닫는다. 대화상자까지 닫히지 않게 위로 올리지 않는다
          if (e.key === 'Escape') { if (open) e.stopPropagation(); setOpen(false); }
        }} />
      {open && <div className="drop-list on">
        {hits.length ? hits.map((h, i) => (
          <button key={h.code} type="button" className={i === idx ? 'hl' : ''} onClick={() => pick(h)}>
            <span>{h.fullName}</span><small>{LEVEL_NAME[h.level]}</small>
          </button>
        )) : <div className="empty">{level === 'EMD' ? '검색 결과가 없습니다. 읍면동 이름을 확인하세요.' : NO_HIT}</div>}
      </div>}
    </div>
  );
}
