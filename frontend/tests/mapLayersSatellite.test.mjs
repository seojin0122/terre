// 위성지도: 켜기 전 확인(인증키 없음 · 제공처 오류 · 로그인 만료)과 실제 MapCtl 의 소스 · 레이어 순서 · 켜고 끄기를 지도 대역으로 검사한다.
// WebGL · 실제 타일 · 브이월드 호출은 쓰지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { canLoadSatellite, SATELLITE_PROBE } from '../src/renewal/analysis/satellite.ts';

const res = (status, type = 'image/jpeg') => ({ status, ok: status >= 200 && status < 300, headers: { get: k => (k === 'content-type' ? type : null) } });

test('위성 타일 하나를 받아 보고, 그림이면 켤 수 있다 · 키 없음(404) · 제공처 오류(503) · 그림 아닌 응답 · 연결 실패는 켜지 않는다', async () => {
  const calls = [];
  const fetcher = (url, opts) => { calls.push([url, opts.credentials]); return Promise.resolve(res(200)); };
  assert.equal(await canLoadSatellite(async () => {}, fetcher), true);
  assert.deepEqual(calls, [[SATELLITE_PROBE, 'same-origin']], '로그인 쿠키와 함께 국내 타일 하나만 받아 본다');
  for (const r of [res(404, 'application/json'), res(503, 'application/json'), res(200, 'text/html')]) {
    assert.equal(await canLoadSatellite(async () => {}, () => Promise.resolve(r)), false);
  }
  assert.equal(await canLoadSatellite(async () => {}, () => Promise.reject(new TypeError('Failed to fetch'))), false);
});

test('로그인이 만료돼 401 이면 세션을 한 번 갱신하고 다시 받아 본다 · 갱신이 실패하면 켜지 않는다', async () => {
  let n = 0, refreshed = 0;
  const fetcher = () => Promise.resolve(n++ === 0 ? res(401, 'application/json') : res(200));
  assert.equal(await canLoadSatellite(async () => { refreshed++; }, fetcher), true);
  assert.equal(refreshed, 1);
  assert.equal(await canLoadSatellite(async () => { throw new Error('signed out'); }, () => Promise.resolve(res(401))), false);
});

// 타일 주소는 지금 페이지 주소를 앞에 붙인다(브라우저가 아니므로 대신 넣는다)
globalThis.location ??= { origin: 'http://terre.test' };
let server, MapCtl;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    logLevel: 'silent', appType: 'custom', server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] } });
  ({ MapCtl } = await server.ssrLoadModule('/src/renewal/lib/map/MapCtl.ts'));
});
after(async () => { await server?.close(); });

/** 레이어 순서와 보이기 상태를 기억하는 지도 대역(준비가 끝난 상태) */
function controller(order = ['osm', 'pa-fill', 'pa-line']) {
  const layers = [...order], sources = {}, vis = {};
  const map = {
    getSource: id => sources[id],
    addSource: (id, src) => { sources[id] = { ...src, setTiles: t => { sources[id].reloaded = t; } }; },
    getLayer: id => (layers.includes(id) ? { id } : undefined),
    addLayer: (l, before) => { const i = before ? layers.indexOf(before) : -1; layers.splice(i < 0 ? layers.length : i, 0, l.id); },
    setLayoutProperty: (id, k, v) => { if (k === 'visibility') vis[id] = v; },
    setFilter: () => {}, setPaintProperty: () => {},
  };
  const ctl = Object.create(MapCtl.prototype);
  Object.assign(ctl, { map, ready: true, queue: [], registry: [], ringMks: [], regionMk: null, site: null, handlers: {},
    layers: { admin: true, relief: false, rings: true, satellite: false, kinds: {} } });
  ctl.placeRegionLabel = () => {};
  return { ctl, layers, sources, vis };
}
const L = over => ({ admin: true, relief: false, rings: true, satellite: false, kinds: {}, ...over });

test('위성지도를 켜기 전에는 위성 소스를 만들지 않아 요청하지 않는다', () => {
  const { ctl, sources } = controller();
  ctl.setLayers(L({}));
  assert.equal(sources.sat, undefined);
  assert.equal(sources['sat-label'], undefined);
});

test('켜면 일반지도 위 · 보호지역 아래에 위성 영상과 지명을 깔고, 끄면 숨긴다(일반지도는 늘 아래에 남는다)', () => {
  const { ctl, layers, sources, vis } = controller();
  ctl.setLayers(L({ satellite: true }));
  assert.deepEqual(layers, ['osm', 'sat', 'sat-label', 'pa-fill', 'pa-line']);
  assert.match(sources.sat.tiles[0], /\/api\/v1\/tiles\/basemap\/satellite\/\{z\}\/\{x\}\/\{y\}$/);
  assert.match(sources['sat-label'].tiles[0], /\/api\/v1\/tiles\/basemap\/hybrid\/\{z\}\/\{x\}\/\{y\}$/);
  assert.equal(sources.sat.attribution, '위성 영상: 국토교통부(브이월드 제공)', '출처를 지도 아래에 표시한다');
  assert.deepEqual([sources.sat.minzoom, sources.sat.maxzoom], [6, 18], '서버가 받는 확대 범위(6~18)만 요청한다');
  assert.ok(sources.sat.bounds[0] >= 124 && sources.sat.bounds[2] <= 132, '국내 범위만 요청한다');
  assert.equal(vis.sat, 'visible'); assert.equal(vis['sat-label'], 'visible');
  assert.equal(vis.osm, undefined, '일반지도는 숨기지 않는다(위성 영상이 없는 곳은 일반지도가 보인다)');

  ctl.setLayers(L({ satellite: false }));
  assert.equal(vis.sat, 'none'); assert.equal(vis['sat-label'], 'none');
  ctl.setLayers(L({ satellite: true }));
  assert.equal(layers.filter(id => id === 'sat').length, 1, '다시 켜도 소스 · 레이어를 두 번 만들지 않는다');
});

test('고도 음영과 함께 켜면 음영은 위성 영상 위, 지명 아래에 둔다(어느 쪽을 먼저 켜도)', () => {
  const first = controller();
  first.ctl.ensureRelief = MapCtl.prototype.ensureRelief;
  first.ctl.map.addSource('dem-hs', {});
  first.ctl.map.addLayer({ id: 'hill' }, 'pa-fill');          // 음영이 먼저 켜져 있었다
  first.ctl.setLayers(L({ satellite: true, relief: true }));
  assert.deepEqual(first.layers, ['osm', 'sat', 'hill', 'sat-label', 'pa-fill', 'pa-line']);

  const second = controller();
  second.ctl.setLayers(L({ satellite: true }));               // 위성을 먼저 켜고
  second.ctl.setLayers(L({ satellite: true, relief: true }));  // 나중에 음영
  assert.deepEqual(second.layers, ['osm', 'sat', 'hill', 'sat-label', 'pa-fill', 'pa-line']);
});

test('위성 타일이 로그인 만료로 거절되면 화면에 알려 세션을 갱신하게 하고, 다른 지도 오류는 그대로 남긴다', () => {
  const { ctl, sources } = controller();
  let auth = 0;
  ctl.handlers = { onBasemapAuth: () => { auth++; } };
  ctl.onMapError({ sourceId: 'sat', error: { status: 401 } });
  ctl.onMapError({ sourceId: 'sat-label', error: { status: 503 } });
  assert.equal(auth, 1, '401 만 갱신을 부른다(503 은 일반지도가 보이므로 조용히 둔다)');
  const errors = [];
  const original = console.error;
  console.error = e => errors.push(e);
  try { ctl.onMapError({ sourceId: 'protected', error: { status: 500 } }); } finally { console.error = original; }
  assert.equal(errors.length, 1);

  ctl.setLayers(L({ satellite: true }));
  ctl.reloadSatellite();
  assert.ok(sources.sat.reloaded && sources['sat-label'].reloaded, '세션 갱신 뒤 위성 타일을 다시 받는다');
});
