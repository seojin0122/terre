// 관측 지점 지도는 하나만 만들어 프로젝트 상세를 열 때마다 옮겨 붙인다(index.ts). 그래서 지도에 찍힌 점이 어느 프로젝트 것인지 여기서 기억한다.
// 다른 프로젝트가 붙으면 점 · 팝업을 먼저 지운다. 그 프로젝트의 지점 조회가 실패해도 앞 프로젝트(다른 고객)의 위치가 남지 않게.
// 같은 프로젝트를 다시 붙이거나 다시 조회하는 동안에는 지우지 않는다(그 프로젝트 자신의 점이라서).
// maplibre 를 부르지 않아 Node 에서 검사할 수 있다(tests/projects.mock.test.mjs).

import type { ObservationPoint } from '../api';

/** 슬롯이 다루는 지도. ObsMapCtl 이 이 모양을 갖는다 */
export interface ObsMapView {
  show(points: ObservationPoint[]): void;
  clear(): void;
}

export interface ObsMapSlot<V extends ObsMapView> {
  /** host 에 붙일 때 그 프로젝트 번호를 함께 준다. 처음이면 만들고, 다른 프로젝트였으면 점을 지운다 */
  attach(projectId: number, mount: (view: V | null) => V): V;
  /** 지금 붙은 프로젝트의 점만 찍는다. 늦게 온 다른 프로젝트의 응답은 버린다 */
  show(projectId: number, points: ObservationPoint[]): void;
  /** 지금 붙은 프로젝트 번호(없으면 null) */
  owner(): number | null;
}

export function obsMapSlot<V extends ObsMapView>(): ObsMapSlot<V> {
  let view: V | null = null;
  let owner: number | null = null;
  return {
    attach(projectId, mount) {
      view = mount(view);
      if (owner !== projectId) view.clear();
      owner = projectId;
      return view;
    },
    show(projectId, points) {
      if (view && owner === projectId) view.show(points);
    },
    owner: () => owner,
  };
}
