// 실제 AdminFrameworks 의 JSX 핸들러 + 최소 hook 저장소 대역. 실제 DOM/브라우저 클릭 검증은 아니다.
// 등록 · 수정 로직은 제품 코드를 그대로 실행하고, 네트워크(adminFrameworkApi)와 목록 받기(useLoad)만 대역으로 바꾼다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeSymbol = Symbol.for('terre.test.adminFrameworks.lifecycle');
const previousBridge = Object.getOwnPropertyDescriptor(globalThis, bridgeSymbol);
let server, AdminFrameworks, ApiError, activeFrame;
const bridge = { requests: [], retries: 0, list: { data: undefined, error: undefined, loading: false } };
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
    useLoad() { return { ...bridge.list, retry: () => { bridge.retries += 1; } }; },
    send(kind, args) { const pending = deferred(); bridge.requests.push({ kind, args: structuredClone(args), ...pending }); return pending.promise; },
  } });
  const ids = { react: '\0fw-lifecycle-react', jsx: '\0fw-lifecycle-jsx', api: '\0fw-lifecycle-api', load: '\0fw-lifecycle-load', title: '\0fw-lifecycle-title' };
  const fromPage = importer => importer?.replaceAll('\\', '/').endsWith('/pages/AdminFrameworks.tsx');
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react'] },
    plugins: [{ name: 'fw-lifecycle-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        if (!fromPage(importer)) return;
        if (id === '../lib/api') return ids.api;
        if (id === '../lib/useLoad') return ids.load;
        if (id === './usePageTitle') return ids.title;
      },
      load(id) {
        const hooks = `globalThis[Symbol.for('terre.test.adminFrameworks.lifecycle')]`;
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
        // ApiError 는 진짜를 쓴다(failureIsKnown 이 진짜 api.ts 의 ApiError 로 가린다)
        if (id === ids.api) return `
          export { ApiError } from '/src/lib/api.ts';
          export const adminFrameworkApi = {
            register: body => ${hooks}.send('register', [body]),
            update: (code, body) => ${hooks}.send('update', [code, body]),
          };
        `;
        if (id === ids.load) return `export const useLoad = () => ${hooks}.useLoad();`;
        if (id === ids.title) return 'export const usePageTitle = () => {};';
      },
    }],
  });
  ({ AdminFrameworks } = await server.ssrLoadModule('/src/pages/AdminFrameworks.tsx'));
  ({ ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});

after(async () => {
  await server?.close();
  if (previousBridge) Object.defineProperty(globalThis, bridgeSymbol, previousBridge);
  else delete globalThis[bridgeSymbol];
});

const ITEMS = [
  { code: 'SYN_A', name: '합성 기준 A', version: '2000', sort: 1 },
  { code: 'SYN_B', name: '합성 기준 B', version: null, sort: 2 },
];

beforeEach(() => {
  bridge.requests.length = 0;
  bridge.retries = 0;
  bridge.list = { data: structuredClone(ITEMS), error: undefined, loading: false };
});

/** 화면 하나. render() 는 hook 저장소를 이어 쓰며 다시 그리고, 안쪽 함수 컴포넌트(hook 없음)까지 펼친다 */
function page() {
  const owner = { slots: [], cursor: 0 };
  return () => {
    activeFrame = owner; owner.cursor = 0;
    let tree;
    try { tree = AdminFrameworks(); } finally { activeFrame = null; }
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
const button = (tree, label) => tree.find(n => n.type === 'button' && (text(n.props.children) === label || n.props['aria-label'] === label));
const input = (tree, id) => tree.find(n => n.type === 'input' && n.props.id === id);
const type = (tree, id, value) => input(tree, id).props.onChange({ target: { value } });
const submit = tree => tree.find(n => n.type === 'form').props.onSubmit({ preventDefault() {} });
const fill = (render, values) => {
  for (const [k, v] of Object.entries(values)) type(render(), `fw-${k}`, v);
};

test('등록: 같은 틱에 두 번 눌러도 요청은 하나, 처리 중 표시 → 성공하면 폼을 비우고 목록을 다시 받는다', async () => {
  const render = page();
  fill(render, { code: ' SYN_C ', name: ' 합성 기준 C ', version: ' ', sort: ' 3 ' });
  const tree = render();
  const first = submit(tree);
  const second = submit(tree);
  assert.equal(bridge.requests.length, 1);
  assert.deepEqual(bridge.requests[0].args, [{ code: 'SYN_C', name: '합성 기준 C', version: null, sort: 3 }], '앞뒤 공백을 잘라 보낸다');

  const busy = render();
  assert.equal(button(busy, '등록 중…').props.disabled, true);
  assert.ok(input(busy, 'fw-code').props.disabled);
  assert.equal(button(busy, 'SYN_A 수정').props.disabled, true, '다른 요청도 막는다');
  assert.equal(bridge.retries, 0, '응답 전에는 목록을 건드리지 않는다');

  bridge.requests[0].resolve({ code: 'SYN_C', name: '합성 기준 C', version: null, sort: 3 });
  await Promise.all([first, second]);
  const done = render();
  assert.equal(bridge.retries, 1);
  assert.ok(allText(done).includes('SYN_C 공시 기준을 등록했습니다.'));
  assert.equal(input(done, 'fw-code').props.value, '');
  assert.equal(button(done, '등록').props.disabled, false);
});

test('등록이 4xx 로 거절되면 서버 문구를 보이고 목록 · 입력값을 그대로 둔다', async () => {
  const render = page();
  fill(render, { code: 'SYN_C', name: '합성', sort: '3' });
  const pending = submit(render());
  bridge.requests[0].reject(new ApiError(409, '이미 등록된 공시 기준 코드입니다.', 'FRAMEWORK_ALREADY_EXISTS'));
  await pending;
  const tree = render();
  assert.equal(bridge.retries, 0, '실패하면 목록을 다시 받거나 바꾸지 않는다');
  assert.ok(allText(tree).includes('등록하지 못했습니다. 이미 등록된 공시 기준 코드입니다.'));
  assert.equal(input(tree, 'fw-code').props.value, 'SYN_C');
  assert.equal(button(tree, '등록').props.disabled, false);
});

test('등록 결과를 모르면(연결 끊김) 단정하지 않고 목록을 다시 받는다', async () => {
  const render = page();
  fill(render, { code: 'SYN_C', name: '합성', sort: '3' });
  const pending = submit(render());
  bridge.requests[0].reject(new ApiError(0, '서버에 연결하지 못했습니다.'));
  await pending;
  assert.equal(bridge.retries, 1);
  assert.ok(allText(render()).includes('등록 결과를 확인하지 못했습니다.'));
});

test('화면 미리 검사에 걸리면 요청을 보내지 않고 칸 아래에 알린다(키만 같은 코드)', async () => {
  const render = page();
  fill(render, { code: 'syn a', name: '합성', sort: '3' });
  await submit(render());
  assert.equal(bridge.requests.length, 0);
  assert.ok(allText(render()).includes('대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 등록할 수 없습니다.'));
});

test('수정: 행을 열어 값을 바꾸고 저장. 실패하면 입력을 남기고, 성공하면 닫고 목록을 다시 받는다', async () => {
  const render = page();
  button(render(), 'SYN_B 수정').props.onClick();
  let tree = render();
  assert.equal(input(tree, 'fw-edit-name').props.value, '합성 기준 B');
  assert.equal(input(tree, 'fw-edit-sort').props.value, '2');
  type(tree, 'fw-edit-name', ' 합성 기준 B2 ');
  type(render(), 'fw-edit-version', '2001');

  tree = render();
  const first = button(tree, '저장').props.onClick();
  button(tree, '저장').props.onClick();
  assert.equal(bridge.requests.length, 1);
  assert.deepEqual(bridge.requests[0].args, ['SYN_B', { name: '합성 기준 B2', version: '2001', sort: 2 }]);
  assert.equal(button(render(), '저장 중…').props.disabled, true);
  bridge.requests[0].reject(new ApiError(404, '공시 기준을 찾을 수 없습니다.', 'FRAMEWORK_NOT_FOUND'));
  await first;
  tree = render();
  assert.equal(bridge.retries, 0);
  assert.ok(allText(tree).includes('수정하지 못했습니다. 공시 기준을 찾을 수 없습니다.'));
  assert.equal(input(tree, 'fw-edit-name').props.value, ' 합성 기준 B2 ', '실패하면 입력값을 그대로 둔다');

  const second = button(tree, '저장').props.onClick();
  bridge.requests[1].resolve({ code: 'SYN_B', name: '합성 기준 B2', version: '2001', sort: 2 });
  await second;
  tree = render();
  assert.equal(bridge.retries, 1);
  assert.equal(input(tree, 'fw-edit-name'), undefined, '저장하면 수정 행을 닫는다');
  assert.ok(allText(tree).includes('SYN_B 공시 기준을 수정했습니다.'));
});

test('sort 를 모르는 목록에서 수정하면 정렬 칸이 비어 있고, 다시 입력하기 전에는 보내지 않는다', async () => {
  bridge.list = { data: ITEMS.map(({ sort: _sort, ...f }) => f), error: undefined, loading: false };
  const render = page();
  button(render(), 'SYN_A 수정').props.onClick();
  const tree = render();
  assert.equal(input(tree, 'fw-edit-sort').props.value, '');
  await button(tree, '저장').props.onClick();
  assert.equal(bridge.requests.length, 0);
  assert.ok(allText(render()).includes('정렬 순서를 입력해 주세요.'));
});
