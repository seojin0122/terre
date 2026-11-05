// 실제 MapProvider·useSiteState·useLoad를 실행한다. hook 저장소·URL·네트워크·지도만 대역이다.
// 실제 DOM·MapLibre 렌더링·HTTP 서버·배포 데이터 검사가 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const symbol = Symbol.for('terre.test.journey.site-region');
const previous = Object.getOwnPropertyDescriptor(globalThis, symbol);
let server, MapProvider, activeFrame, activeNetwork;
const owners = [];
const same = (a, b) => a && b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]));
const slot = initial => {
  assert.ok(activeFrame, '제품 hook을 지정한 프레임 안에서 실행한다');
  const owner = activeFrame, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = initial();
  return { owner, index, value: owner.slots[index] };
};
const bridge = {
  actor: { id: 10, role: 'CORP', org: { id: 10 } },
  setOpenProject() {},
  useState(initial) {
    const { owner, index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
    return [value, update => {
      const next = typeof update === 'function' ? update(owner.slots[index]) : update;
      if (!Object.is(next, owner.slots[index])) { owner.slots[index] = next; owner.dirty = true; }
      if (owner.unmounted) owner.updatesAfterUnmount++;
    }];
  },
  useRef(initial) { return slot(() => ({ current: initial })).value; },
  useCallback(callback, deps) {
    const memo = slot(() => ({ deps: undefined, callback: null })).value;
    if (!same(memo.deps, deps)) { memo.deps = deps; memo.callback = callback; }
    return memo.callback;
  },
  useEffect(effect, deps) {
    const { owner, value } = slot(() => ({ deps: undefined, cleanup: null, effect: null }));
    value.effect = effect;
    if (same(value.deps, deps)) return;
    value.deps = deps;
    owner.effects.push(() => { value.cleanup?.(); value.cleanup = effect(); });
  },
  useSearchParams() {
    const owner = activeFrame;
    assert.ok(owner);
    owner.setParams ??= update => {
      const next = typeof update === 'function' ? update(new URLSearchParams(owner.params)) : update;
      const value = new URLSearchParams(next);
      if (value.toString() !== owner.params.toString()) { owner.params = value; owner.dirty = true; }
    };
    return [new URLSearchParams(owner.params), owner.setParams];
  },
  get: path => activeNetwork.get(path),
};

before(async () => {
  Object.defineProperty(globalThis, symbol, { configurable: true, value: bridge });
  const ids = Object.fromEntries(['react', 'jsx', 'router', 'api', 'auth', 'openProject', 'layout']
    .map(name => [name, `\0journey-site-region-${name}`]));
  const ref = "globalThis[Symbol.for('terre.test.journey.site-region')]";
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'journey-site-region-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (id === 'react-router') return ids.router;
        const from = importer?.replaceAll('\\', '/');
        if (from?.endsWith('/analysis/scene.tsx')) {
          return ({ '../lib/api': ids.api, '../lib/auth': ids.auth, './layout': ids.layout })[id];
        }
        if (from?.endsWith('/analysis/site/sites.ts')) {
          return ({ '../../lib/api': ids.api, '../../lib/openProject': ids.openProject, '../layout': ids.layout })[id];
        }
        if (from?.endsWith('/lib/useLoad.ts') && id === './api') return ids.api;
      },
      load(id) {
        if (id === ids.react) return `const h=${ref};
          export const useState=(...a)=>h.useState(...a), useRef=(...a)=>h.useRef(...a),
          useCallback=(...a)=>h.useCallback(...a), useEffect=(...a)=>h.useEffect(...a);
          export const createContext=value=>({Provider:'test-provider',value});
          export const useContext=context=>context.value;`;
        if (id === ids.jsx) return `export const Fragment=Symbol.for('react.fragment');
          export const jsxDEV=(type,props,key)=>({type,props,key}), jsx=jsxDEV, jsxs=jsxDEV;`;
        if (id === ids.router) return `export const useSearchParams=()=>${ref}.useSearchParams();`;
        if (id === ids.api) return `export class ApiError extends Error { constructor(status,message){ super(message); this.status=status; } }
          export const api={get:path=>${ref}.get(path)};`;
        if (id === ids.auth) return `export const useAuth=()=>({me:${ref}.actor});`;
        if (id === ids.openProject) return `export const useOpenProject=()=>({setOpenProject:${ref}.setOpenProject});`;
        if (id === ids.layout) return 'export const pad=()=>({top:0,right:0,bottom:0,left:0});';
      },
    }],
  });
  ({ MapProvider } = await server.ssrLoadModule('/src/analysis/scene.tsx'));
});

after(async () => {
  for (const owner of owners) for (const value of owner.slots) value?.cleanup?.();
  await server?.close();
  if (previous) Object.defineProperty(globalThis, symbol, previous);
  else delete globalThis[symbol];
});

const SITE_A = { id: 1, orgId: 10, orgName: '합성 기업', name: '합성 A', lat: 34.94, lng: 127.52,
  regionCode: '4615025000', regionName: '합성 해룡면', hasBoundary: false, areaHa: null };
const SITE_B = { ...SITE_A, id: 2, name: '합성 B', lat: 38.15, lng: 128.3,
  regionCode: '5181035000', regionName: '합성 북면' };
const SITE_NONE = { ...SITE_A, id: 3, name: '합성 지역 없음', regionCode: null, regionName: null };
const detail = (code, name = `지역 ${code}`) => ({ code, name, fullName: `합성 ${name}`, level: 'EMD', codes: [code],
  parentCode: null, bbox: [127, 34, 129, 39], center: [127.6, 35], areaKm2: 10, boundarySource: '합성 경계',
  elevation: null, protectedLayer: false, protectedAreas: [], protectedTotal: { designations: 0, overlapKm2: 0, shareOfRegion: 0 },
  species: { endangeredCount: 0, grade1: 0, grade2: 0, lastObservedYear: null, source: null, note: '합성 자료' } });
const region = code => ({ code, name: `수동 ${code}`, fullName: `합성 수동 ${code}`, level: 'EMD', at: [127.7, 35.3] });
const flush = async () => { await Promise.resolve(); await Promise.resolve(); await Promise.resolve(); };

async function harness(params = '', rows = [SITE_A, SITE_B, SITE_NONE]) {
  const owner = { slots: [], effects: [], cursor: 0, params: new URLSearchParams(params), dirty: true,
    unmounted: false, updatesAfterUnmount: 0 };
  owners.push(owner);
  const requests = [], calls = [];
  const map = Object.fromEntries(['setLayers', 'showRegion', 'setSites', 'showSiteArea', 'flyToSite', 'setHandlers', 'setPadding', 'setRegistry']
    .map(name => [name, (...args) => calls.push({ name, args: structuredClone(args.map(a => typeof a === 'function' ? '[function]' : a)) })]));
  // 핸들러에는 함수가 들어가므로 지도에는 콜백 자체를 저장한다.
  map.setHandlers = handlers => { map.handlers = handlers; };
  const network = { get(path) {
    if (path === '/layers') return Promise.resolve({ revision: 'synthetic', layers: [] });
    return new Promise((resolve, reject) => requests.push({ path, resolve, reject, done: false }));
  } };
  let state;
  const render = () => {
    if (owner.unmounted) throw new Error('해제한 프레임을 재사용하지 않는다');
    activeNetwork = network;
    for (let n = 0; n < 30; n++) {
      owner.dirty = false; activeFrame = owner; owner.cursor = 0;
      try { state = MapProvider({ map, children: null }).props.value; } finally { activeFrame = null; }
      for (const effect of owner.effects.splice(0)) effect();
      if (!owner.dirty) return state;
    }
    throw new Error('제품 hook이 안정화되지 않았다');
  };
  const settle = async () => { for (let n = 0; n < 5; n++) { await flush(); if (owner.dirty && !owner.unmounted) render(); } return state; };
  const pending = path => requests.filter(r => r.path === path && !r.done);
  const reply = (path, value, index = 0) => {
    const request = pending(path)[index]; assert.ok(request, `${path} 요청이 있어야 한다`);
    request.done = true; request.resolve(structuredClone(value));
  };
  const fail = (path, error = new Error('합성 연결 실패')) => {
    const request = pending(path)[0]; assert.ok(request, `${path} 요청이 있어야 한다`);
    request.done = true; request.reject(error);
  };
  render(); reply('/sites', rows); await settle();
  return { render, settle, reply, fail, pending, requests, calls, map, state: () => state, params: () => owner.params,
    choose(id, saved) { state.sites.chooseSite(id, saved); render(); },
    replayEffects() {
      // StrictMode의 effect cleanup→setup 부분만 모방한다. React DOM 검사와는 구분한다.
      const effects = owner.slots.filter(value => typeof value?.effect === 'function');
      for (const value of effects) value.cleanup?.();
      for (const value of effects) value.cleanup = value.effect();
      if (owner.dirty) render();
    },
    unmount() { owner.unmounted = true; for (const value of owner.slots) value?.cleanup?.(); },
    updatesAfterUnmount: () => owner.updatesAfterUnmount };
}
const flights = h => h.calls.filter(c => c.name === 'flyToSite');
const regionCalls = h => h.calls.filter(c => c.name === 'showRegion');
async function resolveRegion(h, site, name = site.regionName) {
  h.reply(`/regions/${site.regionCode}`, detail(site.regionCode, name));
  h.reply(`/regions/species?codes=${site.regionCode}`, [{ ktsn: `종-${site.id}`, koreanName: `합성 종 ${site.id}` }]);
  await h.settle();
}

test('주변 집계를 기다리지 않고 사업장으로 이동하며 지역 요약과 종 카드를 함께 요청한다', async () => {
  const h = await harness(); h.choose(1);
  assert.equal(h.pending('/sites/1/nearby').length, 1);
  assert.deepEqual(flights(h).at(-1).args.slice(0, 2), [[SITE_A.lng, SITE_A.lat], 10000]);
  assert.equal(h.pending(`/regions/${SITE_A.regionCode}`).length, 1);
  assert.equal(h.pending(`/regions/species?codes=${SITE_A.regionCode}`).length, 1);
  assert.equal(h.state().info.loading, true);
  await resolveRegion(h, SITE_A);
  assert.equal(h.state().info.detail.code, SITE_A.regionCode);
  assert.equal(h.state().info.species[0].koreanName, '합성 종 1');
  assert.equal(h.pending('/sites/1/nearby').length, 1, '자연 현황은 주변 집계와 독립적으로 완료된다');
  const count = flights(h).length;
  h.reply('/sites/1/nearby', { radiiM: [1000, 3000, 5000] }); await h.settle();
  assert.equal(flights(h).length, count, '주변 집계가 늦게 도착해 시야를 다시 바꾸지 않는다');
  const highlighted = regionCalls(h).filter(c => c.args[0]);
  assert.ok(highlighted.every(c => !c.args[0].bbox), '자동 지역 응답이 지역 전체 fit으로 사업장 중심을 덮지 않는다');
});

test('URL 사업장 진입도 목록을 받은 즉시 같은 지역을 자동 선택한다', async () => {
  const h = await harness('site=2&org=10');
  assert.equal(h.state().sites.site.id, 2);
  assert.deepEqual(flights(h).at(-1).args[0], [SITE_B.lng, SITE_B.lat]);
  assert.equal(h.state().region.code, SITE_B.regionCode);
  assert.equal(h.pending(`/regions/${SITE_B.regionCode}`).length, 1);
});

test('A 다음 B를 선택하면 역순으로 도착한 A 응답을 버린다', async () => {
  const h = await harness(); h.choose(1); h.choose(2);
  await resolveRegion(h, SITE_B); await resolveRegion(h, SITE_A);
  assert.equal(h.state().sites.site.id, 2);
  assert.equal(h.state().region.code, SITE_B.regionCode);
  assert.equal(h.state().info.detail.code, SITE_B.regionCode);
  assert.equal(h.state().info.species[0].koreanName, '합성 종 2');
});

test('사업장 선택 해제는 대기 중인 자동 지역 응답을 무효화한다', async () => {
  const h = await harness(); h.choose(1); h.choose(null);
  await resolveRegion(h, SITE_A);
  assert.equal(h.state().sites.site, null);
  assert.equal(h.state().region, null);
  assert.equal(h.state().info.detail, null);
  assert.deepEqual(h.state().info.species, []);
});

test('지역 코드 없는 사업장을 고르면 이전 자동 지역을 남기지 않는다', async () => {
  const h = await harness(); h.choose(1); await resolveRegion(h, SITE_A); h.choose(3);
  assert.equal(h.state().sites.site.id, 3);
  assert.equal(h.state().region, null);
  assert.equal(h.state().info.detail, null);
  assert.deepEqual(flights(h).at(-1).args[0], [SITE_NONE.lng, SITE_NONE.lat]);
});

test('지역 상세와 보호종 실패를 분리하고 이전 지역 결과를 재사용하지 않는다', async () => {
  const h = await harness(); h.choose(1);
  h.fail(`/regions/${SITE_A.regionCode}`);
  h.reply(`/regions/species?codes=${SITE_A.regionCode}`, [{ koreanName: '상세 실패에도 받은 종' }]);
  await h.settle();
  assert.equal(h.state().info.detail, null);
  assert.ok(h.state().info.detailError);
  assert.equal(h.state().info.species[0].koreanName, '상세 실패에도 받은 종');
  assert.equal(h.state().info.speciesError, null);
  h.choose(2); h.reply(`/regions/${SITE_B.regionCode}`, detail(SITE_B.regionCode));
  h.fail(`/regions/species?codes=${SITE_B.regionCode}`); await h.settle();
  assert.equal(h.state().info.detail.code, SITE_B.regionCode);
  assert.equal(h.state().info.detailError, null);
  assert.deepEqual(h.state().info.species, []);
  assert.ok(h.state().info.speciesError);
});

test('자동 지역을 기다리는 중 수동 선택하면 늦은 자동 응답이 수동 지역을 덮지 않는다', async () => {
  const h = await harness(); h.choose(1);
  const manual = region('4615031000'); h.state().selectRegion(manual); h.render();
  h.reply(`/regions/${manual.code}`, detail(manual.code));
  h.reply(`/regions/species?codes=${manual.code}`, [{ koreanName: '수동 지역 종' }]);
  await h.settle(); await resolveRegion(h, SITE_A);
  assert.equal(h.state().region.code, manual.code);
  assert.equal(h.state().info.detail.code, manual.code);
  assert.equal(h.state().info.species[0].koreanName, '수동 지역 종');
  const before = h.requests.filter(r => r.path === `/regions/${SITE_A.regionCode}`).length;
  h.state().sites.reload(); h.render(); h.reply('/sites', [{ ...SITE_A }, { ...SITE_B }, { ...SITE_NONE }]);
  await h.settle();
  assert.equal(h.state().region.code, manual.code);
  assert.equal(h.requests.filter(r => r.path === `/regions/${SITE_A.regionCode}`).length, before);
});

test('신규 등록 응답은 목록 재조회 뒤 자동 지역 연결되고 기존 흐름 선택은 지워진다', async () => {
  const h = await harness('site=1&org=10&assessment=30&issue=water&activity=restore&evidence=101&framework=TNFD', [SITE_A]);
  const saved = { ...SITE_B, id: 9 };
  h.choose(9, saved);
  h.state().sites.reload(); h.render(); h.reply('/sites', [SITE_A, saved]); await h.settle();
  assert.equal(h.state().sites.site.id, 9);
  assert.equal(h.state().region.code, SITE_B.regionCode);
  for (const key of ['assessment', 'issue', 'activity', 'evidence']) assert.equal(h.params().has(key), false);
  assert.equal(h.params().get('framework'), 'TNFD');
});

test('화면 해제 후 도착한 자동 지역 응답은 상태를 갱신하지 않는다', async () => {
  const h = await harness(); h.choose(1); h.unmount();
  h.reply(`/regions/${SITE_A.regionCode}`, detail(SITE_A.regionCode));
  h.reply(`/regions/species?codes=${SITE_A.regionCode}`, [{ koreanName: '늦은 종' }]);
  await h.settle();
  assert.equal(h.updatesAfterUnmount(), 0);
});

async function pickManual(h, code = '4615031000') {
  const manual = region(code); h.state().selectRegion(manual); h.render();
  h.reply(`/regions/${code}`, detail(code, '수동으로 고른 지역'));
  h.reply(`/regions/species?codes=${code}`, [{ koreanName: '수동 지역 종' }]);
  await h.settle();
  return manual;
}

test('지역명·사업장명 메타데이터만 바뀐 목록 재조회는 수동 지역·카메라를 유지한다', async () => {
  const h = await harness(); h.choose(1); await resolveRegion(h, SITE_A);
  const manual = await pickManual(h);
  const beforeRequests = h.requests.filter(r => r.path === `/regions/${SITE_A.regionCode}`).length;
  const beforeFlights = flights(h).length;
  h.state().sites.reload(); h.render();
  h.reply('/sites', [{ ...SITE_A, name: '이름만 바뀐 사업장', regionName: '주소 표기만 갱신' }, SITE_B]);
  await h.settle();
  assert.equal(h.state().sites.site.name, '이름만 바뀐 사업장');
  assert.equal(h.state().region.code, manual.code);
  assert.equal(h.state().info.detail.code, manual.code);
  assert.equal(h.state().info.species[0].koreanName, '수동 지역 종');
  assert.equal(h.requests.filter(r => r.path === `/regions/${SITE_A.regionCode}`).length, beforeRequests);
  assert.equal(flights(h).length, beforeFlights);
});

test('실제 좌표·지역 코드 변경 재조회는 새 지역으로 이동하고 옛 상세 도형을 섞지 않는다', async () => {
  const h = await harness(); h.choose(1); await resolveRegion(h, SITE_A);
  const oldBoundary = { type: 'Polygon', coordinates: [[[127.5, 34.9], [127.6, 34.9], [127.6, 35], [127.5, 34.9]]] };
  h.reply('/sites/1', { ...SITE_A, boundary: oldBoundary });
  h.reply('/sites/1/nearby', { radiiM: [1000, 3000] }); await h.settle();
  assert.deepEqual(h.calls.filter(c => c.name === 'showSiteArea').at(-1).args[1], oldBoundary);
  await pickManual(h);

  const moved = { ...SITE_A, lng: SITE_B.lng, lat: SITE_B.lat, regionCode: SITE_B.regionCode, regionName: SITE_B.regionName };
  h.state().sites.reload(); h.render(); h.reply('/sites', [moved, SITE_B]); await h.settle();
  assert.deepEqual(flights(h).at(-1).args[0], [moved.lng, moved.lat]);
  assert.equal(h.state().region.code, moved.regionCode);
  assert.equal(h.pending(`/regions/${moved.regionCode}`).length, 1);
  const area = h.calls.filter(c => c.name === 'showSiteArea').at(-1).args;
  assert.deepEqual(area[0], [moved.lng, moved.lat]);
  assert.equal(area[1], null, '옛 사업장의 도형이 새 좌표와 함께 표시되지 않는다');

  // 상세 서버가 잠시 이전 세대 자료를 반환해도 좌표·지역이 일치하지 않으면 사용하지 않는다.
  h.reply('/sites/1', { ...SITE_A, boundary: oldBoundary });
  h.reply('/sites/1/nearby', { radiiM: [1000, 3000] }); await h.settle();
  assert.equal(h.calls.filter(c => c.name === 'showSiteArea').at(-1).args[1], null);
  await resolveRegion(h, moved);
  assert.equal(h.state().info.detail.code, moved.regionCode);
});

test('수동 지역을 고른 뒤 사업장을 해제해도 수동 지역·종은 남는다', async () => {
  const h = await harness(); h.choose(1); await resolveRegion(h, SITE_A);
  const manual = await pickManual(h); h.choose(null);
  assert.equal(h.state().sites.site, null);
  assert.equal(h.state().region.code, manual.code);
  assert.equal(h.state().info.detail.code, manual.code);
  assert.equal(h.state().info.species[0].koreanName, '수동 지역 종');
});

test('같은 사업장·좌표라도 regionCode가 바뀌면 변경된 지역을 다시 조회한다', async () => {
  const h = await harness(); h.choose(1); await resolveRegion(h, SITE_A);
  const recoded = { ...SITE_A, regionCode: SITE_B.regionCode, regionName: SITE_B.regionName };
  h.state().sites.reload(); h.render(); h.reply('/sites', [recoded, SITE_B]); await h.settle();
  assert.equal(h.state().region.code, SITE_B.regionCode);
  assert.equal(h.pending(`/regions/${SITE_B.regionCode}`).length, 1);
  assert.equal(h.pending(`/regions/species?codes=${SITE_B.regionCode}`).length, 1);
  await resolveRegion(h, recoded);
  assert.equal(h.state().info.detail.code, SITE_B.regionCode);
});

test('StrictMode effect 정리·재설정 뒤 자동 조회가 다시 살아나고 이전 응답을 버린다', async () => {
  const h = await harness('site=1&org=10');
  assert.equal(h.pending(`/regions/${SITE_A.regionCode}`).length, 1);
  h.replayEffects(); await h.settle();
  assert.equal(h.pending(`/regions/${SITE_A.regionCode}`).length, 2, '정리로 무효화한 요청을 대신할 새 요청이 필요하다');
  h.reply(`/regions/${SITE_A.regionCode}`, detail(SITE_A.regionCode, '재설정 이후 지역'), 1);
  h.reply(`/regions/species?codes=${SITE_A.regionCode}`, [{ koreanName: '재설정 이후 종' }], 1);
  await h.settle();
  assert.equal(h.state().info.loading, false);
  assert.equal(h.state().info.detail.name, '재설정 이후 지역');
  assert.equal(h.state().info.species[0].koreanName, '재설정 이후 종');
  h.reply(`/regions/${SITE_A.regionCode}`, detail(SITE_A.regionCode, '무효화된 옛 지역'));
  h.reply(`/regions/species?codes=${SITE_A.regionCode}`, [{ koreanName: '무효화된 옛 종' }]);
  h.reply('/sites', [SITE_A, SITE_B]); await h.settle();
  assert.equal(h.state().info.detail.name, '재설정 이후 지역');
  assert.equal(h.state().info.species[0].koreanName, '재설정 이후 종');
});
