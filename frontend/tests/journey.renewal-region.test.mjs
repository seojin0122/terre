// 실제 리뉴얼 MapProvider와 LocateView를 실행한다. hook 실행기·라우터·HTTP·지도는 대역이며 DOM/실서버 검사는 아니다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve as resolvePath } from 'node:path';
import { createServer } from 'vite';

const symbol = Symbol.for('terre.test.journey.renewal-region');
const previous = Object.getOwnPropertyDescriptor(globalThis, symbol);
const oldGlobals = Object.fromEntries(['document', 'innerWidth', 'innerHeight'].map(k => [k, Object.getOwnPropertyDescriptor(globalThis, k)]));
let server, cacheDir, MapProvider, LocateView, isSingleSiteRegion, active, network;
const CACHE_PREFIX = 'terre-renewal-region-test-';
const owners = [];
const same = (a, b) => a && b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]));
const slot = initial => {
  assert.ok(active);
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = initial();
  return { owner, index, value: owner.slots[index] };
};
const bridge = {
  viewState: null,
  useState(initial) {
    const { owner, index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
    return [value, update => {
      const next = typeof update === 'function' ? update(owner.slots[index]) : update;
      if (!Object.is(next, owner.slots[index])) { owner.slots[index] = next; owner.dirty = true; }
    }];
  },
  useRef(initial) { return slot(() => ({ current: initial })).value; },
  useMemo(fn, deps) {
    const memo = slot(() => ({ deps: undefined })).value;
    if (!same(memo.deps, deps)) { memo.deps = deps; memo.value = fn(); }
    return memo.value;
  },
  useCallback(fn, deps) { return bridge.useMemo(() => fn, deps); },
  useEffect(fn, deps) {
    const { owner, value } = slot(() => ({ deps: undefined, cleanup: null }));
    if (same(value.deps, deps)) return;
    value.deps = deps;
    owner.effects.push(() => { value.cleanup?.(); value.cleanup = fn(); });
  },
  useSearchParams() {
    const owner = active;
    owner.setParams ??= update => {
      const next = new URLSearchParams(typeof update === 'function' ? update(new URLSearchParams(owner.params)) : update);
      if (next.toString() !== owner.params.toString()) { owner.params = next; owner.dirty = true; }
    };
    return [new URLSearchParams(owner.params), owner.setParams];
  },
  get(path) { return network.get(path); },
};

before(async () => {
  // 병렬 테스트가 공용 node_modules/.vite를 갱신·삭제하지 않도록 이 실행만의 캐시를 쓴다.
  cacheDir = await mkdtemp(join(tmpdir(), CACHE_PREFIX));
  Object.defineProperty(globalThis, symbol, { configurable: true, value: bridge });
  Object.defineProperty(globalThis, 'document', { configurable: true, value: { getElementById: () => null } });
  Object.defineProperty(globalThis, 'innerWidth', { configurable: true, value: 1440 });
  Object.defineProperty(globalThis, 'innerHeight', { configurable: true, value: 900 });
  const ids = Object.fromEntries(['react', 'jsx', 'router', 'api', 'auth', 'ui', 'map', 'format', 'modals', 'forms', 'hero', 'icon', 'hint', 'diagnosisEntry']
    .map(k => [k, `\0renewal-region-${k}`]));
  const ref = "globalThis[Symbol.for('terre.test.journey.renewal-region')]";
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), cacheDir, configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react', 'react-router'] },
    plugins: [{ name: 'renewal-region-hook-test', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (id === 'react-router') return ids.router;
        const from = importer?.replaceAll('\\', '/');
        if (from?.endsWith('/renewal/analysis/scene.tsx')) return ({ '../lib/api': ids.api, '../lib/auth': ids.auth, '../lib/ui': ids.ui, '../lib/map': ids.map })[id];
        if (from?.endsWith('/renewal/lib/useLoad.ts') && id === './api') return ids.api;
        if (from?.endsWith('/analysis/panels/LocateView.tsx')) return ({
          '../../lib/api': ids.api, '../../lib/format': ids.format, '../../components/Modals': ids.modals,
          '../../components/SiteForm': ids.forms, '../../components/Hero': ids.hero, '../../components/Icon': ids.icon,
          '../../lib/term': ids.hint,
          '../../components/DiagnosisEntry': ids.diagnosisEntry,
        })[id];
      },
      load(id) {
        if (id === ids.react) return `const h=${ref}; export const useState=(...a)=>h.useState(...a), useRef=(...a)=>h.useRef(...a),
          useMemo=(...a)=>h.useMemo(...a), useCallback=(...a)=>h.useCallback(...a), useEffect=(...a)=>h.useEffect(...a);
          export const createContext=value=>({Provider:'provider',value}), useContext=c=>h.viewState??c.value;`;
        if (id === ids.jsx) return `export const Fragment=Symbol.for('react.fragment'); export const jsxDEV=(type,props,key)=>({type,props,key}), jsx=jsxDEV, jsxs=jsxDEV;`;
        if (id === ids.router) return `export const useSearchParams=()=>${ref}.useSearchParams(), Link=({children})=>children;`;
        if (id === ids.api) return `export class ApiError extends Error {} export const api={get:p=>${ref}.get(p)}, getMeta=async()=>({analysis:{radiiKm:[1,5,10]}});`;
        if (id === ids.auth) return `export const useAuth=()=>({me:{id:10,role:'CORP'}});`;
        if (id === ids.ui) return `export const useUI=()=>({fail(){},toast(){},openModal(){}});`;
        if (id === ids.map) return `export const setRadiiKm=()=>{};`;
        if (id === ids.format) return `export const gradeLabel=x=>x, siteIssueText=()=>'', siteLocText=()=>'', siteTone=()=>'', sourceName=x=>x, Src=()=>null, Term=()=>null;`;
        if (id === ids.modals) return `export const ConfirmModal=()=>null;`;
        if (id === ids.forms) return `export const AddSiteModal=()=>null, EditSiteModal=()=>null;`;
        if (id === ids.hero) return `export const Hero=()=>null;`;
        if (id === ids.icon) return `export const Icon=()=>null;`;
        if (id === ids.hint) return `export const infoHint=()=>({});`;
        if (id === ids.diagnosisEntry) return `export const DiagnosisEntryButton=()=>null;`;
      },
    }],
  });
  ({ MapProvider } = await server.ssrLoadModule('/src/renewal/analysis/scene.tsx'));
  ({ LocateView } = await server.ssrLoadModule('/src/renewal/analysis/panels/LocateView.tsx'));
  ({ isSingleSiteRegion } = await server.ssrLoadModule('/src/renewal/analysis/regionSelection.ts'));
});

after(async () => {
  try {
    for (const owner of owners) for (const value of owner.slots) value?.cleanup?.();
    await server?.close();
  } finally {
    if (previous) Object.defineProperty(globalThis, symbol, previous); else delete globalThis[symbol];
    for (const [k, value] of Object.entries(oldGlobals)) {
      if (value) Object.defineProperty(globalThis, k, value); else delete globalThis[k];
    }
    if (cacheDir) {
      const target = resolvePath(cacheDir);
      // Windows에서도 재귀 삭제는 mkdtemp로 만든 임시폴더 한 곳으로만 제한한다.
      assert.equal(dirname(target), resolvePath(tmpdir()), '임시 캐시가 시스템 임시폴더 바로 아래에 있어야 한다');
      assert.ok(basename(target).startsWith(CACHE_PREFIX), '이 테스트가 만든 캐시만 정리한다');
      await rm(target, { recursive: true, force: true, maxRetries: 3, retryDelay: 100 });
    }
  }
});

const A = '4615025000', B = '5181035000';
const site = (id, code) => ({ id, orgId: 10, name: `사업장 ${id}`, lat: 35, lng: 127, regionCode: code,
  regionName: `사업장 지역 ${id}`, areaHa: 1, hasBoundary: false, industryCode: '20111', industryName: '합성 업종' });
const sites = [site(1, A), site(2, B), site(3, null)];
const region = codes => ({ code: codes[0], codes, name: codes.length === 1 ? `단독 ${codes[0]}` : '합산 지역', fullName: '합성 지역',
  level: 'EMD', areaKm2: codes.length === 1 ? 10 : 75, elevation: null, protectedLayer: false,
  protectedAreas: [], protectedTotal: { designations: 0, overlapKm2: 0, shareOfRegion: 0 },
  species: { dataAvailable: true, endangeredCount: codes.length, grade1: 0, grade2: codes.length, note: '합성 관측' } });
const cards = name => [{ ktsn: name, koreanName: name, grade: 'II', displayFields: [] }];

async function harness(params = '') {
  const owner = { slots: [], effects: [], cursor: 0, params: new URLSearchParams(params), dirty: true };
  owners.push(owner);
  const requests = [], calls = [];
  const map = Object.fromEntries(['overview', 'setSites', 'showBoundary', 'flyToSite', 'showRegion', 'fitRegion', 'setRegistry', 'setLayers', 'setMulti']
    .map(name => [name, (...args) => calls.push({ name, args: structuredClone(args) })]));
  map.setHandlers = value => { map.handlers = value; };
  // 카메라 의도 번호: 화면 맞춤 · 전체 지도 명령마다 늘어난다(실제 MapCtl 과 같은 규칙)
  let intent = 0;
  map.cameraIntent = () => intent;
  for (const name of ['overview', 'flyToSite', 'fitRegion']) { const call = map[name]; map[name] = (...args) => { intent++; return call(...args); }; }
  const localNetwork = { get(path) {
    if (path === '/layers') return Promise.resolve({ revision: 'synthetic', layers: [] });
    return new Promise((resolve, reject) => requests.push({ path, resolve, reject, done: false }));
  } };
  let state;
  const render = () => {
    network = localNetwork;
    for (let i = 0; i < 30; i++) {
      owner.dirty = false; active = owner; owner.cursor = 0;
      try { state = MapProvider({ map, children: null }).props.value; } finally { active = null; }
      for (const effect of owner.effects.splice(0)) effect();
      if (!owner.dirty) return state;
    }
    throw new Error('지역 상태가 안정화되지 않았다');
  };
  const settle = async () => {
    for (let n = 0; n < 8; n++) { await Promise.resolve(); if (owner.dirty) render(); }
    return state;
  };
  const pending = path => requests.filter(r => r.path === path && !r.done);
  const reply = (path, value) => {
    const request = pending(path)[0]; assert.ok(request, `${path} 요청이 있어야 한다`);
    request.done = true; request.resolve(structuredClone(value));
  };
  const fail = path => {
    const request = pending(path)[0]; assert.ok(request, `${path} 요청이 있어야 한다`);
    request.done = true; request.reject(new Error('합성 지역 요청 실패'));
  };
  render(); await settle(); reply('/sites', sites); await settle();
  const choose = id => { state.chooseSite(id); render(); };
  const pick = (code, add) => { state.selectRegion(code, add); render(); };
  return { render, settle, reply, fail, pending, requests, calls, choose, pick, state: () => state,
    params: () => owner.params.toString(),
    unmount() { for (const value of owner.slots) value?.cleanup?.(); },
    mode(on) { state.setMulti(on); render(); } };
}

async function resolve(h, codes, species = '단독 종') {
  const q = codes.join(',');
  h.reply(codes.length === 1 ? `/regions/${codes[0]}` : `/regions/summary?codes=${q}`, region(codes));
  h.reply(`/regions/species?codes=${q}`, cards(species));
  await h.settle();
}
async function prepareMulti(h, codes, finish = true) {
  h.pick(codes[0], false); await resolve(h, [codes[0]]);
  h.mode(true); h.pick(codes[1], true);
  if (finish) await resolve(h, codes, '합산 종');
  h.mode(false);
}

test('사업장 지역은 코드 하나가 정확히 일치할 때만 재사용한다', () => {
  assert.equal(isSingleSiteRegion([A], A), true);
  for (const value of [[A, B], [B, A], [], [B], null]) assert.equal(isSingleSiteRegion(value, A), false);
  assert.equal(isSingleSiteRegion([A], null), false);
});

test('등록 응답으로 신규 사업장을 목록에 추가하고 바로 선택한다', async () => {
  const h = await harness();
  const saved = { ...h.state().sites[0], id: 4, name: '신규 사업장' };
  h.state().selectRegisteredSite(saved); h.render();
  assert.equal(h.state().site?.id, saved.id);
  assert.deepEqual(h.state().sites.map(s => s.id), [1, 2, 3, 4]);
  assert.equal(h.requests.filter(r => r.path === '/sites').length, 1);
});

test('등록 창을 닫은 뒤 성공한 사업장은 목록만 갱신하고 현재 선택·주소를 유지한다', async () => {
  const h = await harness('site=2&org=10');
  const saved = { ...sites[0], id: 4, name: '응답 전 창을 닫은 사업장' };
  const params = h.params();
  h.state().selectRegisteredSite(saved, false); h.render();
  assert.equal(h.state().site?.id, 2);
  assert.equal(h.params(), params);
  assert.deepEqual(h.state().sites.map(s => s.id), [1, 2, 3, 4]);
  assert.equal(h.requests.filter(r => r.path === '/sites').length, 1);
  h.state().selectRegisteredSite({ ...saved, name: '동일 사업장 최신 응답' }, false); h.render();
  assert.equal(h.state().sites.length, 4);
  assert.equal(h.state().sites.find(s => s.id === 4).name, '동일 사업장 최신 응답');
});

test('지도 화면을 떠난 뒤의 등록 콜백은 목록·현재 주소·지역 조회를 건드리지 않는다', async () => {
  const h = await harness('site=2&org=10');
  const callback = h.state().selectRegisteredSite;
  const saved = { ...sites[0], id: 4, name: '지도 이탈 후 응답' };
  const params = h.params(), requests = h.requests.length;
  h.unmount();
  callback(saved); h.render();
  assert.deepEqual(h.state().sites.map(s => s.id), [1, 2, 3]);
  assert.equal(h.params(), params);
  assert.equal(h.requests.length, requests);
});

for (const codes of [[A, B], [B, A]]) test(`다중 선택 ${codes.join(',')} 뒤 사업장을 고르면 단독 범위를 즉시 요청한다`, async () => {
  const h = await harness(); await prepareMulti(h, codes);
  assert.equal(h.state().multi, false);
  assert.deepEqual(h.state().region.codes, codes);
  h.choose(1);
  assert.equal(h.state().site.id, 1);
  assert.equal(h.state().region, null, '합산 지역을 사업장 데이터로 재사용하지 않는다');
  assert.deepEqual(h.state().species, []);
  assert.equal(h.state().regionBusy, true);
  assert.equal(h.pending(`/regions/${A}`).length, 1, '주변 집계가 아직 없어도 단독 지역을 먼저 요청한다');
  assert.equal(h.pending('/sites/1/nearby').length, 1);
  assert.equal(h.calls.filter(x => x.name === 'showRegion').at(-1).args[0], null);
  await resolve(h, [A]);
  assert.deepEqual(h.state().region.codes, [A]);
  assert.equal(h.state().species[0].koreanName, '단독 종');
});

test('단독 지역이 일치하는 사업장 재선택은 지역 요청과 이미 받은 값을 유지한다', async () => {
  const h = await harness(); h.choose(1); await resolve(h, [A]);
  const requests = h.requests.length, loaded = h.state().region;
  h.choose(1); await h.settle();
  assert.equal(h.requests.length, requests);
  assert.equal(h.state().region, loaded);
});

test('지역 추가와 같은 사업장 재선택이 한 렌더 전에 겹쳐도 단독 범위를 복구한다', async () => {
  const h = await harness('site=1&org=10'); await resolve(h, [A]); h.mode(true);
  // URL이 최종적으로 같은 site=1이 되어 effect가 다시 실행되지 않는 경우도 선택 동작이 처리한다.
  h.state().selectRegion(B, true);
  h.state().chooseSite(1);
  h.render();
  assert.equal(h.state().site.id, 1);
  assert.equal(h.state().region, null);
  assert.equal(h.pending(`/regions/${A}`).length, 1);
  await resolve(h, [A], '복구한 단독 종');
  await resolve(h, [A, B], '늦은 합산 종');
  assert.deepEqual(h.state().region.codes, [A]);
  assert.equal(h.state().species[0].koreanName, '복구한 단독 종');
});

test('사업장 선택 뒤 늦게 도착한 합산 응답은 단독 지역·종·지도 강조를 덮지 않는다', async () => {
  const h = await harness(); await prepareMulti(h, [A, B], false); h.choose(1);
  await resolve(h, [A], '사업장 단독 종');
  await resolve(h, [A, B], '늦은 합산 종');
  assert.deepEqual(h.state().region.codes, [A]);
  assert.equal(h.state().species[0].koreanName, '사업장 단독 종');
  assert.deepEqual(h.calls.filter(x => x.name === 'showRegion').at(-1).args[0].codes, [A]);
});

test('URL 진입과 다른 사업장 선택도 정확한 단독 범위로 조회하고 역순 응답을 무시한다', async () => {
  const h = await harness('site=1&org=10');
  assert.equal(h.pending(`/regions/${A}`).length, 1);
  h.choose(2); await resolve(h, [B], 'B 종'); await resolve(h, [A], '늦은 A 종');
  assert.equal(h.state().site.id, 2);
  assert.deepEqual(h.state().region.codes, [B]);
  assert.equal(h.state().species[0].koreanName, 'B 종');
});

test('단독 지역 조회 실패도 이전 합산 값으로 돌아가지 않고 다시 불러올 수 있다', async () => {
  const h = await harness(); await prepareMulti(h, [A, B]); h.choose(1);
  h.fail(`/regions/${A}`); h.reply(`/regions/species?codes=${A}`, cards('실패 요청의 종')); await h.settle();
  assert.equal(h.state().region, null);
  assert.deepEqual(h.state().species, []);
  assert.equal(h.state().regionFailed, true);
  h.state().retryRegion(); h.render(); await resolve(h, [A]);
  assert.deepEqual(h.state().region.codes, [A]);
});

test('지역 코드 없는 사업장을 고르면 이전 합산 지역과 대기 응답을 비운다', async () => {
  const h = await harness(); await prepareMulti(h, [A, B], false); h.choose(3);
  await resolve(h, [A, B], '늦은 합산 종');
  assert.equal(h.state().site.id, 3);
  assert.equal(h.state().region, null);
  assert.deepEqual(h.state().species, []);
  assert.equal(h.state().regionBusy, false);
});

const text = node => {
  if (node == null || typeof node === 'boolean') return '';
  if (typeof node !== 'object') return String(node);
  if (Array.isArray(node)) return node.map(text).join(' ');
  return text(typeof node.type === 'function' ? node.type(node.props) : node.props?.children);
};
test('사업장 카드도 이전 합산 지역·종을 표시하지 않고 유효한 단독 지역만 표시한다', () => {
  const app = { me: { role: 'CORP' }, ui: { openModal() {} }, site: sites[0], detail: null, nearby: null,
    sites, sitesLoad: 'ok', regionBusy: true, regionFailed: false, species: cards('화면에 섞이면 안 되는 합산 종'), region: region([A, B]) };
  try {
    bridge.viewState = app;
    const combined = text(LocateView());
    assert.ok(combined.includes('사업장 1'));
    assert.ok(!combined.includes('합산 지역'));
    assert.ok(!combined.includes('화면에 섞이면 안 되는 합산 종'));
    bridge.viewState = { ...app, regionBusy: false, region: region([A]), species: cards('단독 표시 종') };
    const single = text(LocateView());
    assert.ok(single.includes('단독 표시 종'));
    assert.ok(single.includes(`단독 ${A}`));
  } finally { bridge.viewState = null; }
});

test('사업장을 고른 채 다른 지역을 누르면 지역 정보만 바뀌고 작업 중인 사업장은 그대로이며, 선택한 사업장 보기로 돌아온다', async () => {
  const h = await harness('site=1&org=10'); await resolve(h, [A]);
  const params = h.params();
  h.pick(B, false); await resolve(h, [B]);
  assert.equal(h.params(), params, '지역 클릭으로 주소의 사업장 · 고객사가 바뀌지 않는다');
  assert.equal(h.state().site.id, 1);
  assert.deepEqual(h.state().region.codes, [B]);
  assert.equal(h.state().regionFocus, true, '패널은 다른 지역 요약 + 작업 중인 사업장 표시');
  // 사업장 목록을 다시 받아도 사용자가 고른 지역을 사업장 지역으로 되돌리지 않는다
  const reloading = h.state().reloadSites(); h.reply('/sites', sites); await reloading; await h.settle();
  assert.deepEqual(h.state().region.codes, [B]);
  const flights = h.calls.filter(c => c.name === 'flyToSite').length;
  h.state().focusSite(); h.render(); await resolve(h, [A]);
  assert.deepEqual(h.state().region.codes, [A]);
  assert.equal(h.state().regionFocus, false);
  assert.equal(h.calls.filter(c => c.name === 'flyToSite').length, flights + 1, '선택한 사업장 보기는 그 사업장으로 옮긴다');
});

test('사업장이 바뀌어도 지도 상태는 위치를 직접 옮기지 않는다(지도 메뉴 · 진단의 위치는 화면별 기억이 정한다)', async () => {
  const h = await harness('site=1&org=10'); await resolve(h, [A]);
  h.choose(2); await resolve(h, [B]);
  assert.equal(h.calls.some(c => c.name === 'flyToSite' || c.name === 'overview'), false);
  assert.equal(h.state().takeExplicitPick(2), true, '직접 고른 사업장은 지도 메뉴가 그리로 옮길 수 있게 남긴다');
  assert.equal(h.state().takeExplicitPick(2), false, '한 번만 쓴다');
});

test('지역 응답을 기다리는 동안 전체 지도 보기를 누르면 늦게 온 응답은 지역 정보만 바꾸고 지도를 그 지역으로 옮기지 않는다', async () => {
  const h = await harness();
  h.pick(B, false);
  h.state().map.overview();   // 전체 지도 보기
  await resolve(h, [B]);
  assert.deepEqual(h.state().region.codes, [B], '지역 자료는 그대로 받는다');
  assert.equal(h.calls.some(c => c.name === 'fitRegion'), false, '늦은 응답으로 다시 확대하지 않는다');
  // 다른 이동이 없었다면 고른 지역으로 맞춘다
  h.pick(A, false); await resolve(h, [A]);
  assert.equal(h.calls.filter(c => c.name === 'fitRegion').length, 1);
});
