/**
 * 지역 이름표를 고른 사업장 표시와 겹치지 않게 둘 위치(Marker offset, px).
 * 사업장 이름표는 점의 왼쪽 위, 반경 글자는 아래에 있으므로 겹칠 때만 사업장 오른쪽으로 비켜 둔다.
 * label · site: 화면 좌표(지역 이름표의 기준점 · 사업장 점), w · h: 지역 이름표 크기
 */
export function regionLabelOffset(label: { x: number; y: number }, site: { x: number; y: number } | null, w: number, h: number, gap = 14): [number, number] {
  if (!site || !w || !h) return [0, 0];
  const hit = Math.abs(label.x - site.x) < w / 2 + gap && Math.abs(label.y - site.y) < h / 2 + gap;
  return hit ? [site.x - label.x + w / 2 + gap, site.y - label.y] : [0, 0];
}
