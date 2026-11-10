// 지도 위 작은 계산: 위경도 점을 km 만큼 옮기기, 원 좌표, 두 점 거리(가까운 거리용 근사)

export const off = (c: [number, number], dxKm: number, dyKm: number): [number, number] => {
  const kmLat = 110.574, kmLng = 111.32 * Math.cos((c[1] * Math.PI) / 180);
  return [c[0] + dxKm / kmLng, c[1] + dyKm / kmLat];
};
export const circle = (c: [number, number], rKm: number, n = 96) =>
  Array.from({ length: n + 1 }, (_, i) => { const a = (i / n) * Math.PI * 2; return off(c, Math.cos(a) * rKm, Math.sin(a) * rKm); });
export const distKm = (a: [number, number], b: [number, number]) => {
  const kmLat = 110.574, kmLng = 111.32 * Math.cos((a[1] * Math.PI) / 180);
  return Math.hypot((a[0] - b[0]) * kmLng, (a[1] - b[1]) * kmLat);
};
