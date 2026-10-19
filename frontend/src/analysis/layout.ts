// 지도 화면 배치: 좁은 화면 기준과, 지도를 옮길 때 패널 · 검색줄에 가리지 않게 비워 둘 자리

import type { Padding } from '../lib/map';

/** 이만큼 좁으면 패널이 지도 아래쪽에 깔린다(접기 없음) */
export const NARROW = 980;

/** 지도에서 패널 · 검색줄에 가리지 않게 비워 둘 자리 */
export function pad(): Padding {
  const el = document.getElementById('panel');
  const narrow = innerWidth <= NARROW;
  const folded = !narrow && !!el?.classList.contains('folded');
  const panel = el && !folded ? el.getBoundingClientRect() : undefined;
  const map = document.getElementById('map')?.getBoundingClientRect();
  return narrow
    ? { top: 24, bottom: Math.min((panel?.height ?? 0) + 20, Math.max(20, (map?.height ?? innerHeight) - 160)), left: 24, right: 24 }
    : { top: 40, bottom: 40, left: 40, right: folded ? 40 : (panel?.width ?? 400) + 40 };
}
