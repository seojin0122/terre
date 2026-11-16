// 실제 LocateView·MaterialsFor 함수와 문서 범위 함수를 실행한다. 사업장 등록 직후 단계는 journey.site-registration 이 검사한다.
// React hook·JSX·라우터·HTTP는 합성 대역이며 실제 HTTP·브라우저 검사가 아니다.
// AST와 VM만 사용하므로 Vite/디스크 모듈 캐시와 새 의존성을 만들지 않는다.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { createContext, runInContext } from 'node:vm';
import ts from 'typescript';

function executable(path, names) {
  const source = ts.createSourceFile(path, readFileSync(new URL(path, import.meta.url), 'utf8'), ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const declarations = source.statements.filter(node => (ts.isFunctionDeclaration(node) && names.includes(node.name?.text))
    || (ts.isVariableStatement(node) && node.declarationList.declarations.some(d => names.includes(d.name.getText(source)))));
  assert.equal(declarations.length, names.length, '제품의 실제 함수·상수를 모두 실행해야 한다');
  return ts.transpileModule(declarations.map(node => node.getText(source)).join('\n'), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.React },
  }).outputText;
}

const documentsCode = executable('../src/renewal/lib/siteDocuments.ts', ['siteDocumentTargetMatches']);
const locateCode = executable('../src/renewal/analysis/panels/LocateView.tsx', ['LocateView']);
const materialsCode = executable('../src/renewal/pages/SiteMaterials.tsx', ['MaterialsFor']);
const nodes = tree => Array.isArray(tree) ? tree.flatMap(nodes) : !tree || typeof tree !== 'object' ? [] : [tree, ...nodes(tree.props?.children)];
const text = tree => Array.isArray(tree) ? tree.map(text).join(' ') : tree == null || typeof tree === 'boolean' ? '' : typeof tree === 'object' ? text(tree.props?.children) : String(tree);
const same = (a, b) => a && b && a.length === b.length && a.every((value, i) => Object.is(value, b[i]));
const site = { id: 7, orgId: 10, name: '합성 사업장', lastAssessmentId: null };
const corp = { id: 1, role: 'CORP', frameworks: ['TNFD'], org: { id: 10 } };

function harness(name, props = {}, { me = corp, params = '', app = {}, materials = [] } = {}) {
  const h = { slots: [], cursor: 0, effects: [], dirty: true, tree: null, requests: [], failures: [], toasts: [], navigations: [],
    modal: null, opened: [], closed: 0, assertions: 0, params: new URLSearchParams(params), me, app, materials };
  const slot = initial => { const index = h.cursor++; if (!(index in h.slots)) h.slots[index] = initial(); return { index, value: h.slots[index] }; };
  const jsx = (type, value, key) => ({ type, props: value ?? {}, key });
  h.ui = {
    openModal(value) { h.modal = value; h.opened.push(value); },
    closeModal() { h.modal = null; h.closed++; },
    toast(value) { h.toasts.push(value); },
    fail(error) { h.failures.push(error); },
  };
  h.api = {};
  const context = createContext({
    exports: {}, URLSearchParams, Number, JSON, Promise,
    React: { Fragment: 'fragment', createElement: (type, value, ...children) => jsx(type, { ...value,
      ...(children.length ? { children: children.length === 1 ? children[0] : children } : {}) }, value?.key) },
    useState(initial) {
      const { index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
      return [value, update => {
        const next = typeof update === 'function' ? update(h.slots[index]) : update;
        if (!Object.is(next, h.slots[index])) { h.slots[index] = next; h.dirty = true; }
      }];
    },
    useRef(initial) { return slot(() => ({ current: initial })).value; },
    useEffect(fn, deps) {
      const { value } = slot(() => ({ deps: undefined, cleanup: null }));
      if (!same(value.deps, deps)) { value.deps = deps; h.effects.push(() => { value.cleanup?.(); value.cleanup = fn(); }); }
    },
    useUI: () => h.ui, useBoundApi: () => h.api, useNavigate: () => to => h.navigations.push(to),
    useAuth: () => ({ me: h.me }), useMapView: () => ({ ...h.app, me: h.me, ui: h.ui }),
    useSearchParams: () => [new URLSearchParams(h.params), update => {
      const next = new URLSearchParams(typeof update === 'function' ? update(new URLSearchParams(h.params)) : update);
      if (next.toString() !== h.params.toString()) { h.params = next; h.dirty = true; }
    }],
    useLoad: () => ({ data: h.materials ?? undefined, error: null, reload() {} }),
    leadFramework: () => 'TNFD', docai: {},
    materialName: m => `합성 문서 ${m.id}`, fileSize: () => '0 KB', STATUS_TEXT: {}, STATE_CLASS: {}, LAST_TEXT: {},
    KINDS: ['DOCUMENT', 'POST_EIA', 'IBAT', 'WWF_BRF'],
    KIND_NAME: { DOCUMENT: '문서', POST_EIA: '사후환경영향조사', IBAT: 'IBAT', WWF_BRF: 'WWF BRF' },
    ...Object.fromEntries(['SiteForm', 'SiteView', 'RegionView', 'Overview', 'SiteList', 'Link', 'DiagnosisEntryButton', 'Icon', 'RegisterModal', 'Loading', 'Empty', 'RequestModal', 'Spinner']
      .map(value => [value, value])),
  });
  const component = runInContext(`${documentsCode}\n${locateCode}\n${materialsCode}\n${name};`, context);
  h.render = () => {
    for (let i = 0; i < 30; i++) {
      h.cursor = 0; h.dirty = false; h.tree = component(props);
      for (const effect of h.effects.splice(0)) effect();
      if (!h.dirty) return h.tree;
    }
    throw new Error('사업장 문서 진입의 합성 상태가 안정화되지 않았다');
  };
  h.find = predicate => { const found = nodes(h.tree).find(predicate); assert.ok(found, '해당 화면 요소가 있어야 한다'); return found; };
  h.button = label => h.find(node => node.type === 'button' && text(node).includes(label));
  h.render();
  return h;
}

test('문서 자동 열기는 명시된 사업장·기업의 정확한 일치를 확인하고 기존 생략 링크를 허용한다', () => {
  const context = createContext({ exports: {}, URLSearchParams });
  const matches = runInContext(`${documentsCode}\nsiteDocumentTargetMatches;`, context);
  for (const params of ['', 'site=7', 'org=10', 'site=7&org=10', 'site=7&assessment=999&kind=DOCUMENT']) {
    assert.equal(matches(site, new URLSearchParams(params)), true, params);
  }
  for (const params of ['site=8', 'org=20', 'site=7&org=20', 'site=8&org=10', 'site=', 'org=', 'site=07', 'org=010', 'site=7e0', 'site=7.0', 'site=-7']) {
    assert.equal(matches(site, new URLSearchParams(params)), false, params);
  }
});

test('사업장 상세 카드의 문서 링크는 기업 담당자에게만 같은 사업장의 문서 목록으로 열린다', () => {
  for (const role of ['CORP', 'CONSULTANT', 'ADMIN']) {
    const h = harness('LocateView', {}, { me: { ...corp, role }, app: { site } });
    const links = nodes(h.tree).filter(node => node.type === 'Link');
    const docs = links.filter(node => text(node).trim() === '문서');
    assert.equal(docs.length, role === 'CORP' ? 1 : 0, role);
    if (role === 'CORP') {
      const url = new URL(docs[0].props.to, 'https://synthetic.invalid');
      assert.equal(url.pathname, '/materials'); assert.equal(url.searchParams.get('site'), '7');
      assert.equal(url.searchParams.get('org'), '10');
      assert.equal(url.searchParams.has('add'), false, '목록으로 가는 링크라 올리기 창을 대신 열지 않는다');
    }
    assert.ok(nodes(h.tree).some(node => node.type === 'DiagnosisEntryButton' && node.props.site === site),
      '같은 사업장을 진단 선택 버튼에 전달한다. 실제 이력 조회·실패·늦은 응답은 journey.navigation-entry에서 검사한다');
    assert.equal(h.requests.length, 0, '입구를 표시하기만 해서는 등록·분석 요청을 하지 않는다');
  }
});

test('문서 업로드 자동 진입은 요청을 한 번 소비하고 명시된 다른 사업장·기업에 열지 않는다', () => {
  for (const params of ['add=DOCUMENT', 'site=7&add=DOCUMENT', 'site=7&org=10&add=DOCUMENT',
    'site=999&org=10&add=DOCUMENT', 'site=7&org=20&add=DOCUMENT']) {
    const h = harness('MaterialsFor', { site }, { params });
    const invalid = params.includes('site=999') || params.includes('org=20');
    assert.equal(h.params.has('add'), false, '새로고침·재렌더가 업로드 창을 반복해서 열지 않는다');
    assert.equal(h.opened.length, invalid ? 0 : 1, params);
    if (invalid) assert.equal(h.toasts.length, 1, '다른 사업장으로 대신 열지 않은 이유를 알린다');
    else { assert.equal(h.modal.type, 'RegisterModal'); assert.equal(h.modal.props.site, site); assert.equal(h.modal.props.kind, 'DOCUMENT'); }
    h.render(); assert.equal(h.opened.length, invalid ? 0 : 1);
    assert.equal(h.requests.length, 0, '자동 진입도 업로드·분석 자체를 실행하지 않는다');
  }
});
