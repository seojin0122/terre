// 지도(현황) 오른쪽 패널: 고른 지역과 레이어 켜고 끄기(기능명세 7행), 기업 담당자의 사업장 목록 · 등록(9행).
// 지역 자연 현황 요약 · 보호종 카드(8 · 11행)는 이 패널 아래에 이어 붙인다.

import type { CSSProperties } from 'react';
import { useAuth } from '../lib/auth';
import { useMapView } from './scene';
import { SiteSection } from './site/SiteSection';

const LEVEL_NAME = { SIDO: '시도', SGG: '시군구', EMD: '읍면동' } as const;

export function MapPanel() {
  const s = useMapView();
  const { me } = useAuth();
  const r = s.region;
  const toggle = (k: 'admin' | 'relief', label: string, swatch: CSSProperties) => (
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
          <span className="crumb">{r ? r.fullName.split(' ').join(' › ') : '행정구역을 골라 주세요'}</span>
        </div>
        <h1>{r ? `${r.name} 자연 현황` : '지역 자연 현황'}</h1>
        <p>위 검색창에서 시군구 · 읍면동을 찾거나, 지도를 가까이 해서 읍면동을 눌러 보세요.</p>
      </div>
      <div className="panel-b">
        <section>
          <div className="lbl">고른 지역</div>
          {r ? (
            <div className="picked">
              <b>{r.fullName}</b>
              <small>{LEVEL_NAME[r.level]}</small>
            </div>
          ) : (
            <div className="empty-note">아직 고른 지역이 없어요.</div>
          )}
        </section>
        <section>
          <div className="lbl">레이어</div>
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
          </div>
          {s.layers.relief && <p className="note">고도: 산과 골짜기를 그림자로 보여 줘요. (Copernicus DEM, 약 30 m)</p>}
        </section>
        {/* 컨설턴트는 고객사를 고른 뒤 그 기업의 사업장을 다룬다(고객사 고르기가 생기면 붙인다) */}
        {me?.role === 'CORP' && <SiteSection />}
      </div>
    </>
  );
}
