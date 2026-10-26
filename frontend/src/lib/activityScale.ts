/** 규모 API는 string|null이다. 새 값은 ㎡ 문자열로 쓰고 같은 수치의 기존 원문은 보존한다. */
export type ScaleUnit = 'm2' | 'pyeong';
export type ScaleError = 'number' | 'tooSmall' | 'tooLong' | 'replacementRequired';
export interface ScaleDraft {
  original: string | null;
  baseline: bigint | null;
  legacy: boolean;
  replacing: boolean;
  deleting: boolean;
  unit: ScaleUnit;
  text: string;
  /** 0.0001㎡ 단위 정수. 표시 단위를 바꿔도 이 값은 재계산하지 않는다. */
  squareMetres: bigint | null;
  error: ScaleError | null;
}

const TICKS = 10000n;
const PYEONG_TICKS = 33058n; // 요청 기준: 1평 = 3.3058㎡ (400/121을 사용하지 않는다)
const MAX_LENGTH = 200; // SiteRequest @Size(max=200), scale_text VARCHAR(200)
const round = (n: bigint, d: bigint) => (n + d / 2n) / d;

function decimal(n: bigint, places: number): string {
  const base = 10n ** BigInt(places);
  const fraction = (n % base).toString().padStart(places, '0').replace(/0+$/, '');
  return `${n / base}${fraction ? `.${fraction}` : ''}`;
}

/** 부동소수점 오차 없이 소수 넷째 자리에서 한 번만 반올림한다. */
function parse(text: string, unit: ScaleUnit): { value: bigint | null; error: ScaleError | null; exact?: boolean } {
  const value = text.trim();
  if (!value) return { value: null, error: null };
  if (value.length > MAX_LENGTH) return { value: null, error: 'tooLong' };
  if (!/^(?:\d+(?:\.\d*)?|\.\d+)$/.test(value)) return { value: null, error: 'number' };
  const [whole, fraction = ''] = value.split('.');
  const n = BigInt((whole || '0') + fraction);
  const numerator = n * (unit === 'm2' ? TICKS : PYEONG_TICKS);
  const denominator = 10n ** BigInt(fraction.length);
  const ticks = round(numerator, denominator);
  // 양수 입력을 조용히 0으로 저장하지 않는다.
  if (n > 0n && ticks === 0n) return { value: null, error: 'tooSmall' };
  if (`${decimal(ticks, 4)} ㎡`.length > MAX_LENGTH) return { value: null, error: 'tooLong' };
  return { value: ticks, error: null, exact: numerator % denominator === 0n };
}

export function scaleSquareMetres(draft: ScaleDraft): string | null {
  return draft.squareMetres == null ? null : decimal(draft.squareMetres, 4);
}

export function createScaleDraft(original: string | null): ScaleDraft {
  const text = original?.trim() ?? '';
  // 기존 필드는 생산량도 받았다. 단위 없는 숫자를 면적으로 추측하지 않는다.
  const match = text.match(/^((?:\d+(?:\.\d*)?|\.\d+))\s*(㎡|m²|m2|평)$/i);
  const parsed = match ? parse(match[1], match[2] === '평' ? 'pyeong' : 'm2') : null;
  // 과거 고정밀 수치를 읽는 것만으로 반올림하지 않는다. 명시적으로 교체해야 한다.
  const baseline = parsed?.error == null && parsed?.exact ? parsed.value : null;
  return {
    original, baseline, legacy: !!text && baseline == null, replacing: false, deleting: false,
    unit: 'm2', text: baseline == null ? '' : decimal(baseline, 4), squareMetres: baseline, error: null,
  };
}

export function editScale(draft: ScaleDraft, text: string): ScaleDraft {
  if (draft.deleting) return draft;
  const parsed = parse(text, draft.unit);
  return {
    ...draft, text, squareMetres: parsed.value,
    error: parsed.error ?? (draft.legacy && draft.replacing && parsed.value == null ? 'replacementRequired' : null),
  };
}

export function changeScaleUnit(draft: ScaleDraft, unit: ScaleUnit): ScaleDraft {
  if (draft.deleting || (draft.error && draft.error !== 'replacementRequired') || unit === draft.unit || (draft.legacy && !draft.replacing)) return draft;
  const text = draft.squareMetres == null ? '' : unit === 'm2'
    ? decimal(draft.squareMetres, 4)
    : decimal(round(draft.squareMetres * 100000000n, PYEONG_TICKS), 8);
  return { ...draft, unit, text }; // 표시만 바꾼다. 환산된 표시를 다시 저장값에 곱하지 않는다.
}

export function replaceLegacyScale(draft: ScaleDraft): ScaleDraft {
  return { ...draft, replacing: true, deleting: false, unit: 'm2', text: '', squareMetres: null, error: 'replacementRequired' };
}

/** 명시적인 삭제 예약. 실제 저장은 제출할 때만 하며 취소를 위해 원문을 남긴다. */
export function deleteLegacyScale(draft: ScaleDraft): ScaleDraft {
  if (!draft.legacy) return draft;
  return { ...draft, replacing: false, deleting: true, text: '', squareMetres: null, error: null };
}

export function cancelScaleChange(draft: ScaleDraft): ScaleDraft {
  return createScaleDraft(draft.original);
}

export function scaleStorage(draft: ScaleDraft): string | null {
  if (draft.error) throw new Error(`Invalid activity scale: ${draft.error}`);
  if (draft.deleting) return null;
  if (draft.legacy && !draft.replacing) return draft.original;
  // DB는 문자열 차이로 입력 버전을 올린다. 단위 전환·같은 값 재입력은 원문을 유지한다.
  if (!draft.legacy && draft.squareMetres === draft.baseline) return draft.original;
  return draft.squareMetres == null ? null : `${decimal(draft.squareMetres, 4)} ㎡`;
}
