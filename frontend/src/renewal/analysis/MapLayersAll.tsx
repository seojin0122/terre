import { MAP_LAYER_TEXT as T } from '../copy/map';

export function allState(on: number, total: number): 'all' | 'some' | 'none' {
  if (!total || !on) return 'none';
  return on >= total ? 'all' : 'some';
}

interface Props {
  on: number;
  total: number;
  disabled: boolean;
  onChange: (on: boolean) => void;
}

/** 일부만 켜져 있으면 모두 켠다. 지도와 범례는 개별 토글과 같은 상태를 읽는다. */
export function MapLayersAll({ on, total, disabled, onChange }: Props) {
  const state = allState(on, total);
  return (
    <button type="button" className={`tg tg-all ${state}`} disabled={disabled || !total}
      aria-pressed={state === 'all' ? true : state === 'some' ? 'mixed' : false} onClick={() => onChange(state !== 'all')}>
      <i aria-hidden="true" />{T.all}
    </button>
  );
}
