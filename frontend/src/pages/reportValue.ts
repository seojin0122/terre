// 보고서 근거 목록(#55)과 LEAP 요약(#66)이 같이 쓰는 값 글 만들기.

/** 근거 값 글. 글 값이 비었으면 숫자를 쓰고, 숫자는 받은 자릿수 그대로 둔다(기본 세 자리 반올림이면 0.0004 ha 가 0 ha 로 보인다) */
export function evidenceValue(text: string | null, num: number | null, unit: string | null): string | null {
  if (text?.trim()) return text;
  if (num == null || !Number.isFinite(num)) return null;
  return `${num.toLocaleString('ko-KR', { maximumFractionDigits: 20 })}${unit ? ` ${unit}` : ''}`;
}
