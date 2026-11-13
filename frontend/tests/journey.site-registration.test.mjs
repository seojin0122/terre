// 실제 AddSiteModal을 AST로 추출해 실행한다. hook 저장소·라우터·HTTP만 대역이다.
// 취소/X는 모달 언마운트로 모방한다. 실제 DOM 클릭·React DOM·실서버 검사는 아니다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';

const source = ts.createSourceFile('SiteForm.tsx',
  readFileSync(new URL('../src/renewal/components/SiteForm.tsx', import.meta.url), 'utf8'),
  ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const modal = source.statements.find(node => ts.isFunctionDeclaration(node) && node.name?.text === 'AddSiteModal');
assert.ok(modal, '실제 사업장 등록 모달이 있어야 한다');
const executable = ts.transpileModule(modal.getText(source), {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX },
}).outputText;

const SITE = { id: 21, orgId: 10, name: '합성 등록 사업장', lat: 35.1, lng: 127.1 };
const BODY = { name: SITE.name, lat: SITE.lat, lng: SITE.lng, industryCode: null };
const OPENING = { key: 'opening-map', pathname: '/map', search: '?site=11&org=10' };
const sameDeps = (a, b) => !!a && !!b && a.length === b.length && a.every((value, i) => Object.is(value, b[i]));
const nodes = node => Array.isArray(node) ? node.flatMap(nodes)
  : node && typeof node === 'object' && node.props ? [node, ...nodes(node.props.children)] : [];
const text = node => typeof node === 'string' || typeof node === 'number' ? String(node)
  : Array.isArray(node) ? node.map(text).join('') : node?.props ? text(node.props.children) : '';

function harness() {
  const owner = { slots: [], cursor: 0, effects: [], location: { ...OPENING }, unmounted: false,
    updatesAfterUnmount: 0, stateUpdates: 0 };
  const requests = [], completions = [], events = [];
  let tree, contextError;
  const slot = initial => {
    const index = owner.cursor++;
    if (!(index in owner.slots)) owner.slots[index] = initial();
    return { index, value: owner.slots[index] };
  };
  const ui = { closeModal: () => unmount() };
  const api = {
    post(path, body) {
      events.push('post');
      return new Promise((resolve, reject) => requests.push({ path, body, resolve, reject }));
    },
    assertCurrent() { events.push('assertCurrent'); if (contextError) throw contextError; },
  };
  const SiteForm = () => null, Link = () => null;
  const jsx = (type, props, key) => ({ type, props, key });
  const context = createContext({
    exports: {}, SiteForm, Link,
    require(id) {
      assert.equal(id, 'react/jsx-runtime', '추출한 함수의 JSX 런타임만 대역으로 제공한다');
      return { jsx, jsxs: jsx, Fragment: Symbol.for('react.fragment') };
    },
    useUI: () => ui,
    useBoundApi: () => api,
    useLocation: () => owner.location,
    useState(initial) {
      const { index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
      return [value, update => {
        owner.stateUpdates++;
        if (owner.unmounted) owner.updatesAfterUnmount++;
        owner.slots[index] = typeof update === 'function' ? update(owner.slots[index]) : update;
      }];
    },
    useRef(initial) { return slot(() => ({ current: initial })).value; },
    useEffect(callback, deps) {
      const effect = slot(() => ({ deps: undefined, callback: null, cleanup: null })).value;
      effect.callback = callback;
      if (sameDeps(effect.deps, deps)) return;
      effect.deps = deps;
      owner.effects.push(() => { effect.cleanup?.(); effect.cleanup = callback(); });
    },
  });
  const AddSiteModal = runInContext(`${executable}\nexports.AddSiteModal;`, context);
  const render = () => {
    assert.equal(owner.unmounted, false, '해제한 모달을 다시 그리지 않는다');
    owner.cursor = 0;
    tree = AddSiteModal({ onDone: (saved, select) => { events.push('onDone'); completions.push({ saved, select }); } });
    for (const effect of owner.effects.splice(0)) effect();
    return tree;
  };
  const unmount = () => {
    owner.unmounted = true;
    for (const effect of owner.slots) effect?.cleanup?.();
  };
  render();
  return {
    requests, completions, events, render,
    submit() {
      const form = nodes(tree).find(node => node.type === SiteForm);
      assert.ok(form, '실제 모달의 사업장 입력 제출 콜백을 사용한다');
      return form.props.onSubmit(BODY);
    },
    navigate(location) { owner.location = { ...location }; render(); },
    unmount,
    replayEffects() {
      const effects = owner.slots.filter(effect => typeof effect?.callback === 'function');
      for (const effect of effects) effect.cleanup?.();
      for (const effect of effects) effect.cleanup = effect.callback();
    },
    changeSession(error) { contextError = error; },
    tree: () => tree,
    updatesAfterUnmount: () => owner.updatesAfterUnmount,
    stateUpdates: () => owner.stateUpdates,
  };
}

test('열린 모달의 저장 성공은 현재 세션 확인 뒤 목록·선택과 문서 첨부 안내로 이어진다', async () => {
  const h = harness();
  const saving = h.submit();
  assert.equal(h.requests.length, 1);
  assert.equal(h.requests[0].path, '/sites');
  assert.deepEqual(h.requests[0].body, BODY);
  assert.equal(h.completions.length, 0);
  h.requests[0].resolve(SITE);
  await saving;
  assert.deepEqual(h.events, ['post', 'assertCurrent', 'onDone']);
  assert.deepEqual(h.completions, [{ saved: SITE, select: true }]);
  h.render();
  assert.ok(text(h.tree()).includes('사업장을 등록했습니다'));
  const upload = nodes(h.tree()).find(node => node.props.to === `/materials?site=${SITE.id}&org=${SITE.orgId}&add=DOCUMENT`);
  assert.ok(upload, '같은 저장 사업장의 문서 첨부로 연결한다');
});

for (const action of ['취소', 'X 닫기']) test(`${action}로 모달을 닫아도 늦게 성공한 저장은 목록에 반영하며 자동 선택·완료 화면은 생기지 않는다`, async () => {
  const h = harness();
  const saving = h.submit();
  h.unmount();
  h.requests[0].resolve(SITE);
  await saving;
  assert.deepEqual(h.completions, [{ saved: SITE, select: false }]);
  assert.equal(h.stateUpdates(), 0, '닫힌 모달의 완료 상태를 갱신하지 않는다');
  assert.equal(h.updatesAfterUnmount(), 0);
});

for (const destination of [
  { key: 'diagnosis', pathname: '/diagnosis', search: '?site=11&org=10' },
  { key: 'other-map-query', pathname: '/map', search: '?site=12&org=10' },
]) test(`${destination.pathname}${destination.search}로 이동한 뒤 저장 성공은 목록만 갱신한다`, async () => {
  const h = harness();
  const saving = h.submit();
  h.navigate(destination);
  h.requests[0].resolve(SITE);
  await saving;
  assert.deepEqual(h.completions, [{ saved: SITE, select: false }]);
  assert.equal(h.stateUpdates(), 0);
  h.render();
  assert.ok(!text(h.tree()).includes('사업장을 등록했습니다'));
});

test('다른 위치로 이동했다가 원래 history key로 돌아와도 이전 저장이 자동 선택을 재개하지 않는다', async () => {
  const h = harness();
  const saving = h.submit();
  h.navigate({ key: 'away', pathname: '/diagnosis', search: OPENING.search });
  h.navigate(OPENING);
  h.requests[0].resolve(SITE);
  await saving;
  assert.deepEqual(h.completions, [{ saved: SITE, select: false }]);
  assert.equal(h.stateUpdates(), 0);
});

test('저장 요청 실패는 목록·선택·완료 상태를 갱신하지 않는다', async () => {
  const h = harness();
  const saving = h.submit();
  const error = new Error('합성 POST 실패');
  const rejected = assert.rejects(saving, received => received === error);
  h.requests[0].reject(error);
  await rejected;
  assert.deepEqual(h.events, ['post']);
  assert.equal(h.completions.length, 0);
  assert.equal(h.stateUpdates(), 0);
});

test('응답 전에 로그인 세션이 바뀌면 저장 결과를 이전 목록이나 완료 상태에 반영하지 않는다', async () => {
  const h = harness();
  const saving = h.submit();
  const error = new Error('SESSION_CHANGED');
  h.changeSession(error);
  const rejected = assert.rejects(saving, received => received === error);
  h.requests[0].resolve(SITE);
  await rejected;
  assert.deepEqual(h.events, ['post', 'assertCurrent']);
  assert.equal(h.completions.length, 0);
  assert.equal(h.stateUpdates(), 0);
});

test('StrictMode의 effect cleanup·setup 재실행 후에도 열린 모달의 정상 완료를 유지한다', async () => {
  const h = harness();
  const saving = h.submit();
  h.replayEffects();
  h.requests[0].resolve(SITE);
  await saving;
  assert.deepEqual(h.completions, [{ saved: SITE, select: true }]);
  h.render();
  assert.ok(text(h.tree()).includes('사업장을 등록했습니다'));
});
