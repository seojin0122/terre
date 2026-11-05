// 실제 useSiteState·SiteSection의 hook/JSX 핸들러를 실행한다. hook·목록 통신·지도·하위 화면만 대역이다.
// DOM/브라우저 클릭·실제 HTTP 검사가 아니며, 사업장 선택 및 저장 콜백의 제품 로직을 복제하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeSymbol = Symbol.for('terre.test.journey.sites');
const previousBridge = Object.getOwnPropertyDescriptor(globalThis, bridgeSymbol);
let server, useSiteState, SiteSection, activeFrame, activeNetwork;
const frames = [];
const sameDeps = (a, b) => a && b && a.length === b.length && a.every((value, i) => Object.is(value, b[i]));
const slot = initial => {
  assert.ok(activeFrame, '제품 hook은 지정한 프레임 안에서 실행한다');
  const owner = activeFrame, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = initial();
  return { owner, index, value: owner.slots[index] };
};
const frame = params => {
  const value = { slots: [], effects: [], cursor: 0, params: new URLSearchParams(params) };
  frames.push(value);
  return value;
};
const bridge = {
  view: null,
  useState(initial) {
    const { owner, index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
    return [value, update => { owner.slots[index] = typeof update === 'function' ? update(owner.slots[index]) : update; }];
  },
  useRef(initial) { return slot(() => ({ current: initial })).value; },
  useCallback(callback, deps) {
    const memo = slot(() => ({ deps: undefined, callback: null })).value;
    if (!sameDeps(memo.deps, deps)) { memo.deps = deps; memo.callback = callback; }
    return memo.callback;
  },
  useEffect(effect, deps) {
    const { owner, value } = slot(() => ({ deps: undefined, cleanup: null }));
    if (sameDeps(value.deps, deps)) return;
    value.deps = deps;
    owner.effects.push(() => { value.cleanup?.(); value.cleanup = effect(); });
  },
  useSearchParams() {
    const owner = activeFrame;
    assert.ok(owner);
    return [new URLSearchParams(owner.params), update => {
      const next = typeof update === 'function' ? update(new URLSearchParams(owner.params)) : update;
      owner.params = new URLSearchParams(next);
    }];
  },
  get: path => activeNetwork.get(path),
};

before(async () => {
  Object.defineProperty(globalThis, bridgeSymbol, { configurable: true, value: bridge });
  const ids = Object.fromEntries(['react', 'jsx', 'router', 'api', 'openProject', 'load', 'layout', 'scene', 'siteCard', 'siteForm']
    .map(name => [name, `\0journey-sites-${name}`]));
  const ref = "globalThis[Symbol.for('terre.test.journey.sites')]";
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'journey-sites-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (id === 'react-router') return ids.router;
        const path = importer?.replaceAll('\\', '/');
        if (!path?.endsWith('/analysis/site/sites.ts') && !path?.endsWith('/analysis/site/SiteSection.tsx')) return;
        return ({ '../../lib/api': ids.api, '../../lib/openProject': ids.openProject,
          '../../lib/useLoad': ids.load, '../layout': ids.layout, '../scene': ids.scene,
          './SiteCard': ids.siteCard, './SiteForm': ids.siteForm })[id];
      },
      load(id) {
        if (id === ids.react) return `const h=${ref};
          export const useState=(...a)=>h.useState(...a), useRef=(...a)=>h.useRef(...a),
          useCallback=(...a)=>h.useCallback(...a), useEffect=(...a)=>h.useEffect(...a);`;
        if (id === ids.jsx) return `export const Fragment=Symbol.for('react.fragment');
          export const jsxDEV=(type,props,key)=>({type,props,key}), jsx=jsxDEV, jsxs=jsxDEV;`;
        if (id === ids.router) return `export const useSearchParams=()=>${ref}.useSearchParams();`;
        if (id === ids.api) return `export class ApiError extends Error {}
          export const api={get:path=>${ref}.get(path)};`;
        if (id === ids.openProject) return 'export const useOpenProject=()=>({setOpenProject(){}});';
        if (id === ids.load) return 'export const useLoad=()=>({data:null,loading:true,error:null,retry(){}});';
        if (id === ids.layout) return 'export const pad=()=>({top:0,right:0,bottom:0,left:0});';
        if (id === ids.scene) return `export const useMapView=()=>${ref}.view;`;
        if (id === ids.siteCard) return 'export function SiteCard(){return null;}';
        if (id === ids.siteForm) return 'export function SiteModal(){return null;}';
      },
    }],
  });
  ({ useSiteState } = await server.ssrLoadModule('/src/analysis/site/sites.ts'));
  ({ SiteSection } = await server.ssrLoadModule('/src/analysis/site/SiteSection.tsx'));
});
after(async () => {
  for (const owner of frames) for (const value of owner.slots) value?.cleanup?.();
  await server?.close();
  if (previousBridge) Object.defineProperty(globalThis, bridgeSymbol, previousBridge);
  else delete globalThis[bridgeSymbol];
});

function render(owner, component, ...args) {
  activeFrame = owner; owner.cursor = 0;
  try { return component(...args); } finally {
    activeFrame = null;
    for (const effect of owner.effects.splice(0)) effect();
  }
}
function nodes(node) {
  if (Array.isArray(node)) return node.flatMap(nodes);
  if (!node || typeof node !== 'object' || !node.props) return [];
  return [node, ...nodes(node.props.children)];
}
function textOf(node) {
  if (Array.isArray(node)) return node.map(textOf).join('');
  if (node == null || typeof node === 'boolean') return '';
  return typeof node === 'object' ? textOf(node.props?.children) : String(node);
}
const site = id => ({ id, orgId: 10, orgName: '합성 기업', name: `합성 사업장 ${id}`, lat: 34.94, lng: 127.5,
  areaHa: null, hasBoundary: false, industryName: null, regionName: null });
const context = 'site=1&org=10&assessment=30&issue=water&activity=restore&evidence=101&framework=TNFD';
const ticks = async () => { await Promise.resolve(); await Promise.resolve(); };

async function harness(params = context, initialSites = [site(1), site(2)]) {
  const owner = frame(params), sectionOwner = frame(''), requests = [];
  const map = { setSites() {}, showSiteArea() {}, flyToSite() {} };
  activeNetwork = { get(path) {
    assert.equal(path, '/sites', '이 검사는 목록 요청만 대역으로 실행한다');
    return new Promise((resolve, reject) => requests.push({ resolve, reject }));
  } };
  let state, tree;
  const renderHook = () => { state = render(owner, useSiteState, map, true); bridge.view = { sites: state }; return state; };
  const renderSection = () => { bridge.view = { sites: state }; tree = render(sectionOwner, SiteSection); return tree; };
  renderHook();
  requests[0].resolve(structuredClone(initialSites)); await ticks(); renderHook();
  return { renderHook, renderSection, requests, state: () => state, params: () => new URLSearchParams(owner.params),
    find(predicate) { const found = nodes(tree).find(predicate); assert.ok(found, '실제 SiteSection JSX 요소를 찾는다'); return found; } };
}
const assertCleared = params => {
  for (const key of ['assessment', 'issue', 'activity', 'evidence']) assert.equal(params.has(key), false, key);
  assert.equal(params.get('framework'), 'TNFD');
};

test('등록 저장 콜백은 목록 갱신 전 서버 응답의 새 사업장·기업을 선택하고 이전 흐름을 지운다', async () => {
  const h = await harness(context, [site(1)]);
  h.renderSection();
  h.find(node => node.type === 'button' && /사업장 등록$/.test(textOf(node))).props.onClick();
  h.renderSection();
  const modal = h.find(node => typeof node.type === 'function' && node.type.name === 'SiteModal');
  const saved = site(9);
  modal.props.onSaved(saved); // 실제 SiteSection.saved → 실제 useSiteState.chooseSite
  assert.equal(h.state().sites.some(row => row.id === saved.id), false, '새 항목은 아직 목록에 없다');
  assert.equal(h.params().get('site'), String(saved.id));
  assert.equal(h.params().get('org'), String(saved.orgId));
  assertCleared(h.params());
  h.renderHook();
  assert.equal(h.requests.length, 2, '등록 후 목록을 새로 받는다');
  h.requests[1].resolve([site(1), saved]); await ticks(); h.renderHook();
  assert.equal(h.state().site.id, saved.id, '재조회 후에도 같은 신규 사업장이 선택된다');
});

test('현재 사업장을 다시 고르면 진단·이슈·활동·근거 선택을 유지한다', async () => {
  const h = await harness();
  h.state().chooseSite(1);
  assert.equal(h.params().toString(), context);
});

test('다른 사업장을 고르면 소속을 유지하며 이전 진단·이슈·활동·근거를 지운다', async () => {
  const h = await harness();
  h.state().chooseSite(2);
  assert.equal(h.params().get('site'), '2');
  assert.equal(h.params().get('org'), '10');
  assertCleared(h.params());
});

test('사업장 선택 해제는 사업장·기업과 이전 흐름을 지운다', async () => {
  const h = await harness();
  h.state().chooseSite(null);
  assert.equal(h.params().has('site'), false);
  assert.equal(h.params().has('org'), false);
  assertCleared(h.params());
});

test('목록에 없고 일치하는 저장 응답도 없는 사업장 번호는 주소를 바꾸지 않는다', async () => {
  const h = await harness();
  h.state().chooseSite(999);
  assert.equal(h.params().toString(), context);
  h.state().chooseSite(999, site(998));
  assert.equal(h.params().toString(), context, '다른 번호의 저장 응답을 사용하지 않는다');
});
