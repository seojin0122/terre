import { MAP_LAYER_TEXT as T } from '../copy/map';

/** 켠 보호지역 레이어 수로 정하는 전체 상태. 목록이 비면 none */
// eslint-disable-next-line react-refresh/only-export-components
export function allState(on: number, total: number): 'all' | 'some' | 'none' {
  if (!total || !on) return 'none';
  return on >= total ? 'all' : 'some';
}

interface Props {
  on: number;
  total: number;
  /** 목록을 받는 중이거나 못 받았으면 누를 수 없다 */
  disabled: boolean;
  onChange: (on: boolean) => void;
}

/** 보호지역 레이어 전체 켜기 · 끄기. 다른 레이어 토글과 같은 모양에 강조색. 일부만 켜져 있으면 중간 상태, 누르면 모두 켠다 */
export function MapLayersAll({ on, total, disabled, onChange }: Props) {
  const state = allState(on, total);
  return (
    <button type="button" className={`tg tg-all ${state}`} disabled={disabled || !total}
      aria-pressed={state === 'all' ? true : state === 'some' ? 'mixed' : false} onClick={() => onChange(state !== 'all')}>
      <i />
      {T.all}
    </button>
  );
}
