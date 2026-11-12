// 리뉴얼 지도 화면의 오른쪽 카드 접기.
// 1) 실제 FoldSync 함수를 꺼내 hook · DOM · 지도 대역으로 실행해, 접고 펼 때만 지도를 밀고
//    접어 둔 채 다른 사업장 · 지역 · 단계를 고르면 지도를 밀지 않고 카드를 다시 펴는지 본다.
// 2) 접기 단추(PanelFold)를 서버 렌더링으로 그려 화면 읽기 프로그램이 읽는 이름과 상태를 본다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';
import { createServer } from 'vite';

const pageUrl = new URL('../src/renewal/analysis/AnalysisPage.tsx', import.meta.url);
const source = ts.createSourceFile('AnalysisPage.tsx', readFileSync(pageUrl, 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const foldSync = source.statements.find(node => ts.isFunctionDeclaration(node) && node.name?.text === 'FoldSync');
assert.ok(foldSync, '실제 화면의 FoldSync 함수가 있어야 한다');
const executable = ts.transpileModule(foldSync.getText(source), {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
}).outputText;

const scene = ts.createSourceFile('scene.tsx', readFileSync(new URL('../src/renewal/analysis/scene.tsx', import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
const narrowNode = scene.statements.flatMap(node => ts.isVariableStatement(node) ? [...node.declarationList.declarations] : [])
  .find(node => node.name.getText(scene) === 'NARROW');
assert.ok(narrowNode?.initializer && ts.isNumericLiteral(narrowNode.initializer), '제품의 좁은 화면 기준을 읽어야 한다');
const narrow = Number(narrowNode.initializer.text);
const sameDeps = (a, b) => !!a && !!b && a.length === b.length && a.every((v, i) => Object.is(v, b[i]));

function harness({ width = narrow + 400, panelWidth = 560 } = {}) {
  const pans = [];
  const foldedFlags = [];
  const slots = [];
  const pending = [];
  let cursor = 0;
  let unfolds = 0;
  const view = { map: { panX: v => pans.push(v) }, site: { id: 1 }, region: { codes: ['11110'] } };
  const context = createContext({
    innerWidth: width,
    NARROW: narrow,
    setPanelFolded: v => foldedFlags.push(v),
    document: { getElementById: id => id === 'panel' ? { offsetWidth: panelWidth } : null },
    useMapView: () => view,
    useRef(initial) {
      const i = cursor++;
      if (!(i in slots)) slots[i] = { current: initial };
      return slots[i];
    },
    useEffect(callback, deps) {
      const i = cursor++;
      const previous = slots[i];
      const effect = { callback, deps, cleanup: previous?.cleanup };
      slots[i] = effect;
      if (!sameDeps(previous?.deps, deps)) pending.push(effect);
    },
  });
  const component = runInContext(`${executable}\nFoldSync;`, context);
  const setup = e => { e.cleanup?.(); e.cleanup = e.callback(); };
  const render = (folded, step = 0) => {
    cursor = 0;
    component({ folded, step, unfold: () => { unfolds++; } });
    while (pending.length) setup(pending.shift());
  };
  return {
    pans, foldedFlags, render, view,
    unfolds: () => unfolds,
    replayEffects: () => slots.filter(v => typeof v?.callback === 'function').forEach(setup),
    unmount: () => slots.filter(v => typeof v?.cleanup === 'function').forEach(v => v.cleanup()),
  };
}

test('처음 열린 카드와 StrictMode 재실행은 지도를 밀지 않는다', () => {
  const h = harness();
  h.render(false);
  h.replayEffects();
  assert.deepEqual(h.pans, []);
  assert.equal(h.unfolds(), 0);
});

test('접고 펼 때만 카드 폭의 절반만큼 지도를 밀고, 지도 맞춤에 접힘 여부를 바로 알린다', () => {
  const h = harness({ panelWidth: 560 });
  h.render(false);
  h.render(true);
  assert.deepEqual(h.pans, [-280]);
  assert.equal(h.foldedFlags.at(-1), true);
  h.render(false);
  assert.deepEqual(h.pans, [-280, 280]);
  assert.equal(h.foldedFlags.at(-1), false);
});

test('접은 채 화면을 나가면 지도 맞춤의 접힘 상태를 지운다', () => {
  const h = harness();
  h.render(false);
  h.render(true);
  assert.equal(h.foldedFlags.at(-1), true);
  h.unmount();
  assert.equal(h.foldedFlags.at(-1), false);
});

test('접어 둔 채 다른 사업장을 고르면 카드를 다시 펴고, 고른 곳으로 가는 지도를 밀지 않는다', () => {
  const h = harness();
  h.render(false);
  h.render(true);
  h.view.site = { id: 2 };
  h.render(true);
  assert.equal(h.unfolds(), 1, '카드를 다시 편다');
  assert.equal(h.foldedFlags.at(-1), false, '같은 차례의 지도 맞춤이 편 카드 기준으로 계산되게 먼저 알린다');
  // 부모가 펼친 상태로 다시 그린다
  h.render(false);
  h.replayEffects();
  assert.deepEqual(h.pans, [-280], '접을 때 한 번만 밀었다');
});

test('접어 둔 채 다른 지역을 고르거나 단계를 옮겨도 카드를 다시 편다', () => {
  const h = harness();
  h.render(true, 0);
  h.view.region = { codes: ['11140'] };
  h.render(true, 0);
  assert.equal(h.unfolds(), 1);
  h.render(false, 0);
  h.render(true, 0);
  h.render(true, 1);
  assert.equal(h.unfolds(), 2);
});

test('좁은 화면(아래쪽 카드)에서는 지도를 밀지 않는다', () => {
  for (const width of [narrow - 1, narrow]) {
    const h = harness({ width });
    h.render(false);
    h.render(true);
    h.render(false);
    assert.deepEqual(h.pans, []);
  }
});

// 접기 단추 서버 렌더링
const root = fileURLToPath(new URL('..', import.meta.url));
let server, PanelFold, h, render;
const previousLocation = Object.getOwnPropertyDescriptor(globalThis, 'location');
before(async () => {
  Object.defineProperty(globalThis, 'location', { configurable: true, value: new URL('http://localhost/') });
  server = await createServer({ root, configFile: false, logLevel: 'silent', appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false }, optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ PanelFold } = await server.ssrLoadModule('/src/renewal/analysis/AnalysisPage.tsx'));
  ({ createElement: h } = await import('react'));
  ({ renderToStaticMarkup: render } = await import('react-dom/server'));
});
after(async () => {
  await server?.close();
  if (previousLocation) Object.defineProperty(globalThis, 'location', previousLocation); else delete globalThis.location;
});

test('펼친 카드의 손잡이는 카드를 가리키고 "패널 접기"로 읽힌다', () => {
  const html = render(h(PanelFold, { folded: false, onToggle() {} }));
  assert.match(html, /<button type="button" class="panel-fold "/);
  assert.match(html, /aria-controls="panel"/);
  assert.match(html, /aria-expanded="true"/);
  assert.match(html, /aria-label="패널 접기"/);
  assert.doesNotMatch(html, /<span>/, '펼친 상태의 손잡이는 좁은 아이콘 하나다');
});

test('접은 카드는 오른쪽 끝에 "패널 열기" 글자로 남는다', () => {
  const html = render(h(PanelFold, { folded: true, onToggle() {} }));
  assert.match(html, /class="panel-fold folded"/);
  assert.match(html, /aria-expanded="false"/);
  assert.match(html, /<span>패널 열기<\/span>/);
});
