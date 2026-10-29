// 지도는 한 번만 만들고 계속 쓴다. 지도 화면을 나갔다 들어와도 다시 만들지 않는다.
// (MapLibre 를 지웠다 바로 다시 만들면 워커가 정리되는 중에 새 지도가 멈추는 문제가 있어서)
// 사업장 등록 양식의 작은 지도(PickerCtl)도 같은 까닭으로 하나를 만들어 양식을 열 때마다 옮겨 붙인다.

import { getVersion, setWorkerUrl } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { USE_MOCK } from '../api';
import { MapCtl } from './MapCtl';
import { PickerCtl } from './PickerCtl';
import { ObsMapCtl } from './ObsMapCtl';
import { obsMapSlot } from './obsMapSlot';
import type { ObservationPoint } from '../api';

// 지도 계산용 워커 파일 위치 (vite.config.ts 가 public/ 에 원본을 복사해 둔다).
// 버전을 붙여 MapLibre 를 올렸을 때 브라우저에 남은 옛 워커를 쓰지 않게 하고, 하위 경로에 배포해도 맞게 BASE_URL 기준으로
setWorkerUrl(new URL(`${import.meta.env.BASE_URL}maplibre-gl-worker.mjs?v=${getVersion()}`, location.href).href);

export { MapCtl, esc, type Layers, type MapHandlers, type Padding, type PickedRegion, type SitePin } from './MapCtl';
export { PickerCtl, type PickerDraw, type PickerHandlers } from './PickerCtl';
export { ObsMapCtl } from './ObsMapCtl';
export type { LngLat } from './geo';

let shared: { el: HTMLDivElement; ctl: MapCtl } | null = null;

/** host 안에 지도를 붙인다. 처음이면 만들고, 그다음부터는 만든 지도를 옮겨 붙인다 */
export function attachMap(host: HTMLElement): MapCtl {
  if (!shared) {
    const el = document.createElement('div');
    el.id = 'map';
    host.appendChild(el);
    // 가짜 API 로 개발할 때는 서버 타일(행정경계 · 보호지역 · 고도)을 부르지 않는다
    shared = { el, ctl: new MapCtl(el, !USE_MOCK) };
  } else {
    host.appendChild(shared.el);
    requestAnimationFrame(() => shared?.ctl.map.resize());
  }
  return shared.ctl;
}

export function detachMap() {
  shared?.el.remove();
}

let picker: { el: HTMLDivElement; ctl: PickerCtl } | null = null;

/** 사업장 등록 양식의 작은 지도를 host 안에 붙인다. 예전 양식에서 고른 지역 표시는 지운다 */
export function attachPicker(host: HTMLElement): PickerCtl {
  if (!picker) {
    const el = document.createElement('div');
    host.appendChild(el);
    picker = { el, ctl: new PickerCtl(el, !USE_MOCK) };
  } else {
    host.appendChild(picker.el);
    picker.ctl.setSelected(null);
  }
  return picker.ctl;
}

export function detachPicker() {
  if (!picker) return;
  picker.ctl.setHandlers({});
  picker.el.remove();
}

const obsSlot = obsMapSlot<ObsMapCtl>();
let obsEl: HTMLDivElement | null = null;

/**
 * 고객 프로젝트 상세의 관측 지점 지도를 host 안에 붙인다. 위 지도들과 같은 까닭으로 하나만 만들어 옮겨 붙인다.
 * 앞에 붙었던 프로젝트와 다르면 점 · 팝업을 지운다(obsMapSlot). 점은 showObsPoints 로 그 프로젝트 번호와 함께 찍는다
 */
export function attachObsMap(host: HTMLElement, projectId: number): ObsMapCtl {
  return obsSlot.attach(projectId, ctl => {
    if (!ctl || !obsEl) {
      obsEl = document.createElement('div');
      // host(.pick-map > div) 를 채운다. 크기를 주지 않으면 MapLibre 지도의 높이가 0 이 되어 지도 · 점이 안 보인다
      obsEl.style.cssText = 'position:absolute;inset:0';
      host.appendChild(obsEl);
      return new ObsMapCtl(obsEl, !USE_MOCK);
    }
    host.appendChild(obsEl);
    requestAnimationFrame(() => ctl.map.resize());
    return ctl;
  });
}

/** 지금 붙은 프로젝트의 지점만 찍는다(다른 프로젝트의 늦은 응답은 버린다) */
export function showObsPoints(projectId: number, points: ObservationPoint[]) {
  obsSlot.show(projectId, points);
}

export function detachObsMap() {
  obsEl?.remove();
}
