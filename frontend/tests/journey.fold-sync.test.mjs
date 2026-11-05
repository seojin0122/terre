// 실제 FoldSync 함수를 실행한다. hook/DOM/지도는 대역이며 React DOM·브라우저 검사는 별도다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';

const sourceUrl = new URL('../src/analysis/AnalysisPage.tsx', import.meta.url);
const source = ts.createSourceFile('AnalysisPage.tsx', readFileSync(sourceUrl, 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const foldSync = source.statements.find(node => ts.isFunctionDeclaration(node) && node.name?.text === 'FoldSync');
assert.ok(foldSync, '실제 화면의 FoldSync 함수가 있어야 한다');
const executable = ts.transpileModule(foldSync.getText(source), {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
}).outputText;

const layout = ts.createSourceFile('layout.ts', readFileSync(new URL('../src/analysis/layout.ts', import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true);
const narrowNode = layout.statements.flatMap(node => ts.isVariableStatement(node) ? [...node.declarationList.declarations] : [])
  .find(node => node.name.getText(layout) === 'NARROW');
assert.ok(narrowNode?.initializer && ts.isNumericLiteral(narrowNode.initializer), '제품의 좁은 화면 기준을 읽어야 한다');
const narrow = Number(narrowNode.initializer.text);
const sameDeps = (before, after) => !!before && !!after && before.length === after.length && before.every((value, index) => Object.is(value, after[index]));

function harness({ width = narrow + 400, panelWidth = 400, panelPresent = true, map } = {}) {
  const calls = [];
  const slots = [];
  const pending = [];
  let cursor = 0;
  const state = { map: null, panelWidth, panelPresent };
  const newMap = () => ({ panX: value => calls.push(value) });
  state.map = map ?? newMap();
  const context = createContext({
    innerWidth: width,
    NARROW: narrow,
    document: { getElementById: id => id === 'panel' && state.panelPresent ? { offsetWidth: state.panelWidth } : null },
    useMapView: () => ({ map: state.map }),
    useRef(initial) {
      const index = cursor++;
      if (!(index in slots)) slots[index] = { current: initial };
      return slots[index];
    },
    useEffect(callback, deps) {
      const index = cursor++;
      const previous = slots[index];
      const effect = { callback, deps, cleanup: previous?.cleanup };
      slots[index] = effect;
      if (!sameDeps(previous?.deps, deps)) pending.push(effect);
    },
  });
  const component = runInContext(`${executable}\nFoldSync;`, context);
  const setup = effect => {
    effect.cleanup?.();
    effect.cleanup = effect.callback();
  };
  const render = folded => {
    cursor = 0;
    component({ folded });
    while (pending.length) setup(pending.shift());
  };
  return {
    calls,
    render,
    map: () => state.map,
    // React 개발 모드의 effect cleanup→setup 재실행을 모사한다. ref와 deps는 보존한다.
    replayEffects: () => slots.filter(value => typeof value?.callback === 'function').forEach(setup),
    replaceMap: () => { state.map = newMap(); },
    setWidth: value => { context.innerWidth = value; },
    unmount: () => slots.filter(value => typeof value?.cleanup === 'function').forEach(value => value.cleanup()),
  };
}

test('최초 열린 패널과 StrictMode effect 재실행은 지도를 이동하지 않는다', () => {
  const h = harness();
  h.render(false);
  assert.deepEqual(h.calls, []);
  h.replayEffects();
  assert.deepEqual(h.calls, []);
});

test('접힌 상태로 처음 진입해도 초기 effect와 재실행은 지도를 이동하지 않는다', () => {
  const h = harness();
  h.render(true);
  h.replayEffects();
  assert.deepEqual(h.calls, []);
});

test('실제 접기와 펼치기 때만 현재 패널 폭의 절반만큼 각각 한 번 보정한다', () => {
  const h = harness({ panelWidth: 570 });
  h.render(false);
  h.render(true);
  assert.deepEqual(h.calls, [-285]);
  h.replayEffects();
  assert.deepEqual(h.calls, [-285]);
  h.render(false);
  assert.deepEqual(h.calls, [-285, 285]);
  h.replayEffects();
  assert.deepEqual(h.calls, [-285, 285]);
});

test('같은 접힘 상태의 재렌더와 지도 참조 변경은 추가 이동을 만들지 않는다', () => {
  const h = harness();
  h.render(false);
  h.render(false);
  h.replaceMap();
  h.render(false);
  h.replayEffects();
  assert.deepEqual(h.calls, []);
  h.render(true);
  assert.deepEqual(h.calls, [-200]);
  h.replaceMap();
  h.render(true);
  h.replayEffects();
  assert.deepEqual(h.calls, [-200]);
});

test('좁은 화면에서는 이동하지 않고 넓어져도 같은 상태를 뒤늦게 보정하지 않는다', () => {
  for (const width of [narrow - 1, narrow]) {
    const h = harness({ width });
    h.render(false);
    h.replayEffects();
    h.render(true);
    assert.deepEqual(h.calls, []);
    h.setWidth(narrow + 400);
    h.replaceMap();
    h.render(true);
    h.replayEffects();
    assert.deepEqual(h.calls, []);
    h.render(false);
    assert.deepEqual(h.calls, [200]);
  }
});

test('화면을 나갔다 새 인스턴스로 재진입하면 최초 이동을 다시 만들지 않는다', () => {
  const previous = harness();
  previous.render(false);
  previous.render(true);
  previous.unmount();
  // 제품처럼 지도 인스턴스는 재사용하고 컴포넌트의 ref만 새로 만든다.
  const next = harness({ map: previous.map() });
  next.render(false);
  next.replayEffects();
  assert.deepEqual(previous.calls, [-200]);
  assert.deepEqual(next.calls, []);
});

test('패널이 아직 없거나 폭이 0이면 접힘 상태가 바뀌어도 이동하지 않는다', () => {
  for (const options of [{ panelPresent: false }, { panelWidth: 0 }]) {
    const h = harness(options);
    h.render(false);
    h.render(true);
    h.render(false);
    assert.deepEqual(h.calls, []);
  }
});
