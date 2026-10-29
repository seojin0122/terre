// 지도(현황) 오른쪽 패널: 고른 지역(여러 읍면동 함께 고르기), 지역 자연 현황 요약 · 보호종 카드(기능명세 8 · 11행),
// 기업 담당자의 사업장 목록 · 등록(9행)과 고른 사업장의 반경 안 집계 · 민감지역 내 · 근접(8 · 10행), 레이어 켜고 끄기(7행).

import type { CSSProperties } from 'react';
import { useAuth } from '../lib/auth';
import { RegionSummary } from './RegionSummary';
import { MapLayersAll } from './MapLayersAll';
import { MapLayersStatus } from './MapLayersStatus';
import { useMapView } from './scene';
import { SiteSection } from './site/SiteSection';

const LEVEL_NAME = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' } as const;

export function MapPanel() {
  const s = useMapView();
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
        <p>위 검색창에서 시군구 · 읍면동을 찾거나, 지도를 가까이 해서 읍면동을 눌러 주세요. 여러 읍면동을 함께 고를 수도 있습니다.</p>
      </div>
      <div className="panel-b">
        <section>
          <div className="lbl-row">
            <div className="lbl">고른 지역</div>
            <label className="multi-tg">
              <input type="checkbox" checked={s.multi} onChange={e => s.setMulti(e.target.checked)} />
              여러 읍면동 함께 고르기
            </label>
          </div>
          {many ? (
            <div className="rchips">
              {s.picked.map(x => (
                <span key={x.code} className="rchip">
                  {x.name}
                  <button type="button" aria-label={`${x.name} 빼기`} onClick={() => s.selectRegion(x, true)}>×</button>
                </span>
              ))}
            </div>
          ) : r ? (
            <div className="picked">
              <b>{r.fullName}</b>
              <small>{LEVEL_NAME[r.level]}</small>
            </div>
          ) : (
            <div className="empty-note">아직 고른 지역이 없습니다.</div>
          )}
          {s.multi && <p className="note">누르거나 검색한 읍면동을 더하고, 고른 곳을 다시 누르면 뺍니다. 읍면동끼리 20곳까지 함께 고를 수 있습니다.</p>}
          {!s.multi && r?.level === 'EMD' && <p className="note">Shift 를 누른 채 다른 읍면동을 누르면 함께 고를 수 있습니다.</p>}
          {s.notice && <p className="form-error" role="alert">{s.notice}</p>}
        </section>
        <RegionSummary />
        {/* 컨설턴트는 고객사를 고른 뒤 그 기업의 사업장을 다룬다(고객사 고르기가 생기면 붙인다) */}
        {corp && <SiteSection />}
        <section>
          <div className="lbl-row">
            <div className="lbl">레이어</div>
            <MapLayersAll on={s.mapLayers.filter(l => s.kindOn(l.code)).length} total={s.mapLayers.length}
              disabled={s.mapLayersLoading || s.mapLayersError !== undefined} onChange={s.setAllKinds} />
          </div>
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
      </div>
    </>
  );
}
