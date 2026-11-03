// 실제 AdminServiceSettings 의 JSX 핸들러 + 최소 hook 저장소 대역. 실제 DOM/브라우저 클릭 검증은 아니다.
// 저장 로직은 제품 코드를 그대로 실행하고, 네트워크(adminServiceSettingsApi)와 설정 받기(useLoad)만 대역으로 바꾼다
// (adminFrameworks.lifecycle.test.mjs 와 같은 방식). 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeSymbol = Symbol.for('terre.test.serviceSettings.lifecycle');
const previousBridge = Object.getOwnPropertyDescriptor(globalThis, bridgeSymbol);
let server, AdminServiceSettings, ApiError, activeFrame;
const bridge = { requests: [], retries: 0, load: { data: undefined, error: undefined, loading: false } };
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};
const hookSlot = initial => {
  assert.ok(activeFrame, '제품 hook 은 명시한 컴포넌트 프레임 안에서만 실행한다');
  const owner = activeFrame, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = typeof initial === 'function' ? initial() : initial;
  return { owner, index };
};

before(async () => {
  Object.defineProperty(globalThis, bridgeSymbol, { configurable: true, value: {
    useState(initial) {
      const { owner, index } = hookSlot(initial);
      return [owner.slots[index], update => { owner.slots[index] = typeof update === 'function' ? update(owner.slots[index]) : update; }];
    },
    useRef(initial) { const { owner, index } = hookSlot(() => ({ current: initial })); return owner.slots[index]; },
    useLoad() { return { ...bridge.load, retry: () => { bridge.retries += 1; } }; },
    send(body) { const pending = deferred(); bridge.requests.push({ body: structuredClone(body), ...pending }); return pending.promise; },
  } });
  const ids = { react: '\0ss-lifecycle-react', jsx: '\0ss-lifecycle-jsx', api: '\0ss-lifecycle-api', load: '\0ss-lifecycle-load', title: '\0ss-lifecycle-title' };
  const fromPage = importer => importer?.replaceAll('\\', '/').endsWith('/pages/AdminServiceSettings.tsx');
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react'] },
    plugins: [{ name: 'ss-lifecycle-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (!fromPage(importer)) return;
        if (id === '../lib/api') return ids.api;
        if (id === '../lib/useLoad') return ids.load;
        if (id === './usePageTitle') return ids.title;
      },
      load(id) {
        const hooks = `globalThis[Symbol.for('terre.test.serviceSettings.lifecycle')]`;
        if (id === ids.react) return `
          export const useState = (...a) => ${hooks}.useState(...a);
          export const useRef = (...a) => ${hooks}.useRef(...a);
        `;
        if (id === ids.jsx) return `
          export const Fragment = Symbol.for('react.fragment');
          export const jsxDEV = (type, props, key) => ({ type, props, key });
          export const jsx = jsxDEV;
          export const jsxs = jsxDEV;
        `;
        // ApiError · 상수는 진짜를 쓴다(failureIsKnown 이 진짜 api.ts 의 ApiError 로 가린다)
        if (id === ids.api) return `
          export { ApiError, DEFAULT_SPECIES_FIELDS, SPECIES_FIELD_ROLES } from '/src/lib/api.ts';
          export const adminServiceSettingsApi = { get: () => {}, update: body => ${hooks}.send(body) };
        `;
        if (id === ids.load) return `export const useLoad = () => ${hooks}.useLoad();`;
        if (id === ids.title) return 'export const usePageTitle = () => {};';
      },
    }],
  });
  ({ AdminServiceSettings } = await server.ssrLoadModule('/src/pages/AdminServiceSettings.tsx'));
  ({ ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});

after(async () => {
  await server?.close();
  if (previousBridge) Object.defineProperty(globalThis, bridgeSymbol, previousBridge);
  else delete globalThis[bridgeSymbol];
});

const BASE = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];
const SOURCE = 'source.00000000000000000a01';
const SETTINGS = {
  paywallEnabled: false, freeIssueGroups: ['FIRST'], freeIssueLimit: 3,
  speciesFieldsByRole: { CORP: BASE, CONSULTANT: BASE, ADMIN: BASE },
  availableSpeciesFields: [...BASE, SOURCE].map(key => ({ key, label: key })),
  status: 'AVAILABLE',
};

beforeEach(() => {
  bridge.requests.length = 0;
  bridge.retries = 0;
  bridge.load = { data: structuredClone(SETTINGS), error: undefined, loading: false };
});

/** 화면 하나. render() 는 hook 저장소를 이어 쓰며 다시 그리고, 안쪽 함수 컴포넌트(hook 없음)까지 펼친다 */
function page() {
  const owner = { slots: [], cursor: 0 };
  return () => {
    activeFrame = owner; owner.cursor = 0;
    let tree;
    try { tree = AdminServiceSettings(); } finally { activeFrame = null; }
    return nodes(tree);
  };
}
function nodes(node) {
  if (Array.isArray(node)) return node.flatMap(nodes);
  if (!node || typeof node !== 'object' || !node.props) return [];
  if (typeof node.type === 'function') return [node, ...nodes(node.type(node.props))];
  return [node, ...nodes(node.props.children)];
}
const text = node => (typeof node === 'string' || typeof node === 'number' ? String(node)
  : Array.isArray(node) ? node.map(text).join('') : node?.props ? text(node.props.children) : '');
const allText = tree => tree.filter(n => typeof n.type === 'string').map(n => text(n.props.children)).join(' ');
const button = (tree, label) => tree.find(n => n.type === 'button' && text(n.props.children) === label);
const inputs = tree => tree.filter(n => n.type === 'input');
/** value 가 같은 체크박스 중 n 번째(역할 항목은 기업 담당자 · 컨설턴트 · 시스템 관리자 순) */
const box = (tree, value, n = 0) => inputs(tree).filter(i => i.props.value === value)[n];
const paywall = tree => inputs(tree).find(i => i.props.type === 'checkbox' && i.props.value === undefined);
const limit = tree => inputs(tree).find(i => i.props.id === 'ss-limit');
const submit = tree => tree.find(n => n.type === 'form').props.onSubmit({ preventDefault() {} });

test('설정을 받는 중 · 받지 못함(다시 시도)을 따로 보인다', () => {
  bridge.load = { data: undefined, error: undefined, loading: true };
  assert.ok(allText(page()()).includes('설정을 불러오는 중입니다'));
  bridge.load = { data: undefined, error: '권한이 없습니다.', loading: false };
  const tree = page()();
  assert.ok(allText(tree).includes('권한이 없습니다.'));
  button(tree, '다시 시도').props.onClick();
  assert.equal(bridge.retries, 1);
});

test('바꾸고 저장: 같은 틱에 두 번 눌러도 요청은 하나, 네 항목 묶음으로 보내고 성공하면 서버 값으로 다시 그린다', async () => {
  const render = page();
  paywall(render()).props.onChange({ target: { checked: true } });
  box(render(), 'CHECK').props.onChange();
  limit(render()).props.onChange({ target: { value: ' 5 ' } });
  box(render(), 'scientificName', 0).props.onChange();
  box(render(), SOURCE, 0).props.onChange();
  box(render(), 'ktsn', 1).props.onChange();

  const tree = render();
  const first = submit(tree);
  const second = submit(tree);
  assert.equal(bridge.requests.length, 1);
  assert.deepEqual(bridge.requests[0].body, {
    paywallEnabled: true, freeIssueGroups: ['FIRST', 'CHECK'], freeIssueLimit: 5,
    speciesFieldsByRole: { CORP: ['ktsn', 'koreanName', 'taxonGroup', SOURCE], CONSULTANT: ['koreanName', 'scientificName', 'taxonGroup'], ADMIN: BASE },
  });
  const busy = render();
  assert.ok(button(busy, '저장 중…').props.disabled);
  assert.ok(inputs(busy).every(i => i.props.disabled), '저장 중에는 입력을 막는다');

  const stored = { ...SETTINGS, ...bridge.requests[0].body };
  bridge.requests[0].resolve(stored);
  await Promise.all([first, second]);
  const done = render();
  assert.equal(bridge.retries, 0, '서버가 돌려준 값을 쓰고 다시 받지 않는다');
  assert.ok(allText(done).includes('설정을 저장했습니다.'));
  assert.equal(limit(done).props.value, '5');
  assert.equal(box(done, SOURCE, 0).props.checked, true);
  assert.ok(button(done, '저장').props.disabled, '저장된 값과 같으면 다시 저장할 게 없다');
});

test('관리자가 아니라 403 이면 권한 안내를 보이고, 입력은 그대로 두며 다시 받지 않는다', async () => {
  const render = page();
  limit(render()).props.onChange({ target: { value: '9' } });
  const pending = submit(render());
  bridge.requests[0].reject(new ApiError(403, '권한이 없습니다.', 'FORBIDDEN'));
  await pending;
  const tree = render();
  assert.ok(allText(tree).includes('설정은 시스템 관리자만 바꿀 수 있습니다.'));
  assert.equal(limit(tree).props.value, '9');
  assert.equal(bridge.retries, 0);
});

test('400 이면 서버 문구를 보이고 입력을 남긴다', async () => {
  const render = page();
  box(render(), SOURCE, 2).props.onChange();
  const pending = submit(render());
  bridge.requests[0].reject(new ApiError(400, '역할별 표시 항목을 허용 목록에서 골라 주세요.', 'INVALID_REQUEST'));
  await pending;
  const tree = render();
  assert.ok(allText(tree).includes('저장하지 못했습니다. 역할별 표시 항목을 허용 목록에서 골라 주세요.'));
  assert.equal(box(tree, SOURCE, 2).props.checked, true);
});

test('결과를 모르면(연결 끊김 · 5xx) 단정하지 않고 설정을 다시 받는다. 입력은 남긴다', async () => {
  const render = page();
  limit(render()).props.onChange({ target: { value: '7' } });
  const pending = submit(render());
  bridge.requests[0].reject(new ApiError(503, '잠시 뒤에 다시 시도해 주세요.'));
  await pending;
  const tree = render();
  assert.equal(bridge.retries, 1);
  assert.ok(allText(tree).includes('저장 결과를 확인하지 못했습니다.'));
  assert.equal(limit(tree).props.value, '7');
});

test('화면 검사에 걸리면 보내지 않는다(그룹 없음). 변경 취소하면 서버 값으로 돌아간다', async () => {
  const render = page();
  box(render(), 'FIRST').props.onChange();
  await submit(render());
  assert.equal(bridge.requests.length, 0);
  assert.ok(allText(render()).includes('이슈 그룹을 하나 이상 골라 주세요.'));
  button(render(), '변경 취소').props.onClick();
  const tree = render();
  assert.equal(box(tree, 'FIRST').props.checked, true);
  assert.ok(!allText(tree).includes('이슈 그룹을 하나 이상 골라 주세요.'));
});

test('"기본 4개로" 는 그 역할만 기본 4개로 되돌린다', () => {
  bridge.load = { data: { ...structuredClone(SETTINGS), speciesFieldsByRole: { CORP: [SOURCE], CONSULTANT: [], ADMIN: BASE } }, error: undefined, loading: false };
  const render = page();
  const resets = render().filter(n => n.type === 'button' && text(n.props.children) === '기본 4개로');
  resets[1].props.onClick();
  const tree = render();
  assert.deepEqual(BASE.map(k => box(tree, k, 1).props.checked), [true, true, true, true]);
  assert.equal(box(tree, SOURCE, 0).props.checked, true, '다른 역할은 그대로');
  assert.equal(box(tree, 'ktsn', 0).props.checked, false);
});
