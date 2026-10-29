import { useEffect, useRef } from 'react';
import { MAP_LAYER_TEXT as T } from '../copy/map';

/** 켠 보호지역 레이어 수로 정하는 전체 체크 상태. 목록이 비면 none */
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

/** 보호지역 레이어 전체 켜기 · 끄기. 일부만 켜져 있으면 중간 상태, 누르면 모두 켠다 */
export function MapLayersAll({ on, total, disabled, onChange }: Props) {
  const state = allState(on, total);
  const ref = useRef<HTMLInputElement>(null);
  // indeterminate 는 속성이 아니라 DOM 값이라 그릴 때마다 맞춘다
  useEffect(() => {
    if (ref.current) ref.current.indeterminate = state === 'some';
  }, [state]);
  return (
    <label className="multi-tg">
      <input ref={ref} type="checkbox" checked={state === 'all'} disabled={disabled || !total}
        onChange={() => onChange(state !== 'all')} />
      {T.all}
    </label>
  );
}
