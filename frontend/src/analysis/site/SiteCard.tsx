// 고른 사업장 카드: 등록 값, 민감지역 내 · 근접 판정(기능명세 10행), 분석 반경 안 집계(8행).
// 진단 없이 지금 위치로 계산한 값이다. 자료가 없으면 0 이 아니라 '데이터 없음'으로 보인다.

import { useEffect, useRef } from 'react';
import { LoadError } from '../../components/LoadError';
import type { SiteNearby } from '../../lib/api';
import { useMapView } from '../scene';

const haText = (v: number) => `${v.toLocaleString('ko-KR', { maximumFractionDigits: 2 })} ha`;
const km2 = (v: number) => (v < 1 ? v.toFixed(2) : v < 100 ? v.toFixed(1) : Math.round(v).toLocaleString('ko-KR'));
/** 겹친 면적. 자료가 있는데 겹치지 않으면 0, 반올림하면 0 인 아주 작은 겹침은 "0.01 미만" */
const km2Cell = (v: number) => (v === 0 ? '0 km²' : v < 0.01 ? '0.01 km² 미만' : `${km2(v)} km²`);
const dist = (m: number) => (m < 1000 ? `${Math.round(m / 10) * 10} m` : `${(m / 1000).toFixed(1)} km`);
/** "순천만 습지보호지역(습지보호지역)". 이름이 곧 유형이면(백두대간보호지역) 한 번만 */
const areaName = (a: { name: string; kindName: string }) => (a.name === a.kindName ? a.name : `${a.name}(${a.kindName})`);

export function SiteCard() {
  const st = useMapView().sites;
  const s = st.site;
  const n = st.nearby;
  const ref = useRef<HTMLDivElement>(null);
  // 지도에서 사업장 점을 눌러 골랐을 때 카드가 패널 아래쪽에 묻히지 않게
  useEffect(() => {
    ref.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  }, [s?.id]);
  if (!s) return null;

  return (
    <div className="site-card" ref={ref}>
      <div className="site-card-h">
        <b>{s.name}</b>
        <button type="button" className="mini" onClick={() => st.chooseSite(null)}>닫기</button>
      </div>
      <dl className="kvs">
        <div>
          <dt>위치</dt>
          <dd>{s.regionName ?? '행정구역 밖(바다 등)'} · {s.lat.toFixed(4)} N, {s.lng.toFixed(4)} E</dd>
        </div>
        <div>
          <dt>면적</dt>
          <dd>{s.areaHa != null ? `${haText(s.areaHa)} (${km2(s.areaHa / 100)} km²)` : '입력 전'}{s.hasBoundary ? ' · 그린 영역' : ''}</dd>
        </div>
        <div>
          <dt>업종</dt>
          <dd>{s.industryCode ? `${s.industryCode} ${s.industryName ?? ''}` : '입력 전'}</dd>
        </div>
        {s.activityNote && (
          <div>
            <dt>활동 내용</dt>
            <dd>{s.activityNote}</dd>
          </div>
        )}
      </dl>
      {n.loading ? (
        <div className="empty-note">주변 보호지역 · 보호종을 집계하는 중…</div>
      ) : !n.data ? (
        <LoadError message={`주변 집계를 받지 못했습니다. ${n.error ?? ''}`} retryLabel="다시 받기" onRetry={n.retry} />
      ) : (
        <>
          <Judgement n={n.data} />
          <RadiusTable n={n.data} />
          <p className="src-line">출처: {n.data.sources.join(' · ')}</p>
        </>
      )}
    </div>
  );
}

/** 민감지역 내 · 근접 판정: 민감지역 안이면 '내', 판정 반경 안이면 '근접'. 거리 · 판정 반경 · 지역 유형을 함께 */
function Judgement({ n }: { n: SiteNearby }) {
  const km = n.coreRadiusM / 1000;
  if (!n.sensitiveLayer) {
    return (
      <div className="judge">
        <span className="lvb nd">민감지역 데이터 없음</span>
        <p className="note">보호지역 자료가 없거나 오래되어, 사업장이 민감지역 안 · 근처인지 알 수 없습니다.</p>
      </div>
    );
  }
  const inside = n.sensitiveAreas.find(a => a.inside);
  const near = inside ?? n.sensitiveAreas.filter(a => a.distanceM <= n.coreRadiusM).sort((a, b) => a.distanceM - b.distanceM)[0];
  return (
    <div className="judge">
      <div className="judge-h">
        <span className={`lvb ${inside ? 'hi' : near ? 'mid' : 'lo'}`}>
          {inside ? '민감지역 내' : near ? '민감지역 근접' : '민감지역 없음'}
        </span>
        <small>판정 반경 {km} km</small>
      </div>
      <p className="note">
        {inside
          ? `${areaName(inside)} 안에 있습니다.`
          : near
            ? `가장 가까운 민감지역은 ${areaName(near)}이고, ${dist(near.distanceM)} 떨어져 있습니다.`
            : `반경 ${km} km 안에 민감지역이 없습니다.`}
      </p>
    </div>
  );
}

/**
 * 분석 반경마다: 그 반경 안 보호지역 지정 건수 · 겹친 면적(같은 곳을 두 번 세지 않은 값) · 보호종 관측 기록 종 수.
 * 작은 반경의 종 수는 위치를 짐작하게 할 수 있어 보여 주지 않는다. 기록이 없어도 '없음'이 아니라 '기록 없음'이다
 */
function RadiusTable({ n }: { n: SiteNearby }) {
  const spMin = n.speciesMinRadiusM;
  return (
    <>
      <table className="radius-tbl">
        <thead>
          <tr>
            <th scope="col">반경</th>
            <th scope="col">보호지역</th>
            <th scope="col">겹친 면적</th>
            <th scope="col">보호종</th>
          </tr>
        </thead>
        <tbody>
          {n.radiiM.map(r => {
            const areas = n.protectedAreas.filter(a => a.distanceM <= r);
            const sp = n.species.find(x => x.radiusM === r);
            return (
              <tr key={r}>
                <th scope="row">{r / 1000} km</th>
                <td>{n.protectedLayer ? `${areas.length}건` : '데이터 없음'}</td>
                <td>{n.protectedLayer ? km2Cell((n.protectedUnionM2[String(r)] ?? 0) / 1e6) : '데이터 없음'}</td>
                <td>
                  {r < spMin ? '표시 안 함'
                    : !n.speciesLayer ? '데이터 없음'
                      : sp && sp.total ? `${sp.total}종${sp.grade1 ? ` (Ⅰ급 ${sp.grade1})` : ''}` : '기록 없음'}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      <p className="note">
        보호지역은 지정 건수이고, 겹친 면적은 같은 곳이 여러 제도로 지정돼도 한 번만 셉니다.
        {n.radiiM.some(r => r < spMin) && ` 보호종 수는 정확한 위치를 짐작할 수 없도록 반경 ${spMin / 1000} km부터 보여 드립니다.`}
      </p>
    </>
  );
}
