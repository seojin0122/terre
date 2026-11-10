import type { Layers } from '../lib/map';

/** 공개 목록의 보호지역만 바꾼다. 경계·고도·반경과 목록 밖 설정은 유지한다. */
export function setAllProtectedLayers(layers: Layers, codes: readonly string[], on: boolean): Layers {
  return { ...layers, kinds: { ...layers.kinds, ...Object.fromEntries(codes.map(code => [code, on])) } };
}
