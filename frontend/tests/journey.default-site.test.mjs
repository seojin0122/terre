// 실제 선택 helper·JourneySiteSync·useLoad·useSiteState를 실행한다. hook 실행기·라우터·HTTP·지도는 대역이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, defaults, JourneySiteSync, useSiteState, active;
const symbol = Symbol.for('terre.test.journey.default-site');
const previous = Object.getOwnPropertyDescriptor(globalThis, symbol);
const owners = [];
const sameDeps = (a, b) => !!a && !!b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]));
const slot = initial => {
  assert.ok(active);
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = typeof initial === 'function' ? initial() : initial;
  return [owner, index];
};
class TestApiError extends Error {}
const bridge = {
  useState(initial) {
    const [owner, index] = slot(initial);
    return [owner.slots[index], update => { owner.slots[index] = typeof update === 'function' ? update(owner.slots[index]) : update; }];
  },
  useRef(initial) { const [owner, index] = slot(() => ({ current: initial })); return owner.slots[index]; },
  useCallback(callback, deps) {
    const [owner, index] = slot(() => ({ callback, deps }));
    if (!sameDeps(owner.slots[index].deps, deps)) owner.slots[index] = { callback, deps };
    return owner.slots[index].callback;
  },
  useEffect(callback, deps) {
    const [owner, index] = slot(() => ({ deps: undefined, cleanup: undefined }));
    const value = owner.slots[index];
    if (sameDeps(value.deps, deps)) return;
    value.deps = deps;
    owner.effects.push(() => { value.cleanup?.(); value.cleanup = callback(); });
  },
  useSearchParams() {
    const owner = active;
    return [owner.params, (update, options) => {
      const write = () => {
        owner.params = typeof update === 'function' ? update(new URLSearchParams(owner.params)) : update;
        owner.writes.push({ params: owner.params.toString(), options });
      };
      if (owner.queueWrites) owner.pendingWrites.push(write); else write();
    }];
  },
  auth: () => ({ me: active.me }),
  mapView: () => active.view,
  get(path) {
    const owner = active;
    if (path.endsWith('/nearby') && owner.pendingNearby) {
      return new Promise(resolve => owner.pendingNearby.push({ path, resolve }));
    }
    if (path !== '/sites') return Promise.resolve(path.endsWith('/nearby') ? { radiiM: [1000] } : owner.rows[0]);
    return new Promise((resolve, reject) => owner.requests.push({ resolve, reject }));
  },
};

before(async () => {
  Object.defineProperty(globalThis, symbol, { configurable: true, value: bridge });
  const ids = Object.fromEntries(['react', 'jsx', 'router', 'api', 'auth', 'scene', 'openProject', 'layout'].map(n => [n, '\0default-site:'+n]));
  const h = "globalThis[Symbol.for('terre.test.journey.default-site')]";
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'journey-default-site-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (id === 'react-router') return ids.router;
        const path = importer?.replaceAll('\\', '/');
        if ((path?.endsWith('/analysis/JourneySiteSync.tsx') || path?.endsWith('/analysis/site/sites.ts') || path?.endsWith('/lib/useLoad.ts')) && id.endsWith('/api')) return ids.api;
        if (path?.endsWith('/analysis/JourneySiteSync.tsx')) return ({ '../lib/auth': ids.auth, './scene': ids.scene })[id];
        if (path?.endsWith('/analysis/site/sites.ts')) return ({ '../../lib/openProject': ids.openProject, '../layout': ids.layout })[id];
      },
      load(id) {
        if (id === ids.react) return `const h=${h};export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useCallback=(...a)=>h.useCallback(...a),useEffect=(...a)=>h.useEffect(...a);`;
        if (id === ids.jsx) return 'export const Fragment=Symbol.for("react.fragment");export const jsxDEV=(type,props,key)=>({type,props,key}),jsx=jsxDEV,jsxs=jsxDEV;';
        if (id === ids.router) return `export const useSearchParams=()=>${h}.useSearchParams();`;
        if (id === ids.auth) return `export const useAuth=()=>${h}.auth();`;
        if (id === ids.scene) return `export const useMapView=()=>${h}.mapView();`;
        if (id === ids.api) return `export class ApiError extends Error {};export const api={get:path=>${h}.get(path)};`;
        if (id === ids.openProject) return 'export const useOpenProject=()=>({setOpenProject(){}});';
        if (id === ids.layout) return 'export const pad=()=>({top:0,right:0,bottom:0,left:0});';
      },
    }],
  });
  defaults = await server.ssrLoadModule('/src/lib/journeySite.ts');
  ({ JourneySiteSync } = await server.ssrLoadModule('/src/analysis/JourneySiteSync.tsx'));
  ({ useSiteState } = await server.ssrLoadModule('/src/analysis/site/sites.ts'));
});
after(async () => {
  for (const owner of owners) for (const value of owner.slots) value?.cleanup?.();
  await server?.close();
  if (previous) Object.defineProperty(globalThis, symbol, previous); else delete globalThis[symbol];
});
const rows = () => [
  { id: 7, orgId: 10, name: '합성 첫 사업장', lat: 34.8, lng: 127.5 },
  { id: 8, orgId: 10, name: '합성 두 번째 사업장', lat: 35, lng: 127.6 },
  { id: 9, orgId: 20, name: '다른 합성 기업', lat: 35.2, lng: 127.7 },
];
const params = value => new URLSearchParams(value);
const ticks = async () => { await Promise.resolve(); await Promise.resolve(); };
function harness(query = 'framework=TNFD', role = 'CORP') {
  const owner = { slots: [], cursor: 0, effects: [], params: params(query), requests: [], writes: [], pendingWrites: [], queueWrites: false,
    me: { id: 1, role, org: { id: 10 } }, view: null, reloads: 0, rows: rows(), enabled: true };
  // 자동 선택의 URL 갱신도 실제 useSiteState.chooseDefaultSite를 통과한다.
  const chooser = { ...owner, slots: [], cursor: 0, effects: [] };
  Object.defineProperties(chooser, {
    params: { get: () => owner.params, set: value => { owner.params = value; } },
    queueWrites: { get: () => owner.queueWrites },
  });
  const noMap = { setSites() {}, showSiteArea() {}, flyToSite() {} };
  active = chooser;
  const state = useSiteState(noMap, false);
  while (chooser.effects.length) chooser.effects.shift()();
  active = null;
  owners.push(chooser);
  owner.view = { sites: { reload: () => { owner.reloads++; }, chooseDefaultSite: state.chooseDefaultSite } };
  owners.push(owner);
  const render = (component = JourneySiteSync, ...args) => {
    active = owner; owner.cursor = 0;
    let tree;
    try { tree = component(...(args.length ? args : [{ enabled: owner.enabled }]));
      while (owner.effects.length) owner.effects.shift()();
    } finally { active = null; }
    return tree;
  };
  const unmount = () => { for (const value of owner.slots) value?.cleanup?.(); };
  return { owner, render, unmount };
}

test('자동 첫 선택은 원본 주소·목록 순서를 보존하며 site/org와 과거 흐름만 바꾼다', () => {
  const input = params('assessment=31&issue=water&activity=A&evidence=101&framework=TNFD&status=open');
  const before = input.toString(), source = rows().reverse();
  const out = defaults.defaultJourneySite(input, source, 10);
  assert.equal(out.get('site'), '8', '자기 기업의 서버 목록 첫 항목'); assert.equal(out.get('org'), '10');
  for (const key of ['assessment', 'issue', 'activity', 'evidence']) assert.equal(out.has(key), false);
  assert.equal(out.get('framework'), 'TNFD'); assert.equal(out.get('status'), 'open');
  assert.equal(input.toString(), before); assert.deepEqual(source.map(s => s.id), [9, 8, 7]);
});

test('자기 기업만 선택하며 잘못되거나 다른 기업인 org·명시 site는 자동 치환하지 않는다', () => {
  assert.equal(defaults.defaultJourneySite(params('org=10'), rows(), 10).get('site'), '7');
  for (const q of ['org=20', 'org=', 'org=010', 'org=10&org=20', 'site=7', 'site=', 'site=999', 'site=1e2', 'site=7&org=20']) {
    assert.equal(defaults.defaultJourneySite(params(q), rows(), 10), null, q);
  }
  for (const org of [null, undefined, 0, -1, 1.2, Number.MAX_SAFE_INTEGER+1]) assert.equal(defaults.defaultJourneySite(params(''), rows(), org), null);
  assert.equal(defaults.defaultJourneySite(params(''), [], 10), null);
  assert.equal(defaults.defaultJourneySite(params(''), rows().filter(s => s.orgId === 20), 10), null);
});

test('명시적 선택 조회는 유효한 번호·소속만 받고 다른 항목으로 fallback하지 않는다', () => {
  assert.equal(defaults.selectedJourneySite(params('site=8'), rows()).id, 8);
  assert.equal(defaults.selectedJourneySite(params('site=8&org=10'), rows()).id, 8);
  for (const q of ['', 'site=', 'site=999', 'site=08', 'site=-1', 'site=8&org=20', 'site=8&org=', 'site=8&site=7', 'site=8&org=10&org=20']) {
    assert.equal(defaults.selectedJourneySite(params(q), rows()), null, q);
  }
});

test('직접 단계 진입은 목록 뒤 URL에 한 번만 기본 사업장을 replace한다', async () => {
  const h = harness('framework=TNFD&assessment=31&issue=water'); h.render();
  assert.equal(h.owner.requests.length, 1); assert.equal(h.owner.writes.length, 0);
  h.owner.requests[0].resolve(rows()); await ticks(); h.render();
  assert.equal(h.owner.params.get('site'), '7'); assert.equal(h.owner.params.get('org'), '10');
  assert.equal(h.owner.params.get('framework'), 'TNFD'); assert.equal(h.owner.params.has('assessment'), false);
  assert.deepEqual(h.owner.writes[0].options, { replace: true });
  h.render(); await ticks(); h.render(); assert.equal(h.owner.writes.length, 1);
});

test('일반 지도·직원 역할·명시 site 주소는 자동 선택 API를 호출하지 않는다', async () => {
  for (const [enabled, role, query] of [[false, 'CORP', ''], [true, 'CONSULTANT', ''], [true, 'ADMIN', ''], [true, 'CORP', 'site=8&org=10'], [true, 'CORP', 'site=999']]) {
    const h = harness(query, role); h.owner.enabled = enabled; h.render(); await ticks(); h.render();
    assert.equal(h.owner.requests.length, 0); assert.equal(h.owner.writes.length, 0);
  }
});

test('단계에서 지도 이동·직접 새로 진입은 현재 site/org·framework를 그대로 유지한다', async () => {
  const query = 'site=8&org=10&framework=TNFD&assessment=31&issue=water&activity=A';
  const h = harness(query); h.render(); await ticks(); h.render();
  h.owner.enabled = false; h.render(); await ticks(); h.render();
  h.owner.enabled = true; h.render(); await ticks(); h.render();
  assert.equal(h.owner.params.toString(), query); assert.equal(h.owner.writes.length, 0);
});

test('목록 대기 중 수동 선택한 사업장을 늦은 목록이 덮지 않는다', async () => {
  const h = harness(); h.render();
  h.owner.params = params('site=8&org=10&framework=TNFD'); h.render();
  h.owner.requests[0].resolve(rows()); await ticks(); h.render();
  assert.equal(h.owner.params.get('site'), '8'); assert.equal(h.owner.writes.length, 0);
});

test('URL 갱신 직전 새 명시 선택이 생겨도 functional updater가 보존한다', async () => {
  const h = harness(); h.owner.queueWrites = true; h.render();
  h.owner.requests[0].resolve(rows()); await ticks(); h.render();
  assert.equal(h.owner.pendingWrites.length, 1);
  h.owner.params = params('site=8&org=10&framework=TNFD'); h.owner.pendingWrites[0]();
  assert.equal(h.owner.params.get('site'), '8');
});

test('지도 단계로 돌아간 뒤 도착한 이전 목록은 자동 선택하지 않는다', async () => {
  const h = harness(); h.render(); h.owner.enabled = false; h.render();
  h.owner.requests[0].resolve(rows()); await ticks(); h.render();
  assert.equal(h.owner.writes.length, 0); assert.equal(h.owner.params.has('site'), false);
});

test('계정·기업 변경 뒤 이전 계정 응답을 버리고 새 기업 첫 사업장만 선택한다', async () => {
  const h = harness(); h.render();
  h.owner.me = { id: 2, role: 'CORP', org: { id: 20 } }; h.render();
  assert.equal(h.owner.reloads, 1); assert.equal(h.owner.requests.length, 2);
  h.owner.requests[0].resolve(rows().filter(s => s.orgId === 10)); await ticks(); h.render();
  assert.equal(h.owner.writes.length, 0);
  h.owner.requests[1].resolve(rows().filter(s => s.orgId === 20)); await ticks(); h.render();
  assert.equal(h.owner.params.get('site'), '9'); assert.equal(h.owner.params.get('org'), '20');
});

test('목록 실패는 선택 없이 재시도 안내를 주고 성공 뒤에만 기본 선택한다', async () => {
  const h = harness(); h.render(); h.owner.requests[0].reject(new TestApiError('합성 실패'));
  await ticks(); const tree = h.render();
  assert.equal(h.owner.writes.length, 0); const error = tree.props.children;
  assert.equal(error.props.retryLabel, '사업장 다시 확인'); error.props.onRetry(); h.render();
  assert.equal(h.owner.requests.length, 2); h.owner.requests[1].resolve(rows()); await ticks(); h.render();
  assert.equal(h.owner.params.get('site'), '7');
});

test('빈 목록·다른 기업뿐인 목록은 선택·진단·저장을 새로 만들지 않는다', async () => {
  for (const data of [[], rows().filter(s => s.orgId === 20)]) {
    const h = harness(); h.render(); h.owner.requests[0].resolve(data); await ticks(); h.render();
    assert.equal(h.owner.writes.length, 0); assert.equal(h.owner.params.has('site'), false);
  }
});

test('화면 해제 뒤 도착한 응답은 선택을 갱신하지 않는다', async () => {
  const h = harness(); h.render(); h.unmount();
  h.owner.requests[0].resolve(rows()); await ticks();
  assert.equal(h.owner.writes.length, 0);
});

test('실제 지도 사업장 hook도 site/org 불일치를 선택하지 않는다', async () => {
  const h = harness('site=7&org=20');
  const calls = [];
  const map = { setSites: (...args) => calls.push(args), showSiteArea() {}, flyToSite() {} };
  h.render(useSiteState, map, true); h.owner.requests[0].resolve(rows().filter(s => s.orgId === 10));
  await ticks(); const state = h.render(useSiteState, map, true);
  assert.equal(state.site, null); assert.equal(calls.at(-1)[1], null);
});

test('자동 선택은 목록의 좌표로 즉시 10km 시야로 이동하고 늦은 주변 집계가 카메라를 다시 옮기지 않는다', async () => {
  const h = harness('framework=TNFD');
  h.owner.pendingNearby = [];
  const selected = [], flights = [];
  const map = { setSites: (...args) => selected.push(args), showSiteArea() {}, flyToSite: (...args) => flights.push(args) };
  let state = h.render(useSiteState, map, true);
  state.chooseDefaultSite(rows()[0]);
  assert.equal(h.owner.params.get('site'), '7'); assert.equal(h.owner.params.get('org'), '10');
  assert.equal(flights.length, 0, '목록에서 선택 좌표를 확인하기 전에는 이동하지 않는다');
  h.owner.requests[0].resolve(rows().filter(s => s.orgId === 10)); await ticks();
  state = h.render(useSiteState, map, true);
  assert.equal(state.site.id, 7); assert.equal(selected.at(-1)[1], 7);
  assert.equal(h.owner.pendingNearby.length, 1); assert.equal(h.owner.pendingNearby[0].path, '/sites/7/nearby');
  assert.equal(state.nearby.loading, true, '주변 집계를 기다리는 동안에도 카메라 이동은 완료된다');
  assert.equal(flights.length, 1); assert.deepEqual(flights[0][0], [127.5, 34.8]); assert.equal(flights[0][1], 10000);
  await ticks(); state = h.render(useSiteState, map, true);
  assert.equal(flights.length, 1, '상세 응답으로 다시 렌더해도 카메라는 그대로다');
  h.owner.pendingNearby[0].resolve({ radiiM: [1000, 3000, 5000] }); await ticks();
  state = h.render(useSiteState, map, true);
  assert.equal(state.nearby.loading, false); assert.deepEqual(state.radiiM, [1000, 3000, 5000]);
  assert.equal(flights.length, 1, '늦은 주변 집계는 실제 반경만 갱신하고 카메라를 다시 맞추지 않는다');
  state.chooseDefaultSite(rows()[1]); h.render(useSiteState, map, true);
  assert.equal(h.owner.params.get('site'), '7'); assert.equal(flights.length, 1, '기존 선택을 바꾸거나 다시 이동하지 않는다');
});
