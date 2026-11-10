// 지도는 한 번만 만들고 계속 쓴다. 분석 화면을 나갔다 들어와도 다시 만들지 않아요.
// (MapLibre 를 지웠다 바로 다시 만들면 워커가 정리되는 중에 새 지도가 멈추는 문제가 있어서)

import { setWorkerUrl } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { MapCtl } from './MapCtl';
import { ObsMapCtl } from './ObsMapCtl';
import { PickerCtl } from './PickerCtl';

// 지도 계산용 워커 파일 위치 (vite.config.ts 가 public/ 에 원본을 복사해 둔다)
setWorkerUrl(`${location.origin}/maplibre-gl-worker.mjs`);

export { MapCtl, RADII_KM, setRadiiKm, esc, type Layers, type MapHandlers } from './MapCtl';
export { hexCells, hexFeature, type HexCellInput } from './hex';
export { PickerCtl, type LngLat, type PickerDraw } from './PickerCtl';
export { ObsMapCtl, type ObsPoint } from './ObsMapCtl';

let shared: { el: HTMLDivElement; ctl: MapCtl } | null = null;

export function attachMap(host: HTMLElement): MapCtl {
  if (!shared) {
    const el = document.createElement('div');
    el.id = 'map';
    host.appendChild(el);
    shared = { el, ctl: new MapCtl(el) };
  } else {
    host.appendChild(shared.el);
    requestAnimationFrame(() => shared?.ctl.map.resize());
  }
  return shared.ctl;
}

export function detachMap() {
  shared?.el.remove();
}

// 사업장 위치 고르기용 작은 지도도 같은 방법으로 하나만 만들어 계속 쓴다(대화상자를 열 때마다 붙였다 뗀다)
let picker: { el: HTMLDivElement; ctl: PickerCtl } | null = null;

export function attachPicker(host: HTMLElement): PickerCtl {
  if (!picker) {
    const el = document.createElement('div');
    el.className = 'pick-el';
    host.appendChild(el);
    picker = { el, ctl: new PickerCtl(el) };
  } else {
    host.appendChild(picker.el);
  }
  return picker.ctl;
}

export function detachPicker() {
  if (!picker) return;
  picker.ctl.onClick = null;
  picker.ctl.onMove = null;
  picker.ctl.clearRegion();
  picker.el.remove();
}

// 고객 프로젝트의 관측 지점 지도도 하나만 만들어 계속 쓴다(프로젝트 화면을 열 때마다 붙였다 뗀다)
let obs: { el: HTMLDivElement; ctl: ObsMapCtl } | null = null;

export function attachObsMap(host: HTMLElement): ObsMapCtl {
  if (!obs) {
    const el = document.createElement('div');
    el.style.cssText = 'position:absolute;inset:0';
    host.appendChild(el);
    obs = { el, ctl: new ObsMapCtl(el) };
  } else {
    host.appendChild(obs.el);
    requestAnimationFrame(() => obs?.ctl.map.resize());
  }
  return obs.ctl;
}

export function detachObsMap() {
  obs?.el.remove();
}
