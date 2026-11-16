// 실제 RegionSteps와 목록 호출을 AST로 추출해 실행한다. hooks·HTTP만 대역이며 DOM/실서버 검사는 아니다.
// journey.site-registration의 경량 hook 실행 방식으로 초기 선택 복원과 늦은 응답을 확인한다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';

const source = ts.createSourceFile('RegionSteps.tsx',
  readFileSync(new URL('../src/renewal/components/RegionSteps.tsx', import.meta.url), 'utf8'),
  ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const list = source.statements.find(node => ts.isVariableStatement(node)
  && node.declarationList.declarations.some(d => ts.isIdentifier(d.name) && d.name.text === 'list'));
const component = source.statements.find(node => ts.isFunctionDeclaration(node) && node.name?.text === 'RegionSteps');
assert.ok(list && component, '실제 지역 목록 호출과 단계 선택 컴포넌트를 실행한다');
const executable = ts.transpileModule(`${list.getText(source)}\n${component.getText(source)}`, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX },
}).outputText;

const hit = (code, name, level) => ({ code, name, fullName: `합성 ${name}`, level, bbox: [126, 34, 127, 35] });
const SIDO_A = hit('46', '첫도', 'SIDO'), SIDO_B = hit('51', '둘도', 'SIDO');
const SGG_A = hit('46150', '첫시', 'SGG'), SGG_B = hit('51810', '둘군', 'SGG');
const EMD_A = hit('4615025000', '첫동', 'EMD'), EMD_B = hit('5181035000', '둘면', 'EMD');
const sameDeps = (a, b) => !!a && !!b && a.length === b.length && a.every((value, i) => Object.is(value, b[i]));
const nodes = node => Array.isArray(node) ? node.flatMap(nodes)
  : node && typeof node === 'object' && node.props ? [node, ...nodes(node.props.children)] : [];

function harness(initial) {
  const owner = { slots: [], cursor: 0, effects: [], dirty: false, unmounted: false, updatesAfterUnmount: 0 };
  const requests = [], picks = [];
  let tree;
  const slot = create => {
    const index = owner.cursor++;
    if (!(index in owner.slots)) owner.slots[index] = create();
    return { index, value: owner.slots[index] };
  };
  const jsx = (type, props, key) => ({ type, props, key });
  const context = createContext({
    exports: {},
    require(id) {
      assert.equal(id, 'react/jsx-runtime');
      return { jsx, jsxs: jsx, Fragment: Symbol.for('react.fragment') };
    },
    api: { get: path => new Promise((resolve, reject) => requests.push({ path, resolve, reject, done: false })) },
    useState(initialValue) {
      const { index, value } = slot(() => typeof initialValue === 'function' ? initialValue() : initialValue);
      return [value, update => {
        if (owner.unmounted) { owner.updatesAfterUnmount++; return; }
        const next = typeof update === 'function' ? update(owner.slots[index]) : update;
        if (!Object.is(next, owner.slots[index])) { owner.slots[index] = next; owner.dirty = true; }
      }];
    },
    useRef(initialValue) { return slot(() => ({ current: initialValue })).value; },
    useEffect(callback, deps) {
      const effect = slot(() => ({ deps: undefined, cleanup: null })).value;
      if (sameDeps(effect.deps, deps)) return;
      effect.deps = deps;
      owner.effects.push(() => { effect.cleanup?.(); effect.cleanup = callback(); });
    },
  });
  const RegionSteps = runInContext(`${executable}\nexports.RegionSteps;`, context);
  const render = () => {
    assert.equal(owner.unmounted, false);
    for (let i = 0; i < 20; i++) {
      owner.cursor = 0; owner.dirty = false;
      tree = RegionSteps({ initial, onPick: region => picks.push(region) });
      for (const effect of owner.effects.splice(0)) effect();
      if (!owner.dirty) return;
    }
    throw new Error('단계 선택 상태가 안정화되지 않았습니다');
  };
  const settle = async () => {
    for (let i = 0; i < 12; i++) { await Promise.resolve(); if (owner.dirty) render(); }
  };
  const select = name => {
    const element = nodes(tree).find(n => n.type === 'select' && n.props['aria-label'] === name);
    assert.ok(element, `${name} 선택칸이 있어야 합니다`);
    return element;
  };
  render();
  return {
    requests, picks, settle,
    selected: name => select(name).props.value,
    disabled: name => !!select(name).props.disabled,
    options: name => nodes(select(name)).filter(n => n.type === 'option').map(n => n.props.value),
    change(name, value) {
      const pending = select(name).props.onChange({ target: { value } });
      render();
      return pending;
    },
    async reply(path, rows) {
      const request = requests.find(r => r.path === path && !r.done);
      assert.ok(request, `${path} 대기 요청이 있어야 합니다`);
      request.done = true; request.resolve(rows); await settle();
    },
    unmount() { owner.unmounted = true; for (const effect of owner.slots) effect?.cleanup?.(); },
    updatesAfterUnmount: () => owner.updatesAfterUnmount,
  };
}

test('읍면동 검색 결과로 처음 열면 시도·시군구·읍면동과 각각의 목록을 복원한다', async () => {
  const h = harness(EMD_A);
  await h.reply('/regions/list', [SIDO_A, SIDO_B]);
  await h.reply('/regions/list?parent=46', [SGG_A]);
  await h.reply('/regions/list?parent=46150', [EMD_A]);
  assert.equal(h.selected('시도'), SIDO_A.code);
  assert.equal(h.selected('시군구'), SGG_A.code);
  assert.equal(h.selected('읍면동'), EMD_A.code);
  assert.deepEqual(h.options('시군구'), ['', SGG_A.code]);
  assert.deepEqual(h.options('읍면동'), ['', EMD_A.code]);
  assert.equal(h.disabled('시군구'), false);
  assert.equal(h.disabled('읍면동'), false);
  assert.equal(h.picks.length, 0, '초기 동기화가 검색 결과를 다시 선택하지 않습니다');
});

for (const initial of [SIDO_A, SGG_A]) test(`${initial.level} 검색 결과는 해당 단계까지만 선택하고 하위 칸은 비워 둔다`, async () => {
  const h = harness(initial);
  await h.reply('/regions/list', [SIDO_A, SIDO_B]);
  await h.reply('/regions/list?parent=46', [SGG_A]);
  if (initial.level === 'SGG') await h.reply('/regions/list?parent=46150', [EMD_A]);
  assert.equal(h.selected('시도'), SIDO_A.code);
  assert.equal(h.selected('시군구'), initial.level === 'SGG' ? SGG_A.code : '');
  assert.equal(h.selected('읍면동'), '');
  assert.equal(h.disabled('읍면동'), initial.level === 'SIDO');
  assert.equal(h.requests.some(r => r.path === '/regions/list?parent=46150'), initial.level === 'SGG');
  assert.equal(h.picks.length, 0);
});

test('초기 복원 응답을 기다리다 시도를 직접 바꾸면 늦게 온 초기 목록이 선택을 덮지 않는다', async () => {
  const h = harness(EMD_A);
  await h.reply('/regions/list', [SIDO_A, SIDO_B]);
  const choosing = h.change('시도', SIDO_B.code);
  assert.equal(h.selected('시도'), SIDO_B.code);
  await h.reply('/regions/list?parent=46', [SGG_A]);
  await h.reply('/regions/list?parent=46150', [EMD_A]);
  assert.equal(h.selected('시도'), SIDO_B.code);
  assert.equal(h.selected('시군구'), '');
  assert.equal(h.selected('읍면동'), '');
  assert.deepEqual(h.options('시군구'), ['']);
  await h.reply('/regions/list?parent=51', [SGG_B]);
  await choosing; await h.settle();
  assert.deepEqual(h.options('시군구'), ['', SGG_B.code]);
  assert.deepEqual(h.picks, [SIDO_B]);
});

test('검색 결과가 바뀌어 다시 만들어지면 이전 컴포넌트의 늦은 초기 응답은 새 선택에 섞이지 않는다', async () => {
  const old = harness(EMD_A);
  await old.reply('/regions/list', [SIDO_A, SIDO_B]);
  old.unmount();
  const current = harness(EMD_B);
  await current.reply('/regions/list', [SIDO_A, SIDO_B]);
  await current.reply('/regions/list?parent=51', [SGG_B]);
  await current.reply('/regions/list?parent=51810', [EMD_B]);
  await old.reply('/regions/list?parent=46', [SGG_A]);
  await old.reply('/regions/list?parent=46150', [EMD_A]);
  assert.equal(old.updatesAfterUnmount(), 0);
  assert.equal(current.selected('시도'), SIDO_B.code);
  assert.equal(current.selected('시군구'), SGG_B.code);
  assert.equal(current.selected('읍면동'), EMD_B.code);
  assert.deepEqual(current.options('시군구'), ['', SGG_B.code]);
  assert.deepEqual(current.options('읍면동'), ['', EMD_B.code]);
  assert.equal(old.picks.length + current.picks.length, 0);
});
