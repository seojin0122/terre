// 사업장 위치 · 영역 고르기(기능명세 9행): "점으로 지정"은 지도를 한 번 눌러 위치를, "영역 그리기"는 꼭짓점을 찍고 첫 점을 다시 누르거나 "완료"로 다각형을 닫는다.
// "원 그리기"는 가운데와 둘레를 한 번씩 눌러 원을 만들고, 저장할 때는 다각형(폴리곤)으로 보낸다.

import type { Polygon } from 'geojson';
import { useEffect, useRef, useState } from 'react';
import type { Area, BBox, RegionLevel } from '../../lib/api';
import { attachPicker, detachPicker, type LngLat, type PickerCtl } from '../../lib/map';
import { circle, distKm } from '../../lib/map/geo';

type Mode = 'point' | 'area' | 'circle';

/** 지역 찾기 · 차례 고르기로 고른 곳. n 이 바뀔 때마다(같은 곳을 다시 골라도) 그 지역 전체가 보이게 맞춘다 */
export interface Focus {
  code: string;
  level: RegionLevel;
  bbox: BBox;
  n: number;
}

const MODES: [Mode, string][] = [['point', '점으로 지정'], ['area', '영역 그리기'], ['circle', '원 그리기']];
const km = (v: number) => (v < 1 ? `${Math.round(v * 1000)} m` : `${v.toFixed(2)} km`);

/** 꼭짓점으로 닫은 영역(첫 좌표를 끝에 한 번 더)과 그 가운데(꼭짓점 평균) */
const closeRing = (vs: LngLat[]): [Area, LngLat] => [
  { type: 'Polygon', coordinates: [[...vs, vs[0]]] },
  [vs.reduce((a, v) => a + v[0], 0) / vs.length, vs.reduce((a, v) => a + v[1], 0) / vs.length],
];

export function SiteMapPicker({ point, area, focus, onPoint, onArea }: {
  /** 지금 위치 [경도, 위도] */
  point: LngLat | null;
  /** 다 그린 영역 */
  area: Area | null;
  focus: Focus | null;
  onPoint: (p: LngLat) => void;
  /** 영역을 닫았을 때(center = 꼭짓점 평균 또는 원의 가운데) 또는 지웠을 때(null) */
  onArea: (a: Area | null, center: LngLat | null) => void;
}) {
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
    // 크기가 정해진 뒤에 처음 위치를 맞춘다. 처음 붙일 때만(그 뒤 점을 찍을 때마다 지도가 움직이지 않게)
    const raf = requestAnimationFrame(() => c.fit(point, area));
    return () => {
      cancelAnimationFrame(raf);
      detachPicker();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 누른 자리를 지금 방법대로 처리한다
  useEffect(() => {
    if (!ctl) return;
    const onClick = (p: LngLat) => {
      if (mode === 'point') {
        onPoint(p);
        if (area) onArea(null, null);
      } else if (area) {
        // 이미 그린 영역이 있으면 '지우기' 전까지 새로 찍지 않는다
      } else if (mode === 'area') {
        // 첫 점을 다시 누르면(3개 이상일 때) 영역을 닫는다. 다른 꼭짓점 위를 누르면 점을 더하지 않는다(같은 자리 꼭짓점 · 선이 겹치는 영역을 막는다)
        const hit = verts.findIndex(v => ctl.near(p, v));
        if (hit === 0 && verts.length >= 3) {
          onArea(...closeRing(verts));
          setVerts([]);
        } else if (hit < 0) {
          setVerts([...verts, p]);
        }
      } else if (!center) {
        setCenter(p);
        setRadius(0);
      } else {
        const r = distKm(center, p);
        if (r < 0.01) return; // 10 m 보다 작은 원은 실수로 보고 무시한다
        onArea({ type: 'Polygon', coordinates: [circle(center, r)] }, center);
        setCenter(null);
        setRadius(0);
      }
    };
    const onMove = mode === 'circle' && center ? (p: LngLat) => setRadius(distKm(center, p)) : undefined;
    ctl.setHandlers({ onClick, onMove });
  }, [ctl, mode, area, verts, center, onPoint, onArea]);

  useEffect(() => {
    const preview: Polygon | null = center && radius > 0 ? { type: 'Polygon', coordinates: [circle(center, radius)] } : null;
    ctl?.draw({ point, vertices: mode === 'area' ? verts : center ? [center] : [], area, preview, closable: mode === 'area' && verts.length >= 3 });
  }, [ctl, point, verts, area, mode, center, radius]);

  useEffect(() => {
    if (ctl && focus) ctl.focusRegion(focus);
  }, [ctl, focus]);

  const finish = () => {
    if (verts.length < 3) return;
    onArea(...closeRing(verts));
    setVerts([]);
  };
  const reset = () => {
    setVerts([]);
    setCenter(null);
    setRadius(0);
  };
  const clear = () => {
    reset();
    if (area) onArea(null, null);
  };
  const choose = (m: Mode) => {
    setMode(m);
    reset();
  };

  const hint = area
    ? mode === 'point'
      ? '지도를 누르면 그 자리가 위치가 되고, 그린 영역은 지워집니다.'
      : '영역을 그렸습니다. 다시 그리려면 "지우기"를 눌러 주세요.'
    : mode === 'area'
      ? `지도를 눌러 꼭짓점을 찍고, 3개 이상 찍으면 첫 점을 다시 누르거나 "완료"를 눌러 주세요. 선이 서로 겹치지 않게 그려 주세요. (찍은 점 ${verts.length}개)`
      : mode === 'circle'
        ? center
          ? `반지름 ${km(radius)} · 원 둘레가 될 곳을 눌러 주세요.`
          : '원의 가운데를 누른 뒤, 원 둘레가 될 곳을 한 번 더 눌러 주세요.'
        : '지역을 찾아 지도를 옮긴 뒤, 지도를 눌러 사업장 위치를 찍어 주세요.';

  return (
    <div className="pick-wrap">
      <div className="pick-bar">
        <div className="seg" role="group" aria-label="위치 정하는 방법">
          {MODES.map(([m, label]) => (
            <button type="button" key={m} className={mode === m ? 'on' : undefined} aria-pressed={mode === m} onClick={() => choose(m)}>
              {label}
            </button>
          ))}
        </div>
        <span className="grow" />
        {mode === 'area' && !area && (
          <>
            <button type="button" className="mini" disabled={verts.length < 3} onClick={finish}>완료</button>
            <button type="button" className="mini" disabled={!verts.length} onClick={() => setVerts(v => v.slice(0, -1))}>한 점 취소</button>
          </>
        )}
        {(area || verts.length > 0 || center) && <button type="button" className="mini" onClick={clear}>지우기</button>}
      </div>
      <div className="pick-map" ref={host} role="application" aria-label="사업장 위치 지도" />
      <p className="pick-hint">{hint}</p>
    </div>
  );
}
