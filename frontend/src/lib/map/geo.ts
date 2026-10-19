// 지도 위 작은 계산: 위경도 점을 km 만큼 옮기기, 원 좌표, 두 점 거리. 사업장 하나 크기(수 km)에서 쓰는 근사값이다

export type LngLat = [number, number];

/** 위도 1도 · 경도 1도가 몇 km 인지(그 위도에서) */
const kmPerDeg = (lat: number) => ({ lat: 110.574, lng: 111.32 * Math.cos((lat * Math.PI) / 180) });

/** c 에서 동쪽으로 dxKm, 북쪽으로 dyKm 옮긴 점 */
export function off(c: LngLat, dxKm: number, dyKm: number): LngLat {
  const k = kmPerDeg(c[1]);
  return [c[0] + dxKm / k.lng, c[1] + dyKm / k.lat];
}

/** 가운데 c, 반지름 rKm 인 원을 n 각형으로. 처음 점과 끝 점이 같은(닫힌) 좌표 목록 */
export function circle(c: LngLat, rKm: number, n = 64): LngLat[] {
  return Array.from({ length: n + 1 }, (_, i) => {
    const a = (i / n) * Math.PI * 2;
    return off(c, Math.cos(a) * rKm, Math.sin(a) * rKm);
  });
}

/** 두 점 사이 거리(km) */
export function distKm(a: LngLat, b: LngLat): number {
  const k = kmPerDeg(a[1]);
  return Math.hypot((a[0] - b[0]) * k.lng, (a[1] - b[1]) * k.lat);
}
