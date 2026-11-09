// 근거 입력 창(EvidenceModal · EvidenceForm)의 PDF 분석 연결(#158)을 실제 hook/JSX/핸들러로 실행한다.
// 분석 화면(PdfAnalysisPanel)과 네트워크는 대역이다. journey.evidence-form.test.mjs 와 같은 방식이며 브라우저 확인을 대체하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeKey = Symbol.for('terre.test.pdf.form');
const previous = Object.getOwnPropertyDescriptor(globalThis, bridgeKey);
let active, server, EvidenceModal;
const uploads = [], saves = [];
const frame = () => ({ slots: [], cursor: 0 });
const slot = initial => {
  const owner = active, index = owner.cursor++;
  if (index >= owner.slots.length) owner.slots[index] = typeof initial === 'function' ? initial() : initial;
  return [owner, index];
};
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no; }); return { promise, resolve, reject }; };

before(async () => {
  Object.defineProperty(globalThis, bridgeKey, { configurable: true, value: {
    useState(initial) { const [owner, index] = slot(initial); return [owner.slots[index], value => { owner.slots[index] = typeof value === 'function' ? value(owner.slots[index]) : value; }]; },
    useRef(initial) { const [owner, index] = slot(() => ({ current: initial })); return owner.slots[index]; },
    useId() { const [, index] = slot(null); return `pa-test-${index}`; },
    useLayoutEffect() { /* dialog 효과는 브라우저에서 확인한다 */ },
    upload(file) { const pending = deferred(); uploads.push({ file, ...pending }); return pending.promise; },
    save(id, body, scope) { const pending = deferred(); saves.push({ id, body: structuredClone(body), scope: structuredClone(scope), ...pending }); return pending.promise; },
  } });
  const reactId = '\0pa-form-react', jsxId = '\0pa-form-jsx', apiId = '\0pa-form-api', panelId = '\0pa-form-panel';
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', ssr: { noExternal: ['react'] },
    plugins: [{ name: 'pdf-form-harness', enforce: 'pre',
      resolveId(id, importer) {
        const from = importer?.replaceAll('\\', '/') ?? '';
        if (id === 'react') return reactId;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return jsxId;
        if (from.endsWith('/pages/ReportEvidenceForm.tsx') && id === '../lib/api') return apiId;
        if (from.endsWith('/pages/ReportEvidenceForm.tsx') && id === './PdfAnalysisPanel') return panelId;
      },
      load(id) {
        if (id === reactId) return `const h=globalThis[Symbol.for('terre.test.pdf.form')];export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useId=(...a)=>h.useId(...a),useLayoutEffect=(...a)=>h.useLayoutEffect(...a);`;
        if (id === jsxId) return `export const Fragment=Symbol.for('react.fragment');export const jsxDEV=(type,props,key)=>({type,props,key});export const jsx=jsxDEV,jsxs=jsxDEV;`;
        if (id === apiId) return `const h=globalThis[Symbol.for('terre.test.pdf.form')];export class ApiError extends Error{};export const uploadApi={upload:file=>h.upload(file)},reportApi={saveEvidence:(...a)=>h.save(...a)};export {UPLOAD_EXTENSIONS,uploadMaxBytes} from '/src/lib/api.ts';`;
        if (id === panelId) return `export function PdfAnalysisPanel(){return null}`;
      },
    }],
  });
  ({ EvidenceModal } = await server.ssrLoadModule('/src/pages/ReportEvidenceForm.tsx'));
});
after(async () => { await server?.close(); if (previous) Object.defineProperty(globalThis, bridgeKey, previous); else delete globalThis[bridgeKey]; });

function renderIn(owner, component, props) { active = owner; owner.cursor = 0; try { return component(props); } finally { active = null; } }
function nodes(node) { if (Array.isArray(node)) return node.flatMap(nodes); if (!node || typeof node !== 'object' || !node.props) return []; return [node, ...nodes(node.props.children)]; }
function text(node) { if (Array.isArray(node)) return node.map(text).join(''); if (node == null || typeof node === 'boolean') return ''; return typeof node === 'object' ? text(node.props?.children) : String(node); }
const manual = (patch = {}) => ({ sourceKind: 'MANUAL', sourceLabel: '합성 기업', valueText: '원래 설명', valueNum: null, unit: null,
  uploadId: 77, fileName: '원본.pdf', verification: 'POTENTIAL', updatedAt: '2026-11-04', ...patch });
const ANALYSIS = { role: 'CORP', indicators: [{ id: 141, code: 'SYN141', name: '합성' }, { id: 142, code: 'SYN142', name: '합성2' }], orgName: '합성 기업' };

function harness(inputType = 'text', evidence = null, analysis = ANALYSIS) {
  uploads.length = saves.length = 0;
  const owners = [frame(), frame(), frame()];
  let tree, wide;
  const item = { id: 141, inputType, evidence, name: '합성 근거 항목', code: 'SYN141', requiredData: '합성 안내' };
  const render = () => {
    const modal = renderIn(owners[0], EvidenceModal, { item, scope: { org: 9 }, onClose() {}, onSaved() {}, analysis });
    wide = modal.props.className;
    const form = renderIn(owners[1], modal.props.children.type, modal.props.children.props);
    tree = renderIn(owners[2], modal.type, { ...modal.props, children: form });
    for (const node of nodes(tree)) if (['input', 'textarea'].includes(node.type) && node.props.ref && !node.props.ref.current) node.props.ref.current = { value: '', focus() {} };
    return tree;
  };
  const all = () => nodes(tree);
  const find = predicate => { const value = all().find(predicate); assert.ok(value, '실제 제품 JSX에서 요소를 찾는다'); return value; };
  const field = suffix => find(node => node.props.id === `ev-141-${suffix}`);
  const change = (suffix, value) => { field(suffix).props.onChange({ target: { value } }); render(); };
  const hasButton = name => all().some(node => node.type === 'button' && text(node) === name);
  const click = async name => { await find(node => node.type === 'button' && text(node) === name).props.onClick(); render(); };
  const pick = file => { field('file').props.onChange({ target: { files: file ? [file] : [], value: 'synthetic' } }); render(); };
  const submit = () => find(node => node.type === 'form').props.onSubmit({ preventDefault() {} });
  const panel = () => all().find(node => node.type?.name === 'PdfAnalysisPanel')?.props;
  const formHidden = () => find(node => node.type === 'form').props.hidden;
  render();
  return { render, field, change, hasButton, click, pick, submit, panel, formHidden, text: () => text(tree), wide: () => wide };
}
const pdf = (name = '새_보고서.pdf') => new File(['%PDF-synthetic'], name);
const candidate = { ordinal: 0, indicatorId: 141, page: 2, quote: '합성 원문', valueText: '합성 값', statementKind: 'PLANNED', measurements: [] };

test('분석 연결을 넘기지 않으면 기존 근거 입력 창 그대로이고 분석 버튼이 없다', () => {
  const h = harness('text', manual(), null);
  assert.equal(h.hasButton('PDF 분석으로 근거 후보 찾기'), false);
  assert.equal(h.panel(), undefined);
});

test('PDF 가 아닌 첨부 · 전체 삭제 중에는 분석 버튼을 보이지 않는다', async () => {
  const h = harness('text', manual({ fileName: '원본.xlsx' }));
  assert.equal(h.hasButton('PDF 분석으로 근거 후보 찾기'), false);
  const h2 = harness('text', manual());
  await h2.click('기존 근거 지우기');
  assert.equal(h2.hasButton('PDF 분석으로 근거 후보 찾기'), false);
});

test('붙어 있는 PDF 는 다시 올리지 않고 분석 화면을 열며, 돌아오면 작성 중 값과 첨부가 그대로다', async () => {
  const h = harness('text', manual());
  h.change('text', '작성 중인 설명');
  await h.click('PDF 분석으로 근거 후보 찾기');
  assert.equal(uploads.length, 0);
  const p = h.panel();
  assert.equal(p.uploadId, 77); assert.equal(p.fileName, '원본.pdf'); assert.equal(p.role, 'CORP');
  assert.deepEqual(p.defaultIndicatorIds, [141]); assert.deepEqual(p.useFor, { indicatorId: 141, inputType: 'text' });
  assert.equal(p.indicators.length, 2);
  assert.equal(h.formHidden(), true, '입력 폼은 그대로 두고 숨긴다');
  assert.match(h.wide(), /wide/);
  await h.click('근거 입력으로 돌아가기');
  assert.equal(h.panel(), undefined); assert.equal(h.formHidden(), false);
  assert.equal(h.field('text').props.value, '작성 중인 설명');
  assert.match(h.text(), /원본\.pdf/);
  assert.equal(saves.length, 0, '분석 화면을 오가도 저장하지 않는다');
});

test('새 PDF 는 분석 전에 한 번만 올리고, 저장할 때 같은 번호를 다시 쓴다', async () => {
  const h = harness('text');
  h.change('text', '설명');
  h.pick(pdf());
  const opening = h.click('PDF 분석으로 근거 후보 찾기');
  assert.equal(uploads.length, 1);
  await h.click('PDF 분석으로 근거 후보 찾기');
  assert.equal(uploads.length, 1, '올리는 중 다시 눌러도 한 번만 올린다');
  uploads[0].resolve({ id: 88, fileName: '새_보고서.pdf', sizeBytes: 14 });
  await opening; h.render();
  assert.equal(h.panel().uploadId, 88);
  await h.click('근거 입력으로 돌아가기');
  await h.click('PDF 분석으로 근거 후보 찾기');
  assert.equal(uploads.length, 1, '다시 열어도 다시 올리지 않는다');
  await h.click('근거 입력으로 돌아가기');
  const saving = h.submit();
  assert.equal(uploads.length, 1);
  assert.deepEqual(saves[0].body, { valueText: '설명', valueNum: null, unit: null, uploadId: 88 });
  saves[0].resolve({}); await saving;
});

test('근거 입력에 사용은 칸에 초안만 넣고 저장하지 않으며, 주의 문구 · 되돌리기를 보인다', async () => {
  const h = harness('text', manual());
  h.change('text', '내가 쓴 설명');
  await h.click('PDF 분석으로 근거 후보 찾기');
  h.panel().onUse({ kind: 'text', text: '합성 값', source: 'PDF 2쪽 원문: “합성 원문”' }, candidate); h.render();
  assert.equal(h.panel(), undefined, '입력 화면으로 돌아온다');
  assert.equal(h.field('text').props.value, '합성 값');
  assert.match(h.text(), /분석 후보에서 가져온 초안/); assert.match(h.text(), /PDF 2쪽 원문/); assert.match(h.text(), /계획/);
  assert.equal(saves.length, 0);
  await h.click('가져오기 전 값으로 되돌리기');
  assert.equal(h.field('text').props.value, '내가 쓴 설명');
  assert.doesNotMatch(h.text(), /분석 후보에서 가져온 초안/);
});

test('숫자 항목은 원문 숫자 문자열과 단위를 그대로 칸에 넣고, 저장 때 기존 숫자 검사를 거친다', async () => {
  const h = harness('number', manual({ valueText: null, valueNum: 5, unit: 't' }));
  await h.click('PDF 분석으로 근거 후보 찾기');
  h.panel().onUse({ kind: 'number', number: '0.0500', unit: 'mg/L', source: 'PDF 2쪽 원문: “x”' }, { ...candidate, statementKind: 'DOCUMENTED', measurements: [{ kind: 'ACTUAL' }] }); h.render();
  assert.equal(h.field('num').props.value, '0.0500');
  assert.equal(h.field('unit').props.value, 'mg/L');
  const saving = h.submit();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: 0.05, unit: 'mg/L', uploadId: 77 });
  saves[0].resolve({}); await saving;
});

test('단위 없는 숫자 후보를 가져오면 기존 단위를 남기지 않고 비우며, 되돌리면 원래 단위로 돌아온다(리뷰 반영)', async () => {
  const h = harness('number', manual({ valueText: null, valueNum: 5, unit: 't' }));
  const noUnit = { kind: 'number', number: '12', unit: '', source: 'PDF 2쪽 원문: “x”' };
  const actual = { ...candidate, statementKind: 'DOCUMENTED', measurements: [{ kind: 'ACTUAL' }] };
  assert.equal(h.field('unit').props.value, 't');
  await h.click('PDF 분석으로 근거 후보 찾기');
  h.panel().onUse(noUnit, actual); h.render();
  assert.equal(h.field('num').props.value, '12');
  assert.equal(h.field('unit').props.value, '', '이전 단위 t 가 남지 않는다');
  await h.click('가져오기 전 값으로 되돌리기');
  assert.equal(h.field('num').props.value, '5'); assert.equal(h.field('unit').props.value, 't');
  await h.click('PDF 분석으로 근거 후보 찾기');
  h.panel().onUse(noUnit, actual); h.render();
  const saving = h.submit();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: 12, unit: null, uploadId: 77 });
  saves[0].resolve({}); await saving;
});
