/** 기존 '1,200 m³' 입력을 수정할 때 숫자와 단위를 나누되 원문을 버리지 않는다. */
export function numericParts(text: string | null | undefined, valueNum?: number | null, unit?: string | null) {
  if (valueNum != null) return { number: String(valueNum), unit: unit ?? '' };
  const match = /^\s*([-+]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)\s*(.*?)\s*$/.exec(text ?? '');
  return match ? { number: match[1].replaceAll(',', ''), unit: match[2] } : { number: text ?? '', unit: '' };
}

/** DB의 NUMERIC(18,4)와 같은 입력 범위. 지수 표기·숫자가 아닌 값은 보내지 않는다. */
export const validEvidenceNumber = (text: string) => /^[-+]?\d{1,14}(?:\.\d{1,4})?$/.test(text.trim());
