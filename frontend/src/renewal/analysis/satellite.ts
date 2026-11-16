// 위성지도를 켜기 전에 국내 타일 하나를 받아 본다. 서버에 인증키가 없거나(404) 제공처가 응답하지 않으면(503) 켜지 않고 알린다.

/** 한반도 가운데의 7단계 타일 */
export const SATELLITE_PROBE = '/api/v1/tiles/basemap/satellite/7/109/50';

/**
 * 위성 타일을 받을 수 있는지. 로그인이 만료돼 401 이면 세션을 한 번 갱신하고 다시 받아 본다.
 * refresh 는 화면의 API 클라이언트 호출(401 이면 스스로 갱신한다)을 넘긴다.
 */
export async function canLoadSatellite(refresh: () => Promise<unknown>, fetcher: typeof fetch = (...args) => fetch(...args)): Promise<boolean> {
  const once = () => fetcher(SATELLITE_PROBE, { credentials: 'same-origin', cache: 'no-store' }).catch(() => null);
  let res = await once();
  if (res?.status === 401) {
    try { await refresh(); } catch { return false; }
    res = await once();
  }
  return !!res && res.ok && (res.headers.get('content-type') ?? '').startsWith('image/');
}
