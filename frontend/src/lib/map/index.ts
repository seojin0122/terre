// 지도는 한 번만 만들고 계속 쓴다. 지도 화면을 나갔다 들어와도 다시 만들지 않는다.
// (MapLibre 를 지웠다 바로 다시 만들면 워커가 정리되는 중에 새 지도가 멈추는 문제가 있어서)

import { getVersion, setWorkerUrl } from 'maplibre-gl';
import 'maplibre-gl/dist/maplibre-gl.css';
import { USE_MOCK } from '../api';
import { MapCtl } from './MapCtl';

// 지도 계산용 워커 파일 위치 (vite.config.ts 가 public/ 에 원본을 복사해 둔다).
// 버전을 붙여 MapLibre 를 올렸을 때 브라우저에 남은 옛 워커를 쓰지 않게 하고, 하위 경로에 배포해도 맞게 BASE_URL 기준으로
setWorkerUrl(new URL(`${import.meta.env.BASE_URL}maplibre-gl-worker.mjs?v=${getVersion()}`, location.href).href);

export { MapCtl, esc, type Layers, type MapHandlers, type Padding, type PickedRegion } from './MapCtl';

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
