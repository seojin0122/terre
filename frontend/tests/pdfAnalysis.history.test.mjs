// 실제 PDF 패널·첨부 이력 연결을 실행한다. hook·HTTP 대역이며 DOM/실서버 검사를 대신하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { basename, dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const symbol = Symbol.for('terre.test.pdf.history');
const previous = Object.getOwnPropertyDescriptor(globalThis, symbol);
const owners = [];
const calls = { history: [], reads: [], posts: [], ranges: [] };
let active, server, cacheDir, PdfAnalysisPanel, CandidateReview, FileAnalysisHistory;
let me = { id: 5, role: 'ADMIN' };
let historyRows = [], savedRange = null;
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no; }); return { promise, resolve, reject }; };
const slot = initial => {
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = initial();
  return { owner, index, value: owner.slots[index] };
};
const bridge = {
  useState(initial) {
    const { owner, index, value } = slot(() => typeof initial === 'function' ? initial() : initial);
    return [value, update => { owner.slots[index] = typeof update === 'function' ? update(owner.slots[index]) : update; }];
  },
  useRef(initial) { return slot(() => ({ current: initial })).value; },
  useEffect(fn, deps) {
    const { owner, value } = slot(() => ({ deps: undefined, cleanup: null }));
    if (value.deps?.length === deps.length && deps.every((item, i) => Object.is(item, value.deps[i]))) return;
    owner.effects.push(() => { value.cleanup?.(); value.deps = deps; value.cleanup = fn(); });
  },
  lazy: loader => ({ loader }),
  auth: () => ({ me }),
  history(uploadId) { calls.history.push(uploadId); return Promise.resolve(historyRows); },
  read(id) { calls.reads.push(id); return Promise.resolve(historyRows.find(row => row.id === id)); },
  analyze(...args) { calls.posts.push(args); return Promise.resolve(historyRows[0]); },
  rangeEvidence(...args) { calls.ranges.push(args); return savedRange ? Promise.resolve(savedRange) : new Promise(() => {}); },
  registerRanges(...args) { calls.posts.push(args); return Promise.resolve(savedRange); },
};

before(async () => {
  cacheDir = await mkdtemp(join(tmpdir(), 'terre-pdf-history-test-'));
  Object.defineProperty(globalThis, symbol, { configurable: true, value: bridge });
  const ids = Object.fromEntries(['react', 'jsx', 'api', 'auth'].map(key => [key, `\0pdf-history-${key}`]));
  const ref = "globalThis[Symbol.for('terre.test.pdf.history')]";
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), cacheDir, configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', ssr: { noExternal: ['react'] },
    plugins: [{ name: 'pdf-history-hook-test', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return ids.react;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return ids.jsx;
        const from = importer?.replaceAll('\\', '/') ?? '';
        if (from.endsWith('/pages/PdfAnalysisPanel.tsx') && id === '../lib/api') return ids.api;
        if (from.endsWith('/components/FileAnalysisHistory.tsx') && id === '../lib/auth') return ids.auth;
      },
      load(id) {
        if (id === ids.react) return `const h=${ref}; export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useEffect=(...a)=>h.useEffect(...a),lazy=(...a)=>h.lazy(...a),Suspense=Symbol.for('suspense');`;
        if (id === ids.jsx) return `export const Fragment=Symbol.for('react.fragment');export const jsxDEV=(type,props,key)=>({type,props,key}),jsx=jsxDEV,jsxs=jsxDEV;`;
        if (id === ids.auth) return `export const useAuth=()=>${ref}.auth();`;
        if (id === ids.api) return `const h=${ref};export {ApiError,PDF_ANALYSIS_LIMITS} from '/src/lib/api.ts';export const screeningApi={history:(...a)=>h.history(...a),read:(...a)=>h.read(...a),analyze:(...a)=>h.analyze(...a),rangeEvidence:(...a)=>h.rangeEvidence(...a),registerRanges:(...a)=>h.registerRanges(...a),page:()=>new Promise(()=>{})};`;
      },
    }],
  });
  ({ PdfAnalysisPanel, CandidateReview } = await server.ssrLoadModule('/src/pages/PdfAnalysisPanel.tsx'));
  ({ FileAnalysisHistory } = await server.ssrLoadModule('/src/renewal/components/FileAnalysisHistory.tsx'));
});

after(async () => {
  for (const owner of owners) for (const cell of owner.slots) cell?.cleanup?.();
  await server?.close();
  // 검증한 테스트 전용 임시 폴더만 지운다.
  if (cacheDir && dirname(resolve(cacheDir)) === resolve(tmpdir()) && basename(cacheDir).startsWith('terre-pdf-history-test-')) await rm(cacheDir, { recursive: true, force: true });
  if (previous) Object.defineProperty(globalThis, symbol, previous); else delete globalThis[symbol];
});

const tick = async () => { for (let i = 0; i < 8; i++) await Promise.resolve(); };
const text = node => Array.isArray(node) ? node.map(text).join('') : node == null || typeof node === 'boolean' ? '' : typeof node === 'object' ? text(node.props?.children) : String(node);
function nodes(node) { return Array.isArray(node) ? node.flatMap(nodes) : node?.props ? [node, ...nodes(node.props.children)] : []; }
function harness(component, initial) {
  const owner = { slots: [], cursor: 0, effects: [] };
  owners.push(owner);
  let props = initial, tree;
  const render = (patch = {}) => {
    props = { ...props, ...patch }; active = owner; owner.cursor = 0; owner.effects = [];
    try { tree = component(props); } finally { active = null; }
    for (const effect of owner.effects) effect();
    return tree;
  };
  render();
  return { render, get tree() { return tree; }, all: () => nodes(tree), dispose: () => owner.slots.forEach(cell => cell?.cleanup?.()) };
}
const def = { id: 21, framework: 'TNFD', code: 'TNFD-21', name: '합성 항목', requirements: null, inputType: 'number', siteScoped: true };
const range = { metric: 'BOD', lowerBound: 1, upperBound: 2, unit: 'mg/L', page: 1, region: [0.1, 0.1, 0.3, 0.2], status: 'OCR_MATCHED' };
const candidate = { ordinal: 3, indicatorId: 21, page: 1, quote: '합성 원문', valueText: '1', statementKind: 'DOCUMENTED', period: null, scope: null,
  measurements: [], verification: 'PREDICTED', requiresInputReview: true, evidenceType: 'OCR', visualEvidence: [], visualRanges: [range], ocrRegions: [] };
const run = (patch = {}) => ({ id: 70, uploadId: 12, status: 'PARTIAL', extractor: 'synthetic', pageCount: 2, errorCode: null, warnings: [],
  candidates: [candidate], indicators: [def], fileSha256: 'synthetic', attempts: 1, createdAt: '', updatedAt: '', units: [], ...patch });
const props = { uploadId: 12, fileName: '합성.pdf', role: 'ADMIN', indicators: [def], defaultIndicatorIds: [21], siteId: 4,
  useFor: { indicatorId: 21, inputType: 'number' }, onUse() {} };
const componentNode = (h, name) => h.all().find(node => node.type?.name === name);

test('이력 전용은 기존 실행·후보·원문·등록 조회를 유지하고 변경 동작을 전달하지 않는다', async () => {
  calls.history.length = calls.posts.length = calls.ranges.length = 0;
  historyRows = [run()];
  const h = harness(PdfAnalysisPanel, { ...props, historyOnly: true });
  await tick(); h.render();
  assert.deepEqual(calls.history, [12]);
  assert.equal(h.all().some(node => node.props['aria-label'] === '분석 요청'), false);
  const summary = componentNode(h, 'AnalysisSummary');
  assert.equal(summary.props.onRetry, undefined);
  assert.equal(typeof summary.props.onRecheck, 'function');
  const history = componentNode(h, 'RunHistory');
  assert.equal(history.props.history.rows[0].id, 70);
  const list = componentNode(h, 'CandidateList');
  assert.equal(list.props.useFor, undefined); assert.equal(list.props.onUse, undefined);
  const reviewNode = list.props.renderReview(candidate);
  assert.equal(reviewNode.props.canRegister, false);
  assert.equal(reviewNode.props.siteId, 4);
  savedRange = { id: 90, uploadId: 12, indicatorId: 21, siteId: 4, reviewedAt: '', details: null };
  const review = harness(CandidateReview, reviewNode.props);
  await tick(); review.render();
  assert.deepEqual(calls.ranges, [[70, 3, 4]], '기존 등록은 정확한 실행·후보·사업장으로 읽는다');
  assert.ok(componentNode(review, 'PagePreview'), '원문은 계속 열 수 있다');
  assert.ok(componentNode(review, 'RegisteredRange'), '기존 등록을 보여 준다');
  assert.equal(review.all().some(node => node.type === 'button' && text(node).includes('범위 등록')), false);
  assert.equal(calls.posts.length, 0);
  savedRange = null; review.dispose(); h.dispose();
});

test('기본 모드는 기존 분석 요청·실패 재실행·범위 등록·폼 적용 기능을 유지한다', async () => {
  historyRows = [run()];
  const h = harness(PdfAnalysisPanel, props);
  await tick(); h.render();
  assert.ok(h.all().some(node => node.props['aria-label'] === '분석 요청'));
  assert.equal(typeof componentNode(h, 'AnalysisSummary').props.onRetry, 'function');
  const list = componentNode(h, 'CandidateList');
  assert.deepEqual(list.props.useFor, props.useFor); assert.equal(list.props.onUse, props.onUse);
  assert.equal(list.props.renderReview(candidate).props.canRegister, true);
  h.dispose();
});

test('이력 전용도 처리 중 상태를 다시 조회하고 기존 실행 선택·조회 재시도가 가능하다', async () => {
  historyRows = [run({ status: 'PROCESSING' }), run({ id: 69, status: 'SUCCEEDED' })];
  calls.reads.length = calls.posts.length = 0;
  const h = harness(PdfAnalysisPanel, { ...props, historyOnly: true });
  await tick(); h.render();
  await componentNode(h, 'AnalysisSummary').props.onRecheck();
  assert.deepEqual(calls.reads, [70]);
  componentNode(h, 'RunHistory').props.onSelect(historyRows[1]); h.render();
  assert.equal(componentNode(h, 'AnalysisSummary').props.analysis.id, 69);
  const before = calls.history.length;
  componentNode(h, 'RunHistory').props.onRetry(); h.render(); await tick(); h.render();
  assert.equal(calls.history.length, before + 1);
  assert.equal(calls.posts.length, 0);
  h.dispose();
});

test('PDF 첨부만 접힌 분석 이력을 제공하고 펼친 뒤 정확한 첨부·항목·사업장 문맥을 전달한다', () => {
  assert.equal(FileAnalysisHistory({ uploadId: 12, fileName: '합성.xlsx' }), null);
  assert.equal(FileAnalysisHistory({ uploadId: 0, fileName: '합성.pdf' }), null);
  const component = FileAnalysisHistory({ uploadId: 12, fileName: '합성.PDF', indicatorId: 21, siteId: null, siteName: '기업 공통' });
  const h = harness(component.type, component.props);
  assert.equal(h.tree.type, 'details'); assert.equal(text(h.tree), '분석 이력');
  assert.equal(h.all().some(node => node.type?.loader), false, '접힌 동안 패널을 렌더하지 않는다');
  h.tree.props.onToggle({ currentTarget: { open: true } }); h.render();
  const panel = h.all().find(node => node.type?.loader);
  assert.ok(panel); assert.equal(panel.props.uploadId, 12); assert.deepEqual(panel.props.defaultIndicatorIds, [21]);
  assert.equal(panel.props.siteId, null, '기업 공통을 임의의 사업장으로 바꾸지 않는다');
  assert.equal(panel.props.role, 'ADMIN'); assert.equal(panel.props.historyOnly, true);
  h.tree.props.onToggle({ currentTarget: { open: false } }); h.render();
  assert.equal(h.all().some(node => node.type?.loader), false);
  h.dispose();
});

test('첨부·항목·사업장·계정 변경은 접힘 상태와 패널을 새 문맥으로 다시 만든다', () => {
  const input = { uploadId: 12, fileName: '합성.pdf', indicatorId: 21, siteId: 4, siteName: '합성 사업장' };
  const first = FileAnalysisHistory(input);
  for (const patch of [{ uploadId: 13 }, { indicatorId: 22 }, { siteId: null }]) assert.notEqual(FileAnalysisHistory({ ...input, ...patch }).key, first.key);
  me = { id: 6, role: 'CORP' };
  const changed = FileAnalysisHistory(input);
  assert.notEqual(changed.key, first.key); assert.equal(changed.props.role, 'CORP');
  const mimeOnly = FileAnalysisHistory({ uploadId: 14, fileName: '확장자없음', mime: 'application/pdf; charset=binary' });
  assert.ok(mimeOnly);
  const h = harness(changed.type, changed.props);
  h.tree.props.onToggle({ currentTarget: { open: true } }); h.render();
  const panel = h.all().find(node => node.type?.loader);
  assert.equal(panel.props.siteId, 4); assert.equal(panel.props.siteName, '합성 사업장');
  h.dispose(); me = { id: 5, role: 'ADMIN' };
});

test('문서 조회를 떠난 뒤 늦게 도착한 이전 첨부 이력은 적용하지 않는다', async () => {
  const original = bridge.history, pending = deferred();
  bridge.history = () => pending.promise;
  const h = harness(PdfAnalysisPanel, { ...props, historyOnly: true });
  h.dispose(); pending.resolve([run()]); await tick(); h.render();
  assert.equal(componentNode(h, 'RunHistory').props.history, null);
  assert.equal(componentNode(h, 'AnalysisSummary'), undefined);
  bridge.history = original;
});
