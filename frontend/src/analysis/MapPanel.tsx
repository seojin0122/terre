// 지도(현황) 오른쪽 패널: 고른 지역(여러 읍면동 함께 고르기), 지역 자연 현황 요약 · 보호종 카드(기능명세 8 · 11행),
// 기업 담당자의 사업장 목록 · 등록(9행)과 고른 사업장의 반경 안 집계 · 민감지역 내 · 근접(8 · 10행), 레이어 켜고 끄기(7행).

import { useState, type CSSProperties } from 'react';
import { Link, useSearchParams } from 'react-router';
import { journeySearch } from '../lib/journey';
import { SiteModal } from './site/SiteForm';
import { useAuth } from '../lib/auth';
import { RegionSummary } from './RegionSummary';
import { MapLayersAll } from './MapLayersAll';
import { MapLayersStatus } from './MapLayersStatus';
import { useMapView } from './scene';
import { SiteSection } from './site/SiteSection';


export function MapPanel() {
  const s = useMapView();
  const [sp] = useSearchParams();
  const [adding, setAdding] = useState(false);
  const { me } = useAuth();
  const corp = me?.role === 'CORP';
  const r = s.region;
  const many = s.picked.length > 1;
  const toggle = (k: 'admin' | 'relief' | 'rings', label: string, swatch: CSSProperties) => (
    <button type="button" className={`tg${s.layers[k] ? '' : ' off'}`} aria-pressed={s.layers[k]} onClick={() => s.setLayer(k)}>
      <i style={swatch} />
      {label}
    </button>
  );
  return (
    <>
      <div className="panel-h">
        <div className="k">
          <span className="badge">지도(현황)</span>
          <span className="crumb">{many ? `읍면동 ${s.picked.length}곳` : r ? r.fullName.split(' ').join(' › ') : '행정구역을 골라 주세요'}</span>
        </div>
        <h1>{r ? `${r.name} 자연 현황` : '지역 자연 현황'}</h1>
        <p>위에서 행정구역을 찾거나 지도에서 읍면동을 눌러 보세요. 여러 읍면동을 함께 고를 수 있습니다.</p>
      </div>
      <div className="panel-b">
        {s.notice && <p className="form-error" role="alert">{s.notice}</p>}
        {!r && <div className="empty-note">위 검색창에서 시군구 · 읍면동을 찾거나 지도에서 읍면동을 눌러 주세요.</div>}
        <RegionSummary />
        <section>
          <div className="lbl layer-controls-head"><span>레이어</span><MapLayersAll on={s.mapLayers.filter(l => s.kindOn(l.code)).length} total={s.mapLayers.length}
              disabled={s.mapLayersLoading || s.mapLayersError !== undefined} onChange={s.setAllKinds} /></div>
          <div className="toggles">
            {toggle('admin', '행정경계', { border: '1.5px dashed #6b7280' })}
            {toggle('relief', '고도(음영기복)', { background: 'linear-gradient(135deg,#8b929c,#e3e6eb)' })}
            {s.mapLayers.map(l => (
              <button type="button" key={l.code} className={`tg${s.kindOn(l.code) ? '' : ' off'}`} aria-pressed={s.kindOn(l.code)}
                onClick={() => s.setKind(l.code)} title={[l.sensitiveType, l.source, l.refDate && `${l.refDate} 기준`].filter(Boolean).join(' · ') || undefined}>
                <i style={l.dashed ? { border: `1.5px dashed ${l.color}` } : { background: l.color }} />
                {l.name}
              </button>
            ))}
            {corp && toggle('rings', '사업장 반경', { border: '1.5px dashed #1e80fd', borderRadius: '50%' })}
          </div>
          <MapLayersStatus loading={s.mapLayersLoading} error={s.mapLayersError} empty={!s.mapLayers.length}
            onRetry={s.retryMapLayers} />
          {s.layers.relief && <p className="note">고도: 산과 골짜기를 그림자로 보여 줍니다. (Copernicus DEM, 약 30 m)</p>}
        </section>
        {corp && <SiteSection />}
      </div>
      <div className="panel-f">{s.sites.site ? <Link className="primary" to={'/diagnosis' + journeySearch(sp, '/diagnosis')}>{s.sites.site.name} 진단하기 →</Link> : corp ? <button type="button" className="primary" onClick={() => setAdding(true)}>사업장 등록하기</button> : null}</div>
      {adding && <SiteModal onClose={() => setAdding(false)} onSaved={site => { s.sites.chooseSite(site.id, site); s.sites.reload(); setAdding(false); }} />}
    </>
  );
}
