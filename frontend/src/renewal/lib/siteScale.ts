export type ScaleUnit = 'm2' | 'pyeong';

const M2_TICKS = 10000n;
const PYEONG_TICKS = 33058n; // 1평 = 3.3058㎡. 역환산도 같은 값을 사용한다.

/** 소수 4자리에서 반올림해 서버의 numeric(18,4)와 맞춘다. */
export function scaleToM2(input: string, unit: ScaleUnit): number | null {
  const value = input.trim();
  if (!value) return null;
  if (!/^(?:\d+|\d{1,3}(?:,\d{3})+)(?:\.\d+)?$/.test(value)) {
    throw new Error('사업장 규모는 0 이상의 숫자로 입력해 주세요');
  }
  const [whole, fraction = ''] = value.replaceAll(',', '').split('.');
  if (whole.length + fraction.length > 40) throw new Error('사업장 규모의 숫자가 너무 깁니다');
  const numerator = BigInt(whole + fraction) * (unit === 'pyeong' ? PYEONG_TICKS : M2_TICKS);
  const denominator = 10n ** BigInt(fraction.length);
  const rounded = (numerator * 2n + denominator) / (denominator * 2n);
  if (rounded > BigInt(Number.MAX_SAFE_INTEGER)) throw new Error('사업장 규모의 숫자가 너무 큽니다');
  return Number(rounded) / Number(M2_TICKS);
}

/** 단위 선택만 바꾸면 저장되는 면적은 그대로다. */
export function scaleInput(squareMeters: number | null, unit: ScaleUnit): string {
  if (squareMeters == null) return '';
  if (unit === 'm2') return String(squareMeters);
  // 큰 저장 면적도 Number 곱셈으로 정밀도를 잃지 않게 표시용 평을 계산한다.
  const [mantissa, exponent = '0'] = String(squareMeters).split('e');
  const [whole, fraction = ''] = mantissa.split('.');
  const places = fraction.length - Number(exponent);
  const displayTicks = 100000000n;
  const numerator = BigInt(whole + fraction) * M2_TICKS * displayTicks * 10n ** BigInt(Math.max(-places, 0));
  const denominator = PYEONG_TICKS * 10n ** BigInt(Math.max(places, 0));
  const rounded = (numerator * 2n + denominator) / (denominator * 2n);
  const tail = (rounded % displayTicks).toString().padStart(8, '0').replace(/0+$/, '');
  return `${rounded / displayTicks}${tail ? `.${tail}` : ''}`;
}
