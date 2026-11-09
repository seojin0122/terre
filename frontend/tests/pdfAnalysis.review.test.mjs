// 범위 검토(CandidateReview, #158)의 조회 · 등록 응답 순서를 실제 hook/JSX/핸들러로 실행한다.
// 네트워크는 대역이고 effect 는 렌더 뒤에 직접 실행한다. 브라우저 확인을 대체하지 않는다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeKey = Symbol.for('terre.test.pdf.review');
const previous = Object.getOwnPropertyDescriptor(globalThis, bridgeKey);
let active, server, CandidateReview, ApiError;
const reads = [], posts = [];
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no; }); return { promise, resolve, reject }; };
const slot = initial => {
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = typeof initial === 'function' ? initial() : initial;
  return [owner, index];
};

before(async () => {
  Object.defineProperty(globalThis, bridgeKey, { configurable: true, value: {
    useState(initial) { const [owner, index] = slot(initial); return [owner.slots[index], value => { owner.slots[index] = typeof value === 'function' ? value(owner.slots[index]) : value; }]; },
    useRef(initial) { const [owner, index] = slot(() => ({ current: initial })); return owner.slots[index]; },
    useEffect(fn, deps) {
      const [owner, index] = slot(() => ({ deps: undefined, cleanup: undefined }));
      const cell = owner.slots[index];
      if (!cell.deps || deps.length !== cell.deps.length || deps.some((d, i) => !Object.is(d, cell.deps[i]))) owner.effects.push({ cell, fn, deps });
    },
    rangeEvidence(...args) { const d = deferred(); reads.push({ args, ...d }); return d.promise; },
    registerRanges(...args) { const d = deferred(); posts.push({ args, ...d }); return d.promise; },
  } });
  const reactId = '\0pa-review-react', jsxId = '\0pa-review-jsx', apiId = '\0pa-review-api';
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', ssr: { noExternal: ['react'] },
    plugins: [{ name: 'pdf-review-harness', enforce: 'pre',
      resolveId(id, importer) {
        const from = importer?.replaceAll('\\', '/') ?? '';
        if (id === 'react') return reactId;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return jsxId;
        if (from.endsWith('/pages/PdfAnalysisPanel.tsx') && id === '../lib/api') return apiId;
      },
      load(id) {
        if (id === reactId) return `const h=globalThis[Symbol.for('terre.test.pdf.review')];export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useEffect=(...a)=>h.useEffect(...a);`;
        if (id === jsxId) return `export const Fragment=Symbol.for('react.fragment');export const jsxDEV=(type,props,key)=>({type,props,key});export const jsx=jsxDEV,jsxs=jsxDEV;`;
        if (id === apiId) return `const h=globalThis[Symbol.for('terre.test.pdf.review')];export {ApiError,PDF_ANALYSIS_LIMITS} from '/src/lib/api.ts';export const screeningApi={rangeEvidence:(...a)=>h.rangeEvidence(...a),registerRanges:(...a)=>h.registerRanges(...a),page:()=>new Promise(()=>{})};`;
      },
    }],
  });
  ({ CandidateReview } = await server.ssrLoadModule('/src/pages/PdfAnalysisPanel.tsx'));
  ({ ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});
after(async () => { await server?.close(); if (previous) Object.defineProperty(globalThis, bridgeKey, previous); else delete globalThis[bridgeKey]; });

function nodes(node) { if (Array.isArray(node)) return node.flatMap(nodes); if (!node || typeof node !== 'object' || !node.props) return []; return [node, ...nodes(node.props.children)]; }
function text(node) { if (Array.isArray(node)) return node.map(text).join(''); if (node == null || typeof node === 'boolean') return ''; return typeof node === 'object' ? text(node.props?.children) : String(node); }
const tick = async () => { for (let i = 0; i < 5; i++) await Promise.resolve(); };

const range = status => ({ metric: 'BOD', lowerBound: 1.5, upperBound: 3.25, unit: 'mg/L', period: '2025년', page: 3, region: status === 'OCR_MATCHED' ? [0.1, 0.1, 0.4, 0.2] : null, status });
const candidate = { ordinal: 1, indicatorId: 1, page: 3, quote: '합성', valueText: null, statementKind: 'DOCUMENTED', period: null, scope: null, measurements: [],
  verification: 'PREDICTED', requiresInputReview: true, evidenceType: 'OCR', visualEvidence: [], visualRanges: [range('OCR_MATCHED'), range('REVIEW_REQUIRED')], ocrRegions: [] };
const analysis = { id: 7, uploadId: 3, status: 'SUCCEEDED', pageCount: 6, candidates: [candidate],
  indicators: [{ id: 1, framework: 'T', code: 'T-01', name: '합성', requirements: null, inputType: 'text', siteScoped: false }], units: [], warnings: [] };
const saved = { id: 50, uploadId: 3, indicatorId: 1, siteId: null, valueText: 'BOD 1.5~3.25 mg/L', reviewedAt: '2026-11-09T00:00:00Z',
  details: { analysisId: 7, ordinal: 1, reviewedBy: 2, ranges: [range('OCR_MATCHED')], statementKind: 'DOCUMENTED', quote: '합성', period: null, scope: null } };

function harness() {
  reads.length = posts.length = 0;
  const owner = { slots: [], cursor: 0, effects: [] };
  let tree;
  const render = () => {
    active = owner; owner.cursor = 0; owner.effects = [];
    try { tree = CandidateReview({ analysis, candidate, canRegister: true, siteId: null, mismatch: false, onMismatch() {} }); } finally { active = null; }
    for (const { cell, fn, deps } of owner.effects) { cell.cleanup?.(); cell.deps = deps; cell.cleanup = fn(); }
    return tree;
  };
  const all = () => nodes(tree);
  const find = predicate => { const value = all().find(predicate); assert.ok(value, '실제 제품 JSX에서 요소를 찾는다'); return value; };
  render();
  return {
    render,
    seePage: () => { find(n => n.type?.name === 'PagePreview').props.onLoaded(); render(); },
    pickFirst: () => { find(n => n.type === 'input' && !n.props.disabled).props.onChange(); render(); },
    register: () => find(n => n.type === 'button' && text(n).includes('범위 등록')).props.onClick(),
    registered: () => all().some(n => n.type?.name === 'RegisteredRange'),
    hasRegisterButton: () => all().some(n => n.type === 'button' && text(n).includes('범위 등록')),
  };
}

test('등록이 먼저 끝난 뒤 늦게 온 미등록 조회(404)는 등록 표시를 덮지 않는다(리뷰 반영)', async () => {
  const h = harness();
  assert.equal(reads.length, 1, '처음 열 때 기존 등록을 조회한다');
  h.seePage(); h.pickFirst();
  const pending = h.register();
  assert.equal(posts.length, 1);
  assert.deepEqual(posts[0].args, [7, 1, [0], null], '수치 없이 순번만 보낸다');
  posts[0].resolve(saved); await pending; h.render();
  assert.equal(h.registered(), true);
  reads[0].reject(new ApiError(404, '없음', 'PDF_ANALYSIS_NOT_FOUND')); await tick(); h.render();
  assert.equal(h.registered(), true, '늦은 조회가 등록 성공 표시를 지우지 않는다');
  assert.equal(h.hasRegisterButton(), false, '등록 버튼이 다시 나타나지 않는다');
});

test('조회가 먼저 끝나면 그 결과를 그대로 보이고, 다른 선택 409 뒤에는 다시 조회한 등록을 보인다', async () => {
  const h = harness();
  reads[0].reject(new ApiError(404, '없음', 'PDF_ANALYSIS_NOT_FOUND')); await tick(); h.render();
  assert.equal(h.registered(), false); assert.equal(h.hasRegisterButton(), true);
  h.seePage(); h.pickFirst();
  const pending = h.register();
  posts[0].reject(new ApiError(409, '이미', 'PDF_RANGE_ALREADY_REGISTERED')); await pending; h.render();
  assert.equal(reads.length, 2, '409 뒤 등록 내용을 다시 조회한다');
  reads[1].resolve(saved); await tick(); h.render();
  assert.equal(h.registered(), true);
});
