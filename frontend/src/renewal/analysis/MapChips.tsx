// 지도 위에 뜬 레이어 칩(기능명세 7행: 레이어 켜고 끄기). 자주 쓰는 것(보호지역 전체 · 고도 · 반경)은 칩으로 바로 두고,
// 보호지역 하나하나와 행정경계는 "레이어" 목록에서 켜고 끈다. 목록의 색 견본이 범례를 겸한다.

import { useEffect, useRef, useState } from 'react';
import { useMapView } from './scene';
import { MapLayersAll } from './MapLayersAll';
import { Icon } from '../components/Icon';
import { MAP_LAYER_TEXT as T } from '../copy/map';
import { RADII_KM } from '../lib/map';

export function MapChips() {
  const app = useMapView();
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const close = (e: MouseEvent) => { if (box.current && !box.current.contains(e.target as Node)) setOpen(false); };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);
  const onCount = app.mapLayers.filter(l => app.kindOn(l.code)).length;
  const toggle = (k: 'admin' | 'relief' | 'rings', label: string, sw: React.CSSProperties) => (
    <button className={`chip-tg ${app.layers[k] ? '' : 'off'}`} aria-pressed={app.layers[k]} onClick={() => app.setLayer(k)}><i style={sw} />{label}</button>
  );
  return (
    <div className="map-chips" ref={box}>
      <button className={`chip-tg layers-btn ${open ? 'open' : ''}`} aria-expanded={open} onClick={() => setOpen(o => !o)}>
        <Icon name="layers" size={16} />레이어<small>{onCount}/{app.mapLayers.length}</small><Icon name="chevron" size={14} /></button>
      <MapLayersAll on={onCount} total={app.mapLayers.length} disabled={app.mapLayersLoading || app.mapLayersError !== null} onChange={app.setAllKinds} />
      {toggle('relief', '고도', { background: 'linear-gradient(135deg,#6f7f73,#e8ecf2)' })}
      <button className={`chip-tg ${app.layers.satellite ? '' : 'off'}`} aria-pressed={app.layers.satellite} aria-busy={app.satelliteBusy}
        disabled={app.satelliteBusy} onClick={() => app.setSatellite(!app.layers.satellite)}>
        <i style={{ background: 'linear-gradient(135deg,#35523a,#8c7b55)' }} />{T.satellite}</button>
      {toggle('rings', `반경 ${RADII_KM.join(' · ')} km`, { border: '1.5px dashed #1a73e8', borderRadius: '50%' })}
      {open && <div className="layer-pop" role="dialog" aria-label="지도 레이어">
        <div className="lp-h"><b>지도 레이어</b><small>지도에 표시하는 색상</small></div>
        <div className="lp-list">
          {app.mapLayers.map(l => (
            <button key={l.code} className={app.kindOn(l.code) ? 'on' : ''} aria-pressed={app.kindOn(l.code)} onClick={() => app.setKind(l.code)}
              data-hint={[l.sensitiveType, l.source, l.refDate && `${l.refDate} 기준`].filter(Boolean).join(' · ') || undefined} data-hint-title={l.name} data-hint-side="">
              <i style={l.dashed ? { border: `1.5px dashed ${l.color}` } : { background: l.color }} /><span>{l.name}</span><em>{app.kindOn(l.code) ? '켜짐' : '꺼짐'}</em></button>
          ))}
          <button className={app.layers.admin ? 'on' : ''} aria-pressed={app.layers.admin} onClick={() => app.setLayer('admin')}>
            <i style={{ border: '1.5px dashed #8b95a1' }} /><span>행정경계</span><em>{app.layers.admin ? '켜짐' : '꺼짐'}</em></button>
        </div>
        {app.mapLayersLoading ? <p className="note" role="status">{T.loading}</p>
          : app.mapLayersError ? <p className="note" role="alert">{T.failed} <button type="button" className="linkbtn" onClick={() => app.retryMapLayers()}>{T.retry}</button></p>
          : !app.mapLayers.length && <p className="note">{T.empty}</p>}
        {app.layers.relief && <p className="note">지형의 높낮이를 음영으로 표시합니다. 출처: Copernicus DEM.</p>}
        {app.layers.satellite && <p className="note">{T.satelliteNote}</p>}
      </div>}
    </div>
  );
}
