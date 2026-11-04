// 실제 ActionInquiry·Modal의 JSX 핸들러 + 최소 hook 저장소 대역. 실제 DOM/브라우저 클릭 검증은 아니다.
// 이벤트·전송 로직은 제품 코드를 그대로 실행하고, 네트워크만 지연 Promise로 대체한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeSymbol = Symbol.for('terre.test.actionPanel.lifecycle');
const previousBridge = Object.getOwnPropertyDescriptor(globalThis, bridgeSymbol);
let server, ActionInquiry, activeFrame;
const requests = [];
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
};
const frame = () => ({ slots: [], cursor: 0 });
const hookSlot = initial => {
  assert.ok(activeFrame, '제품 hook은 명시한 컴포넌트 프레임 안에서만 실행한다');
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
    useId() { const { index } = hookSlot(null); return `lifecycle-${index}`; },
    useLayoutEffect() { /* dialog.showModal 같은 DOM 효과는 이 검사 범위가 아니다. */ },
    inquire(body) { const pending = deferred(); requests.push({ body: structuredClone(body), ...pending }); return pending.promise; },
  } });
  const reactId = '\0action-lifecycle-react', jsxId = '\0action-lifecycle-jsx', apiId = '\0action-lifecycle-api';
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    ssr: { noExternal: ['react'] },
    plugins: [{ name: 'action-lifecycle-hooks', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return reactId;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return jsxId;
        if (id === '../lib/actionApi' && importer?.replaceAll('\\', '/').endsWith('/components/ActionInquiry.tsx')) return apiId;
      },
      load(id) {
        if (id === reactId) return `
          const hooks = globalThis[Symbol.for('terre.test.actionPanel.lifecycle')];
          export const useState = (...args) => hooks.useState(...args);
          export const useRef = (...args) => hooks.useRef(...args);
          export const useId = (...args) => hooks.useId(...args);
          export const useLayoutEffect = (...args) => hooks.useLayoutEffect(...args);
        `;
        if (id === apiId) return `export const actionApi = { inquire: body => globalThis[Symbol.for('terre.test.actionPanel.lifecycle')].inquire(body) };`;
        if (id === jsxId) return `
          export const Fragment = Symbol.for('react.fragment');
          export const jsxDEV = (type, props, key) => ({ type, props, key });
          export const jsx = jsxDEV;
          export const jsxs = jsxDEV;
        `;
      },
    }],
  });
  ({ ActionInquiry } = await server.ssrLoadModule('/src/components/ActionInquiry.tsx'));
});

after(async () => {
  await server?.close();
  if (previousBridge) Object.defineProperty(globalThis, bridgeSymbol, previousBridge);
  else delete globalThis[bridgeSymbol];
});

function renderIn(owner, component, props) {
  activeFrame = owner; owner.cursor = 0;
  try { return component(props); } finally { activeFrame = null; }
}
function allNodes(node) {
  if (Array.isArray(node)) return node.flatMap(allNodes);
  if (!node || typeof node !== 'object' || !node.props) return [];
  return [node, ...allNodes(node.props.children)];
}
function textOf(node) {
  if (Array.isArray(node)) return node.map(textOf).join('');
  if (node == null || typeof node === 'boolean') return '';
  return typeof node === 'object' ? textOf(node.props?.children) : String(node);
}
function harness(siteId = 7, overrides = {}) {
  const actionFrame = frame(), modalFrame = frame();
  let closed = 0;
  const props = { siteId, groups: [], initialMessage: `사업장 ${siteId} 상담`, contactName: '합성 담당자', email: 'qa@example.invalid',
    onClose: () => { closed++; }, ...overrides };
  let tree;
  const render = () => {
    const modal = renderIn(actionFrame, ActionInquiry, props);
    tree = renderIn(modalFrame, modal.type, modal.props);
    return tree;
  };
  const find = predicate => {
    const node = allNodes(tree).find(predicate);
    assert.ok(node, '실제 제품 JSX에서 요청한 요소를 찾는다');
    return node;
  };
  const labelField = label => allNodes(find(n => n.type === 'label' && textOf(n).startsWith(label)))
    .find(n => ['input', 'textarea', 'select'].includes(n.type));
  const change = (label, value) => {
    const input = labelField(label); assert.ok(input);
    input.props.onChange({ target: { value, checked: value } }); render();
  };
  const submit = () => find(n => n.type === 'form').props.onSubmit({ preventDefault() {} });
  const clickX = () => find(n => n.type === 'button' && n.props['aria-label'] === '닫기').props.onClick();
  const escape = () => {
    let prevented = false;
    find(n => n.type === 'dialog').props.onCancel({ preventDefault() { prevented = true; } });
    assert.equal(prevented, true, 'Esc의 기본 닫기를 막고 부모 닫기 판단을 따른다');
  };
  render();
  return { render, find, change, submit, clickX, escape, labelField, closed: () => closed, text: () => textOf(tree) };
}

test('지연 문의 전송 중 ×·Esc·추가 submit은 닫기와 두 번째 전송을 실행하지 않는다', async () => {
  requests.length = 0;
  const h = harness(); h.change('문의 처리를 위한 개인정보', true);
  const sending = h.submit();
  h.clickX(); h.escape(); // 상태 재렌더 전에도 pending ref로 막아야 한다.
  h.render();
  assert.equal(requests.length, 1);
  assert.equal(h.find(n => n.type === 'fieldset').props.disabled, true);
  h.clickX(); h.escape(); await h.submit();
  const closedWhileSending = h.closed(), sentWhilePending = requests.length;
  requests[0].resolve({ id: 1, ticketNo: 'SYN-1', status: 'NEW' }); await sending; h.render();
  assert.equal(closedWhileSending, 0, 'pending 요청을 버리고 새 양식을 열 수 없도록 모든 닫기 경로를 막는다');
  assert.equal(sentWhilePending, 1);
  assert.match(h.text(), /SYN-1/);
  h.find(n => n.type === 'button' && textOf(n) === '확인').props.onClick();
  assert.equal(h.closed(), 1, '접수 완료 후에는 확인으로 닫을 수 있다');
});

test('실패 후 연락처·본문·동의를 유지하며 재시도 한 번과 성공 후 닫기를 허용한다', async () => {
  requests.length = 0;
  const h = harness();
  h.change('담당자', '수정 담당자'); h.change('이메일', 'retry@example.invalid');
  h.change('문의 내용', '실패해도 보존할 문의'); h.change('문의 처리를 위한 개인정보', true);
  const first = h.submit(); h.render();
  const original = structuredClone(requests[0].body);
  requests[0].reject(new Error('synthetic delayed failure')); await first; h.render();
  assert.equal(h.find(n => n.type === 'fieldset').props.disabled, false);
  assert.equal(h.labelField('담당자').props.value, original.contactName);
  assert.equal(h.labelField('이메일').props.value, original.email);
  assert.equal(h.labelField('문의 내용').props.value, original.message);
  assert.equal(h.labelField('문의 처리를 위한 개인정보').props.checked, true);
  assert.match(h.text(), /문의를 보내지 못했습니다/);
  const second = h.submit(); h.render(); await h.submit();
  assert.equal(requests.length, 2);
  assert.deepEqual(requests[1].body, original);
  requests[1].resolve({ id: 2, ticketNo: 'SYN-2', status: 'NEW' }); await second; h.render();
  assert.match(h.text(), /SYN-2/); assert.doesNotMatch(h.text(), /문의를 보내지 못했습니다/);
  h.clickX(); assert.equal(h.closed(), 1);
});

test('명시 동의 전에는 전송하지 않고 일반 양식은 ×와 Esc로 닫을 수 있다', async () => {
  requests.length = 0;
  const h = harness(); await h.submit(); h.render();
  assert.equal(requests.length, 0); assert.match(h.text(), /개인정보 수집·이용에 동의/);
  h.clickX(); h.escape(); assert.equal(h.closed(), 2);
});

test('선택 맥락은 전송하고 다른 그룹을 고르면 활동과 자동 본문을 함께 바꾼다', async () => {
  requests.length = 0;
  const h = harness(7, { groups: [{ code: 'G1', name: '첫 그룹', issueCode: 'I1' }, { code: 'G2', name: '둘째 그룹', issueCode: 'I2' }],
    group: 'G1', assessmentId: 11, issueCode: 'I1', activityCode: 'A1', initialMessage: '이슈 I1 / 활동 후보 A1',
    messageForGroup: group => group?.code === 'G2' ? '이슈 I2 / 관심 그룹 G2' : '이슈 I1' });
  h.change('관심 활동', 'G2');
  assert.equal(h.labelField('문의 내용').props.value, '이슈 I2 / 관심 그룹 G2');
  h.change('문의 처리를 위한 개인정보', true);
  const pending = h.submit();
  assert.equal(requests[0].body.assessmentId, 11); assert.equal(requests[0].body.issueCode, 'I2');
  assert.equal(requests[0].body.activityGroup, 'G2'); assert.equal(requests[0].body.activityCode, undefined);
  assert.doesNotMatch(requests[0].body.message, /A1/);
  requests[0].resolve({ id: 3, ticketNo: 'SYN-3', status: 'NEW' }); await pending;
});

test('같은 그룹명이 여러 이슈에 있어도 원래 이슈를 유지하고 직접 쓴 본문은 덮지 않는다', async () => {
  requests.length = 0;
  const h = harness(7, { groups: [{ code: 'G1', name: '첫 그룹', issueCode: 'I1' }, { code: 'G1', name: '첫 그룹', issueCode: 'I2' }],
    group: 'G1', assessmentId: 11, issueCode: 'I2', activityCode: 'A2', initialMessage: '이슈 I2 / 활동 후보 A2',
    messageForGroup: () => '새 자동 본문' });
  h.change('문의 내용', '제가 직접 쓴 상담 내용'); h.change('관심 활동', 'G1');
  h.change('문의 처리를 위한 개인정보', true);
  const pending = h.submit();
  assert.equal(requests[0].body.issueCode, 'I2'); assert.equal(requests[0].body.activityCode, 'A2');
  assert.equal(requests[0].body.message, '제가 직접 쓴 상담 내용');
  requests[0].resolve({ id: 4, ticketNo: 'SYN-4', status: 'NEW' }); await pending;
});

test('일반 상담 전송은 과거 진단이나 이슈 활동 식별자를 자동 첨부하지 않는다', async () => {
  requests.length = 0;
  const h = harness(); h.change('문의 처리를 위한 개인정보', true);
  const pending = h.submit();
  for (const key of ['assessmentId', 'issueCode', 'activityCode']) assert.equal(Object.hasOwn(requests[0].body, key), false);
  assert.equal(requests[0].body.activityGroup, null);
  requests[0].resolve({ id: 5, ticketNo: 'SYN-5', status: 'NEW' }); await pending;
});
