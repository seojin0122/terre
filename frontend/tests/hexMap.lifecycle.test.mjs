// 실제 MapCtl.showHex를 MapLibre/RAF 대역으로 실행한다. WebGL·브라우저 렌더 검증은 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, MapCtl;
const previousRaf = Object.getOwnPropertyDescriptor(globalThis, 'requestAnimationFrame');
const previousCancel = Object.getOwnPropertyDescriptor(globalThis, 'cancelAnimationFrame');
let nextFrame = 0;
const scheduled = new Map();
const callbacks = new Map();

before(async () => {
  Object.defineProperty(globalThis, 'requestAnimationFrame', { configurable: true, value: callback => {
    const id = ++nextFrame; scheduled.set(id, callback); callbacks.set(id, callback); return id;
  } });
  Object.defineProperty(globalThis, 'cancelAnimationFrame', { configurable: true, value: id => scheduled.delete(id) });
  const stubId = '\0hex-lifecycle-maplibre';
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    plugins: [{ name: 'hex-lifecycle-maplibre', enforce: 'pre',
      resolveId: id => id === 'maplibre-gl' ? stubId : undefined,
      load: id => id === stubId ? `
        export class Map {}
        export class AttributionControl {}
        export class Marker {}
        export class Popup {
          remove() { return this; }
          setLngLat() { return this; }
          setHTML() { return this; }
          addTo() { return this; }
        }
      ` : undefined,
    }],
  });
  ({ MapCtl } = await server.ssrLoadModule('/src/lib/map/MapCtl.ts'));
});

after(async () => {
  await server?.close();
  if (previousRaf) Object.defineProperty(globalThis, 'requestAnimationFrame', previousRaf);
  else delete globalThis.requestAnimationFrame;
  if (previousCancel) Object.defineProperty(globalThis, 'cancelAnimationFrame', previousCancel);
  else delete globalThis.cancelAnimationFrame;
});

const empty = () => ({ type: 'FeatureCollection', features: [] });
const columns = (id = 'a', h = 1150) => ({ type: 'FeatureCollection', features: [{ type: 'Feature',
  properties: { id, color: '#e5484d', h, tip: '보호지역 안' },
  geometry: { type: 'Polygon', coordinates: [[[127.5, 35], [127.51, 35], [127.51, 35.01], [127.5, 35]]] },
}] });
const outline = () => ({ type: 'FeatureCollection', features: [{ type: 'Feature', properties: {},
  geometry: { type: 'LineString', coordinates: [[127.4, 34.9], [127.46, 34.9], [127.46, 34.96], [127.4, 34.96], [127.4, 34.9]] },
}] });

function finishFrames() {
  for (let round = 0; scheduled.size && round < 10; round++) {
    const frame = [...scheduled.values()]; scheduled.clear();
    for (const callback of frame) callback(performance.now() + 5000);
  }
  assert.equal(scheduled.size, 0, '종료 시각 이후 RAF가 계속 예약되면 안 된다');
}

function harness(ready = true) {
  scheduled.clear(); callbacks.clear();
  const sources = new Map(), layers = new Map(), paint = new Map(), cameras = [];
  const addSource = (id, config) => {
    const source = { data: structuredClone(config.data ?? empty()), history: [],
      setData(data) { this.data = structuredClone(data); this.history.push(this.data); },
    };
    sources.set(id, source); return source;
  };
  for (const id of ['osm', 'protected', 'sgg', 'emd', 'site-area', 'rings']) addSource(id, { data: empty() });
  const baseSources = new Map(sources);
  const ctl = Object.create(MapCtl.prototype);
  Object.assign(ctl, { ready, queue: [], hexShown: null, hexAnimation: 0, hexVersion: 0, hexTip: null,
    map: {
      getSource: id => sources.get(id), addSource,
      addLayer: layer => layers.set(layer.id, structuredClone(layer)),
      getLayer: id => layers.get(id), removeLayer: id => layers.delete(id), removeSource: id => sources.delete(id),
      on() {},
      setPaintProperty: (id, property, value) => paint.set(`${id}:${property}`, structuredClone(value)),
      cameraForBounds: () => ({ center: [127.5, 35], zoom: 11 }),
      easeTo: options => cameras.push(options),
    },
  });
  const assertBaseUnchanged = () => {
    for (const [id, source] of baseSources) {
      assert.equal(sources.get(id), source, `${id} source를 제거하거나 교체하지 않는다`);
      assert.equal(source.history.length, 0, `${id} source의 자료를 수정하지 않는다`);
    }
  };
  return { ctl, sources, layers, paint, cameras, assertBaseUnchanged };
}

test('켜기→끄기→다시 끄기: 축소 중 이탈/사업장 전환이 겹쳐도 기둥·격자를 끝까지 정리한다', () => {
  const { ctl, sources, cameras, assertBaseUnchanged } = harness();
  ctl.showHex(columns(), undefined, outline()); finishFrames();
  assert.equal(sources.get('hex').data.features.length, 1);
  assert.equal(sources.get('hex-outline').data.features.length, 1);
  ctl.showHex(null);
  assert.ok(scheduled.size > 0, '첫 끄기는 기둥 축소를 예약한다');
  ctl.showHex(null); // 화면 이탈 등의 두 번째 cleanup이 첫 축소 도중 실행된다.
  finishFrames();
  assert.deepEqual(sources.get('hex').data, empty());
  assert.deepEqual(sources.get('hex-outline').data, empty());
  assert.equal(cameras.at(-1).pitch, 0);
  assert.equal(cameras.at(-1).bearing, 0);
  assertBaseUnchanged();
});

test('끄기→새로 켜기: 취소된 이전 축소 RAF가 늦게 실행돼도 새 사업장 기둥을 지우지 않는다', () => {
  const { ctl, sources, cameras, assertBaseUnchanged } = harness();
  ctl.showHex(columns('old'), undefined, outline()); finishFrames();
  ctl.showHex(null);
  const staleCollapse = callbacks.get(ctl.hexAnimation);
  assert.equal(typeof staleCollapse, 'function');
  ctl.showHex(columns('new', 800), undefined, outline());
  staleCollapse(performance.now() + 5000); // 이미 전달된 브라우저 콜백도 버전으로 무효화해야 한다.
  finishFrames();
  assert.deepEqual(sources.get('hex').data.features.map(f => f.properties.id), ['new']);
  assert.equal(sources.get('hex').data.features[0].properties.h, 800);
  assert.equal(sources.get('hex-outline').data.features.length, 1);
  assert.equal(cameras.at(-1).pitch, 57);
  assert.equal(cameras.at(-1).bearing, 24);
  assertBaseUnchanged();
});

test('새로 켠 뒤 연속 끄기와 취소된 성장 RAF까지 뒤늦게 도착해도 빈 source를 유지한다', () => {
  const { ctl, sources, assertBaseUnchanged } = harness();
  ctl.showHex(columns(), undefined, outline());
  const staleGrow = callbacks.get(ctl.hexAnimation);
  ctl.showHex(null); ctl.showHex(null);
  staleGrow(performance.now() + 5000);
  finishFrames();
  assert.deepEqual(sources.get('hex').data, empty());
  assert.deepEqual(sources.get('hex-outline').data, empty());
  assertBaseUnchanged();
});

test('처음부터 끄기는 source·카메라·RAF를 만들지 않는 no-op이다', () => {
  const { ctl, sources, cameras, assertBaseUnchanged } = harness();
  ctl.showHex(null); ctl.showHex(null);
  assert.equal(sources.has('hex'), false); assert.equal(sources.has('hex-outline'), false);
  assert.equal(cameras.length, 0); assert.equal(scheduled.size, 0);
  assertBaseUnchanged();
});

test('지도 준비 전 켜기→끄기 큐는 준비 후에도 취소된 기둥을 새로 만들지 않는다', () => {
  const { ctl, sources, cameras, assertBaseUnchanged } = harness(false);
  ctl.showHex(columns(), undefined, outline()); ctl.showHex(null); ctl.showHex(null);
  assert.ok(ctl.queue.length > 0);
  ctl.ready = true; ctl.queue.splice(0).forEach(callback => callback());
  finishFrames();
  assert.equal(sources.has('hex'), false); assert.equal(sources.has('hex-outline'), false);
  assert.equal(cameras.length, 0);
  assertBaseUnchanged();
});
