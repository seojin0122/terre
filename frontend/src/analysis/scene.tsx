// 지도 화면의 상태와 동작: 레이어 켜고 끄기, 지역 고르기(검색 · 지도에서 읍면동 누르기).
// 지도(MapCtl)는 하나를 계속 쓰고, 이 상태가 바뀔 때 지도에 알린다.

import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { api, type MapLayers } from '../lib/api';
import type { Layers, MapCtl, PickedRegion } from '../lib/map';
import { pad } from './layout';

const NO_LAYERS: MapLayers = { revision: '', layers: [] };
const INITIAL_LAYERS: Layers = { admin: true, relief: false, kinds: {} };

function useMapState(map: MapCtl) {
  const [layers, setLayersState] = useState<Layers>(INITIAL_LAYERS);
  // 보호지역 레이어 목록은 관리자 레이어 설정(공개 레이어, 등록 순서)에서 받는다. 못 받으면 보호지역 토글이 없다
  const [registry, setRegistry] = useState<MapLayers>(NO_LAYERS);
  const [region, setRegion] = useState<PickedRegion | null>(null);

  /** 지역 고르기: 강조 · 이름표, 검색 결과처럼 범위가 있으면 그곳으로 옮긴다. null 이면 지운다 */
  const selectRegion = useCallback((r: PickedRegion | null) => {
    setRegion(r);
    map.showRegion(r, pad());
  }, [map]);

  // 지도는 화면을 나갔다 와도(다른 메뉴 · 다른 계정) 그대로 남아 있다. 이 화면의 상태는 처음 값으로 시작하므로
  // 들어올 때 지도도 처음 값으로 맞춘다(켜 둔 고도 음영 · 예전에 고른 지역 강조가 남지 않게)
  useEffect(() => {
    map.setLayers(INITIAL_LAYERS);
    map.showRegion(null);
  }, [map]);

  useEffect(() => {
    map.setHandlers({ onRegionClick: selectRegion });
    map.setPadding(pad);
  }, [map, selectRegion]);

  useEffect(() => {
    api.get<MapLayers>('/layers').then(setRegistry).catch(() => setRegistry(NO_LAYERS));
  }, []);
  useEffect(() => {
    map.setRegistry(registry);
  }, [map, registry]);

  const apply = (next: Layers) => {
    setLayersState(next);
    map.setLayers(next);
  };
  const setLayer = (k: 'admin' | 'relief') => apply({ ...layers, [k]: !layers[k] });
  /** 보호지역 레이어 하나가 켜져 있는지(처음 값은 그 레이어의 '처음에 켜기') */
  const kindOn = (code: string) => layers.kinds[code] ?? registry.layers.find(l => l.code === code)?.defaultOn ?? false;
  const setKind = (code: string) => apply({ ...layers, kinds: { ...layers.kinds, [code]: !kindOn(code) } });

  return { map, layers, setLayer, mapLayers: registry.layers, kindOn, setKind, region, selectRegion };
}

export type MapState = ReturnType<typeof useMapState>;
const Ctx = createContext<MapState | null>(null);

export function MapProvider({ map, children }: { map: MapCtl; children: ReactNode }) {
  const s = useMapState(map);
  return <Ctx.Provider value={s}>{children}</Ctx.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useMapView(): MapState {
  const s = useContext(Ctx);
  if (!s) throw new Error('useMapView 는 MapProvider 안에서만 쓸 수 있어요');
  return s;
}
