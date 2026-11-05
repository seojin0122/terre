import { siteStatusText } from '../lib/siteStatus';
// 완성본 상단 검색줄의 배치. 검색·선택 경합 처리는 기존 컴포넌트를 사용한다.
import { useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router';
import { api, type RegionDetail } from '../lib/api';
import { RegionSearchBox } from './RegionSearchBox';
import { useMapView } from './scene';

export function RegionSearch() {
  const s = useMapView();
  const { pathname } = useLocation();
  const r = s.region;
  const parts = r && s.picked.length === 1 ? r.fullName.split(' ') : [];
  const [open, setOpen] = useState(false);
  const host = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const close = (e: MouseEvent) => { if (!host.current?.contains(e.target as Node)) setOpen(false); };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);
  const parent = async () => {
    const code = s.info.detail?.parentCode;
    if (r?.level !== 'EMD' || !code) return;
    try {
      const d = await api.get<RegionDetail>(`/regions/${encodeURIComponent(code)}`);
      s.selectRegion({ ...d, at: d.center });
    } catch { /* 현재 선택을 보존한다. 상세 오류는 기존 지역 요약에서 처리한다. */ }
  };
  return <>
    <div className="sb-wrap"><RegionSearchBox label="행정구역 검색" placeholder="시군구 · 읍면동 이름으로 찾기" onPick={h => s.selectRegion(h, s.multi)} /></div>
    {parts.length > 0 && <span className="pill-blue">{parts[0]}</span>}
    {r && s.picked.length === 1 && r.level !== 'SIDO' && <button type="button" className="pill-out" onClick={parent}>{parts[1]}</button>}
    {r && s.picked.length === 1 && r.level === 'EMD' && <span className="pill-out">{parts.slice(2).join(' ')}</span>}
    {s.picked.length > 1 && <span className="pill-blue">{r?.name}</span>}
    <label className="sb-multi" title="켜면 지도에서 누르는 읍면동을 더하거나 뺍니다(Shift 를 누른 채 눌러도 됩니다)">
      <input type="checkbox" aria-label="여러 읍면동 함께 고르기" checked={s.multi} onChange={e => s.setMulti(e.target.checked)} /> 여러 읍면동 함께 고르기
    </label>
    <div className="sb-wrap sb-site" ref={host}>
      {pathname === '/report' && <span className="site-context">지도에 표시할 사업장</span>}
      <button type="button" className="pill-out caret" title={s.sites.site?.name} aria-expanded={open} onClick={() => setOpen(v => !v)}><span>{s.sites.site?.name ?? '사업장 고르기'}</span></button>
      {open && <div className="drop-list right on"><div className="hd">사업장 {s.sites.sites?.length ?? 0}곳</div>
        {s.sites.listError ? <div className="empty" role="alert">사업장 목록을 받지 못했습니다.</div> : s.sites.sites === null ? <div className="empty">사업장 목록을 받는 중…</div> : !s.sites.sites.length ? <div className="empty">등록된 사업장이 없습니다</div> : s.sites.sites.map(x => <button type="button" key={x.id} className={x.id === s.sites.site?.id ? 'cur' : ''} onClick={() => { setOpen(false); s.sites.chooseSite(x.id); }}><span>{x.name}</span><small>{siteStatusText(x)}</small></button>)}
      </div>}
    </div>
  </>;
}
