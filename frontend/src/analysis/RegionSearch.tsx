// 위쪽 검색줄: 시군구 · 읍면동 이름으로 찾아 그 지역으로 옮긴다(기능명세 6행. 주소 검색 · 지오코딩은 하지 않는다)

import { useEffect, useId, useRef, useState } from 'react';
import { api, ApiError, type RegionHit, type RegionLevel } from '../lib/api';
import { useMapView } from './scene';

const LEVEL_NAME: Record<RegionLevel, string> = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' };
const NO_HIT = '찾는 시군구 · 읍면동이 없어요. 이름을 줄여서(예: 해룡) 다시 찾아 보세요.';

export function RegionSearch() {
  const s = useMapView();
  const [q, setQ] = useState('');
  const [hits, setHits] = useState<RegionHit[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [open, setOpen] = useState(false);
  const [idx, setIdx] = useState(0);
  const timer = useRef(0);
  const seq = useRef(0);
  const box = useRef<HTMLDivElement>(null);
  const listId = useId();

  useEffect(() => {
    const close = (e: MouseEvent) => {
      if (!box.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);

  const search = (v: string) => {
    setQ(v);
    setIdx(0);
    clearTimeout(timer.current);
    if (!v.trim()) {
      ++seq.current; // 이미 보낸 검색이 늦게 와도 버린다
      setHits([]);
      setError(null);
      setOpen(false);
      return;
    }
    const my = ++seq.current;
    // 글자를 칠 때마다 부르지 않고, 잠깐 멈추면 부른다
    timer.current = window.setTimeout(async () => {
      try {
        const found = await api.get<RegionHit[]>(`/regions?q=${encodeURIComponent(v.trim())}`);
        if (my !== seq.current) return; // 늦게 온 예전 검색 결과는 버린다
        setHits(found);
        setError(null);
      } catch (e) {
        if (my !== seq.current) return;
        // 서버 오류를 '찾는 지역 없음'으로 보이지 않게 따로 알린다
        setHits([]);
        setError(e instanceof ApiError ? `검색하지 못했어요. ${e.message}` : '검색하지 못했어요.');
      }
      setOpen(true);
    }, 180);
  };

  const pick = (h: RegionHit) => {
    clearTimeout(timer.current);
    ++seq.current; // 고른 뒤에 늦게 온 검색 결과로 목록이 다시 열리지 않게
    setQ('');
    setHits([]);
    setOpen(false);
    s.selectRegion(h);
  };

  const r = s.region;
  return (
    <div className="rsearch" ref={box}>
      <label className="rsearch-box">
        <svg width="18" height="18" viewBox="0 0 18 18" aria-hidden="true">
          <circle cx="7.5" cy="7.5" r="5.5" fill="none" stroke="currentColor" strokeWidth="2" />
          <path d="M12 12l4.5 4.5" stroke="currentColor" strokeWidth="2" strokeLinecap="round" />
        </svg>
        <input
          value={q}
          placeholder="시군구 · 읍면동 이름으로 찾기"
          aria-label="행정구역 검색"
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={open}
          aria-controls={listId}
          aria-activedescendant={open && hits[idx] ? `${listId}-${idx}` : undefined}
          autoComplete="off"
          onChange={e => search(e.target.value)}
          onFocus={() => (hits.length || error) && setOpen(true)}
          onKeyDown={e => {
            if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
              e.preventDefault();
              if (!open && (hits.length || error)) setOpen(true);
              else setIdx(i => Math.max(0, Math.min(hits.length - 1, i + (e.key === 'ArrowDown' ? 1 : -1))));
            }
            // 목록이 닫혀 있으면(Esc) 보이지 않는 결과를 고르지 않는다
            if (e.key === 'Enter' && open && hits[idx]) pick(hits[idx]);
            if (e.key === 'Escape') setOpen(false);
          }}
        />
      </label>
      {open && (
        <div className="drop-list" id={listId} role="listbox" aria-label="검색 결과">
          {hits.length > 0 ? (
            hits.map((h, i) => (
              <button type="button" key={h.code} id={`${listId}-${i}`} role="option" aria-selected={i === idx} className={i === idx ? 'hl' : undefined} onClick={() => pick(h)}>
                <span>{h.fullName}</span>
                <small>{LEVEL_NAME[h.level]}</small>
              </button>
            ))
          ) : (
            <div className="empty">{error ?? NO_HIT}</div>
          )}
        </div>
      )}
      {r && (
        <span className="rsearch-picked">
          <b>{r.fullName}</b>
          <button type="button" aria-label="고른 지역 지우기" onClick={() => s.selectRegion(null)}>×</button>
        </span>
      )}
    </div>
  );
}
