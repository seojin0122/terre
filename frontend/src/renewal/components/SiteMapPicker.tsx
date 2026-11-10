// 사업장 위치 · 영역 고르기(지도): "점으로 지정"은 지도를 한 번 눌러 위치를, "영역 그리기"는 꼭짓점을 찍고 "완료"로 다각형을 닫는다.
// "원 그리기"는 가운데와 둘레를 한 번씩 눌러 원을 만들고, 저장할 때는 다각형(기능명세 9행 '폴리곤')으로 보낸다.
// 지도 라이브러리(MapLibre)가 커서 이 파일은 필요할 때만 따로 받는다(SiteForm 의 lazy).

import { useEffect, useRef, useState } from 'react';
import { attachPicker, detachPicker, type LngLat, type PickerCtl } from '../lib/map';
import { circle, distKm } from '../lib/map/geo';
import { CIRCLE_HINT, DRAW_HINT, POINT_HINT, POINT_OVER_AREA } from '../copy/diagnosis';

export type Area = GeoJSON.Polygon | GeoJSON.MultiPolygon;
type Mode = 'point' | 'area' | 'circle';

export interface MapPickProps {
  /** 지금 위치 [경도, 위도] */
  point: LngLat | null;
  /** 그린 영역 */
  area: Area | null;
  /** 지역 찾기로 고른 곳. 바뀔 때마다 그 지역 전체가 보이게 맞춘다 */
  focus: { code: string; level: string; bbox: number[]; n: number } | null;
  onPoint: (lng: number, lat: number) => void;
  /** 영역을 닫았거나(center = 꼭짓점 평균 또는 원의 가운데) 지웠을 때(null) */
  onArea: (a: Area | null, center: LngLat | null) => void;
}

const km = (v: number) => (v < 1 ? `${Math.round(v * 1000)} m` : `${v.toFixed(2)} km`);

export default function SiteMapPicker({ point, area, focus, onPoint, onArea }: MapPickProps) {
  const host = useRef<HTMLDivElement>(null);
  const [ctl, setCtl] = useState<PickerCtl | null>(null);
  const [mode, setMode] = useState<Mode>(area ? 'area' : 'point');
  const [verts, setVerts] = useState<LngLat[]>([]);
  // 원: 가운데를 누른 뒤 마우스 위치까지가 반지름
  const [center, setCenter] = useState<LngLat | null>(null);
  const [radius, setRadius] = useState(0);

  useEffect(() => {
    if (!host.current) return;
    const c = attachPicker(host.current);
    setCtl(c);
    const raf = requestAnimationFrame(() => c.fit(point, area));
    return () => { cancelAnimationFrame(raf); detachPicker(); };
    // 처음 붙일 때만 맞춘다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (!ctl) return;
    ctl.setHandlers((lng, lat) => {
      if (mode === 'point') {
        onPoint(lng, lat);
        if (area) onArea(null, null);
      } else if (mode === 'area') {
        if (!area) setVerts(v => [...v, [lng, lat]]);
      } else if (!area) {
        if (!center) { setCenter([lng, lat]); setRadius(0); return; }
        const r = distKm(center, [lng, lat]);
        if (r < 0.01) return;
        onArea({ type: 'Polygon', coordinates: [circle(center, r, 64)] }, center);
        setCenter(null); setRadius(0);
      }
    }, mode === 'circle' && center ? (lng, lat) => setRadius(distKm(center, [lng, lat])) : null);
  }, [ctl, mode, area, center, onPoint, onArea]);

  const preview: GeoJSON.Polygon | null = center && radius > 0 ? { type: 'Polygon', coordinates: [circle(center, radius, 64)] } : null;
  useEffect(() => { ctl?.draw({ point, vertices: mode === 'area' ? verts : center ? [center] : [], area, preview }); },
    // preview 는 center · radius 로 정해진다
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [ctl, point, verts, area, mode, center, radius]);
  useEffect(() => { if (ctl && focus) ctl.focusRegion(focus); }, [ctl, focus]);

  const finish = () => {
    if (verts.length < 3) return;
    const c: LngLat = [verts.reduce((a, v) => a + v[0], 0) / verts.length, verts.reduce((a, v) => a + v[1], 0) / verts.length];
    onArea({ type: 'Polygon', coordinates: [[...verts, verts[0]]] }, c);
    setVerts([]);
  };
  const clear = () => { setVerts([]); setCenter(null); setRadius(0); if (area) onArea(null, null); };
  const choose = (m: Mode) => { setMode(m); setVerts([]); setCenter(null); setRadius(0); };
  const hint = area
    ? (mode === 'point' ? POINT_OVER_AREA : '영역 지정 완료. 다시 그리려면 "영역 지우기"를 누르세요.')
    : mode === 'area' ? `${DRAW_HINT} 찍은 점 ${verts.length}개`
      : mode === 'circle' ? (center ? `반지름: ${km(radius)}. 원 둘레가 될 곳을 누르세요.` : CIRCLE_HINT)
        : POINT_HINT;

  return (
    <div className="pick-wrap">
      <div className="pick-bar">
        <div className="seg" role="group" aria-label="위치 정하는 방법">
          <button className={mode === 'point' ? 'on' : ''} onClick={() => choose('point')}>점으로 지정</button>
          <button className={mode === 'area' ? 'on' : ''} onClick={() => choose('area')}>영역 그리기</button>
          <button className={mode === 'circle' ? 'on' : ''} onClick={() => choose('circle')}>원 그리기</button>
        </div>
        <span className="grow" />
        {mode === 'area' && !area && <>
          <button className="mini" disabled={verts.length < 3} onClick={finish}>완료</button>
          <button className="mini" disabled={!verts.length} onClick={() => setVerts(v => v.slice(0, -1))}>한 점 취소</button>
        </>}
        {(area || verts.length > 0 || center) && <button className="mini" onClick={clear}>영역 지우기</button>}
      </div>
      <div className="pick-map" ref={host} aria-label="사업장 위치 지도" />
      <p className="pick-hint">{hint}</p>
    </div>
  );
}
