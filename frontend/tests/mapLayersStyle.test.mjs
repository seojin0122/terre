import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import { createServer } from 'vite';
import { addTileLayers, baseStyle, colorOf, demSource } from '../src/lib/map/style.ts';

const server = await createServer({
  configFile: false, envDir: false, server: { middlewareMode: true, watch: null, hmr: false, ws: false },
  appType: 'custom', logLevel: 'silent',
});
after(() => server.close());
const { MapCtl } = await server.ssrLoadModule('/src/lib/map/MapCtl.ts');

test('행정경계와 고도는 이전 1시간 캐시 주소를 피하고 외부 지도는 그대로 둔다', () => {
  const previous = globalThis.location;
  globalThis.location = { origin: 'http://cache78.test' };
  try {
    const { sources } = baseStyle(true);
    for (const layer of ['sgg', 'emd']) {
      assert.equal(sources[layer].tiles[0], `http://cache78.test/api/v1/tiles/${layer}/{z}/{x}/{y}.mvt?cache=revalidate-v1`);
    }
    assert.equal(demSource().tiles[0], 'http://cache78.test/api/v1/tiles/dem/{z}/{x}/{y}.png?cache=revalidate-v1');
    assert.deepEqual(sources.osm.tiles, ['https://tile.openstreetmap.org/{z}/{x}/{y}.png']);
    assert.equal(baseStyle(false).sources.sgg, undefined);
  } finally {
    if (previous === undefined) delete globalThis.location;
    else globalThis.location = previous;
  }
});

test('3km 참고 범위는 면 없이 별도 점선으로 그리며 구버전보다 대비가 높다', () => {
  const layers = [];
  addTileLayers({ addLayer: layer => layers.push(layer) });
  const buffer = layers.find(layer => layer.id === 'pa-3km');
  assert.equal(buffer.type, 'line');
  assert.deepEqual(buffer.filter, ['==', ['get', 'kind'], 'NATIONAL_PARK_3KM']);
  assert.deepEqual(buffer.paint['line-dasharray'], [2, 2]);
  assert.ok(buffer.paint['line-width'] > 1);
  assert.ok(buffer.paint['line-opacity'] > 0.55);
  assert.deepEqual(layers.find(layer => layer.id === 'pa-fill').filter, ['!=', ['get', 'kind'], 'NATIONAL_PARK_3KM']);
});

function harness() {
  const paint = new Map();
  const filters = new Map();
  const visibility = new Map();
  const tileLists = [];
  const ctl = Object.create(MapCtl.prototype);
  Object.assign(ctl, {
    ready: true, withTiles: true, registry: { revision: '', layers: [] },
    layers: { admin: true, relief: false, rings: true, kinds: {} },
    regionMk: null, ringMks: [],
    map: {
      getSource: () => ({ setTiles: urls => tileLists.push(urls) }),
      getLayer: () => ({}),
      setPaintProperty: (id, property, value) => paint.set(`${id}:${property}`, value),
      setFilter: (id, value) => filters.set(id, value),
      setLayoutProperty: (id, property, value) => visibility.set(`${id}:${property}`, value),
    },
  });
  return { ctl, paint, filters, visibility, tileLists };
}

const registry = color => ({
  revision: `revision ${color}`,
  layers: [
    { code: 'NATIONAL_PARK', color: '#16a34a', defaultOn: true, dashed: false },
    { code: 'NATIONAL_PARK_3KM', color, defaultOn: true, dashed: true },
  ],
});

test('registry 재조회 시 3km 선까지 API 사용자 지정색과 revision을 함께 갱신한다', () => {
  const previous = globalThis.location;
  globalThis.location = { origin: 'http://qa125.test' };
  try {
    const { ctl, paint, filters, tileLists } = harness();
    for (const customColor of ['#7c3aed', '#be123c']) {
      const reg = registry(customColor);
      ctl.setRegistry(reg);
      const expectedColor = colorOf(reg.layers.map(layer => [layer.code, layer.color]));
      assert.deepEqual(paint.get('pa-fill:fill-color'), expectedColor);
      assert.deepEqual(paint.get('pa-line:line-color'), expectedColor);
      assert.deepEqual(paint.get('pa-3km:line-color'), expectedColor);
      assert.equal(tileLists.at(-1)[0], `http://qa125.test/api/v1/tiles/protected/{z}/{x}/{y}.mvt?v=${encodeURIComponent(reg.revision)}`);
      assert.deepEqual(filters.get('pa-fill'), ['in', ['get', 'kind'], ['literal', ['NATIONAL_PARK']]]);
      assert.deepEqual(filters.get('pa-3km'), ['in', ['get', 'kind'], ['literal', ['NATIONAL_PARK_3KM']]]);
    }
  } finally {
    if (previous === undefined) delete globalThis.location;
    else globalThis.location = previous;
  }
});

test('재조회 중 빈 registry는 보호지역만 숨기며 기존 행정경계·반경 설정을 유지한다', () => {
  const previous = globalThis.location;
  globalThis.location = { origin: 'http://qa125.test' };
  try {
    const { ctl, visibility } = harness();
    ctl.setRegistry(registry('#7c3aed'));
    ctl.setRegistry({ revision: '', layers: [] });
    for (const id of ['pa-fill', 'pa-line', 'pa-3km']) assert.equal(visibility.get(`${id}:visibility`), 'none');
    assert.equal(visibility.get('sgg-line:visibility'), 'visible');
    assert.equal(visibility.get('rings:visibility'), 'visible');
    assert.deepEqual(ctl.layers, { admin: true, relief: false, rings: true, kinds: {} });
  } finally {
    if (previous === undefined) delete globalThis.location;
    else globalThis.location = previous;
  }
});
