// 실제 EvidenceModal·EvidenceForm·Modal의 hook/JSX/제출 핸들러를 실행한다.
// DOM 효과와 네트워크는 대역이며 브라우저 확인을 대체하지 않는다. 대역의 60번 규칙은 backend CorpEvidence와 별도로 대조했다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const bridgeKey = Symbol.for('terre.test.evidence.form');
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
    useId() { const [, index] = slot(null); return `ev-test-${index}`; },
    useLayoutEffect() { /* dialog.showModal의 DOM 효과는 실제 브라우저에서 확인한다. */ },
    upload(file) { const pending = deferred(); uploads.push({ file, ...pending }); return pending.promise; },
    save(id, body, scope) { const pending = deferred(); saves.push({ id, body: structuredClone(body), scope: structuredClone(scope), ...pending }); return pending.promise; },
  } });
  const reactId = '\0evidence-react', jsxId = '\0evidence-jsx', apiId = '\0evidence-api';
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', ssr: { noExternal: ['react'] },
    plugins: [{ name: 'evidence-form-harness', enforce: 'pre',
      resolveId(id, importer) {
        if (id === 'react') return reactId;
        if (id === 'react/jsx-runtime' || id === 'react/jsx-dev-runtime') return jsxId;
        if (id === '../lib/api' && importer?.replaceAll('\\', '/').endsWith('/pages/ReportEvidenceForm.tsx')) return apiId;
      },
      load(id) {
        if (id === reactId) return `const h=globalThis[Symbol.for('terre.test.evidence.form')];export const useState=(...a)=>h.useState(...a),useRef=(...a)=>h.useRef(...a),useId=(...a)=>h.useId(...a),useLayoutEffect=(...a)=>h.useLayoutEffect(...a);`;
        if (id === jsxId) return `export const Fragment=Symbol.for('react.fragment');export const jsxDEV=(type,props,key)=>({type,props,key});export const jsx=jsxDEV,jsxs=jsxDEV;`;
        if (id === apiId) return `const h=globalThis[Symbol.for('terre.test.evidence.form')];export class ApiError extends Error{};export const uploadApi={upload:file=>h.upload(file)},reportApi={saveEvidence:(...a)=>h.save(...a)};export {UPLOAD_EXTENSIONS,uploadMaxBytes} from '/src/lib/api.ts';`;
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
  uploadId: 77, fileName: '원본.pdf', verification: 'VERIFIED', updatedAt: '2026-11-04', ...patch });
function harness(inputType = 'file', evidence = null) {
  uploads.length = saves.length = 0;
  const owners = [frame(), frame(), frame()];
  let closed = 0, saved = 0, tree;
  const item = { id: 141, inputType, evidence, name: '합성 근거 항목', code: 'SYN141', requiredData: '합성 안내' };
  const render = () => {
    const modal = renderIn(owners[0], EvidenceModal, { item, scope: { org: 9 }, onClose() { closed++; }, onSaved() { saved++; } });
    const form = renderIn(owners[1], modal.props.children.type, modal.props.children.props);
    tree = renderIn(owners[2], modal.type, { ...modal.props, children: form });
    for (const node of nodes(tree)) if (['input', 'textarea'].includes(node.type) && node.props.ref && !node.props.ref.current) node.props.ref.current = { value: '', focus() {} };
    return tree;
  };
  const find = predicate => { const value = nodes(tree).find(predicate); assert.ok(value, '실제 제품 JSX에서 요소를 찾는다'); return value; };
  const field = suffix => find(node => node.props.id === `ev-141-${suffix}`);
  const change = (suffix, value) => { field(suffix).props.onChange({ target: { value } }); render(); };
  const button = name => find(node => node.type === 'button' && text(node) === name);
  const click = name => { button(name).props.onClick(); render(); };
  const pick = file => { field('file').props.onChange({ target: { files: file ? [file] : [], value: 'synthetic' } }); render(); };
  const submit = () => find(node => node.type === 'form').props.onSubmit({ preventDefault() {} });
  const escape = () => find(node => node.type === 'dialog').props.onCancel({ preventDefault() {} });
  render();
  return { render, find, field, change, button, click, pick, submit, escape, text: () => text(tree), closed: () => closed, saved: () => saved };
}
const file = (name = '새_근거.pdf', content = '%PDF-synthetic') => new File([content], name);
async function uploaded(index = 0, id = 88) { uploads[index].resolve({ id, fileName: uploads[index].file.name, sizeBytes: uploads[index].file.size }); await Promise.resolve(); await Promise.resolve(); }
async function finish(pending, index = 0) { saves[index].resolve({ id: 141 }); await pending; }

test('파일 항목은 파일로 제출한다고 표시하고 설명만으로는 API를 호출하지 않는다', async () => {
  const h = harness(); h.change('text', '파일에 대한 설명만'); await h.submit(); h.render();
  assert.match(h.text(), /파일로 제출/); assert.match(h.text(), /파일 설명 \(선택\)/);
  assert.match(h.text(), /근거 파일을 첨부해 주세요/); assert.equal(uploads.length, 0); assert.equal(saves.length, 0);
});
test('새 파일만 선택해도 업로드 번호를 근거에 연결하며 기존 기업 범위를 그대로 보낸다', async () => {
  const h = harness(); h.pick(file()); const request = h.submit(); await uploaded();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: null, unit: null, uploadId: 88 });
  assert.deepEqual(saves[0].scope, { org: 9 }); assert.equal(saves[0].id, 141);
  await finish(request); assert.equal(h.saved(), 1);
});
test('기존 첨부를 바꾸지 않은 저장은 같은 번호·설명을 사용하고 신뢰도 필드를 보내지 않는다', async () => {
  const h = harness('file', manual()); const request = h.submit();
  assert.equal(uploads.length, 0); assert.equal(saves[0].body.uploadId, 77); assert.equal(saves[0].body.valueText, '원래 설명');
  assert.match(h.text(), /검증 상태가 자동으로 바뀌지는 않습니다/);
  assert.equal('verification' in saves[0].body, false); await finish(request);
});
test('새 파일 선택 취소와 네이티브 파일창 취소는 기존 첨부·작성 내용을 보존한다', async () => {
  const h = harness('file', manual()); h.change('text', '작성 중'); h.pick(file()); h.pick(null);
  assert.match(h.text(), /새_근거.pdf/); h.click('새 파일 선택 취소');
  assert.match(h.text(), /원본.pdf/); assert.equal(h.field('text').props.value, '작성 중');
  const request = h.submit(); assert.equal(uploads.length, 0); assert.equal(saves[0].body.uploadId, 77); await finish(request);
});
test('기존 첨부 빼기는 저장 전 취소할 수 있고 원래 파일 번호와 내용이 복원된다', async () => {
  const h = harness('file', manual()); h.click('첨부 빼기'); assert.match(h.text(), /저장하면 기존 첨부 연결을 뗍니다/);
  assert.equal(saves.length, 0); h.click('첨부 빼기 취소'); const request = h.submit();
  assert.equal(saves[0].body.uploadId, 77); assert.equal(saves[0].body.valueText, '원래 설명'); await finish(request);
});
test('글 항목의 첨부만 명시적으로 빼면 글은 유지하고 uploadId:null을 보낸다', async () => {
  const h = harness('text', manual()); h.click('첨부 빼기'); const request = h.submit();
  assert.deepEqual(saves[0].body, { valueText: '원래 설명', valueNum: null, unit: null, uploadId: null }); await finish(request);
});
test('파일을 뗀 뒤 남은 설명만 저장하지 않으며 명시적 근거 전체 삭제는 null로 저장한다', async () => {
  const h = harness('file', manual()); h.click('첨부 빼기'); await h.submit(); h.render(); assert.equal(saves.length, 0);
  h.click('기존 근거 지우기'); const request = h.submit();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: null, unit: null, uploadId: null });
  assert.equal(uploads.length, 0); await finish(request);
});
test('전체 삭제 취소는 작성 중 내용·단위·첨부를 보존하고 취소 자체는 요청하지 않는다', async () => {
  const h = harness('number', manual({ valueNum: 0, valueText: '0 ha', unit: 'ha' }));
  h.change('num', '12.5000'); h.change('unit', 'm³'); h.pick(file());
  h.click('기존 근거 지우기'); assert.equal(h.find(n => n.type === 'fieldset').props.disabled, true);
  h.click('삭제 취소'); assert.equal(h.field('num').props.value, '12.5000'); assert.equal(h.field('unit').props.value, 'm³');
  assert.match(h.text(), /새_근거.pdf/); assert.equal(uploads.length, 0); assert.equal(saves.length, 0);
});
test('우연히 비운 기존 근거는 삭제하지 않고 명시적 삭제를 안내한다', async () => {
  const h = harness('text', manual({ uploadId: null, fileName: null })); h.change('text', ' '); await h.submit(); h.render();
  assert.match(h.text(), /기존 근거 지우기/); assert.equal(saves.length, 0);
  h.click('기존 근거 지우기'); const request = h.submit(); assert.equal(saves[0].body.valueText, null); await finish(request);
});
test('글 입력과 실제 숫자0·소수는 파일 없이 저장되며 단위·빈 값과 구별한다', async () => {
  let h = harness('text'); h.change('text', '입력한 사실'); let request = h.submit(); assert.equal(saves[0].body.valueText, '입력한 사실'); await finish(request);
  h = harness('number'); h.change('num', '0'); h.change('unit', 'ha'); request = h.submit();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: 0, unit: 'ha', uploadId: null }); await finish(request);
  h = harness('number'); h.change('num', '-12.3456'); request = h.submit(); assert.equal(saves[0].body.valueNum, -12.3456); await finish(request);
});
test('예전 숫자·단위 문자열은 빈 값으로 저장되지 않고 숫자와 단위로 복원한다', async () => {
  const h = harness('number', manual({ valueNum: null, unit: null, valueText: '+1,200.5 m³' }));
  assert.equal(h.field('num').props.value, '+1200.5'); assert.equal(h.field('unit').props.value, 'm³');
  const request = h.submit(); assert.equal(saves[0].body.valueNum, 1200.5); assert.equal(saves[0].body.unit, 'm³'); await finish(request);
});
test('해석할 수 없는 옛 숫자 글은 첨부가 있어도 조용히 비우지 않는다', async () => {
  const h = harness('number', manual({ valueNum: null, valueText: '약 천 톤' }));
  assert.equal(h.field('num').props.value, '약 천 톤'); await h.submit(); h.render();
  assert.equal(saves.length, 0); assert.equal(h.field('num').props['aria-invalid'], true);
});
test('JSON으로 반올림된 valueNum보다 정확한 숫자 원문을 우선하며 짧은 값으로 덮지 않는다', async () => {
  const h = harness('number', manual({ valueNum: 99999999999999.1234, valueText: '99999999999999.1234 ha', unit: 'ha' }));
  assert.equal(h.field('num').props.value, '99999999999999.1234');
  await h.submit(); h.render(); assert.equal(saves.length, 0); assert.match(h.text(), /자릿수를 정확히 저장할 수 없습니다/);
  assert.equal(h.field('num').props.value, '99999999999999.1234');
});
test('첨부가 남아 있어도 숫자 공란은 기존 숫자를 지우지 않으며 명시적 전체 삭제만 허용한다', async () => {
  const h = harness('number', manual({ valueNum: 12, valueText: '12 ha', unit: 'ha' })); h.change('num', '');
  await h.submit(); h.render(); assert.equal(saves.length, 0); assert.match(h.text(), /원본.pdf/); assert.match(h.text(), /기존 근거 지우기/);
  h.click('기존 근거 지우기'); const request = h.submit();
  assert.deepEqual(saves[0].body, { valueText: null, valueNum: null, unit: null, uploadId: null }); await finish(request);
  const fresh = harness('number'); fresh.pick(file()); await fresh.submit(); fresh.render();
  assert.equal(uploads.length, 0); assert.equal(saves.length, 0); assert.match(fresh.text(), /숫자 값을 대신/);
});
test('비숫자·지수·hex·비유한 대형값·DB범위초과·JSON자릿수손실은 null이나 반올림값으로 저장하지 않는다', async () => {
  for (const value of ['abc', '1e5', '0x10', '9'.repeat(400), '100000000000000', '0.00001', '99999999999999.1234']) {
    const h = harness('number', manual({ valueNum: 1, valueText: '1' })); h.change('num', value); await h.submit(); h.render();
    assert.equal(saves.length, 0, value); assert.equal(uploads.length, 0, value); assert.equal(h.saved(), 0);
    assert.equal(h.field('num').props['aria-invalid'], true);
  }
});
test('잘못된 새 파일과 빈 파일을 거절해도 이전에 고른 유효 파일을 잃지 않는다', async () => {
  const h = harness(); const original = file(); h.pick(original); h.pick(file('bad.exe')); h.render();
  assert.match(h.text(), /새_근거.pdf/); assert.match(h.text(), /파일만 첨부/);
  h.pick(file('empty.pdf', '')); assert.match(h.text(), /빈 파일/);
  const request = h.submit(); assert.equal(uploads[0].file, original); await uploaded(); await finish(request);
});
for (const [extension, limitMiB] of [['pdf', 500], ['PDF', 500], ['csv', 30], ['xlsx', 30], ['doc', 30], ['docx', 30]]) {
  test(`${extension} ${limitMiB}MiB 경계는 허용하고 1바이트 초과는 업로드 전에 차단한다`, async () => {
    const h = harness(); h.pick({ name: `large.${extension}`, size: limitMiB * 1024 * 1024 + 1 });
    assert.match(h.text(), /PDF는 500 MiB 이하.*그 밖의 파일은 30 MiB 이하/);
    await h.submit(); h.render(); assert.equal(uploads.length, 0); assert.equal(saves.length, 0);
    const accepted = { name: `boundary.${extension}`, size: limitMiB * 1024 * 1024 }; h.pick(accepted);
    const request = h.submit(); assert.equal(uploads[0].file, accepted); await uploaded(); await finish(request);
  });
}
test('업로드 실패는 내용·파일을 유지하고 근거 저장을 시작하지 않는다', async () => {
  const h = harness(); h.change('text', '실패해도 남길 내용'); const chosen = file(); h.pick(chosen);
  const request = h.submit(); uploads[0].reject(new Error('upload failure')); await request; h.render();
  assert.equal(saves.length, 0); assert.equal(h.field('text').props.value, '실패해도 남길 내용'); assert.match(h.text(), /새_근거.pdf/);
  const retry = h.submit(); assert.equal(uploads.length, 2); await uploaded(1); await finish(retry);
});
test('업로드 성공 후 저장 실패는 같은 파일 재시도에서 중복 업로드 없이 같은 번호를 쓴다', async () => {
  const h = harness(); h.pick(file()); h.change('text', '근거 설명'); const request = h.submit(); await uploaded();
  saves[0].reject(new Error('save failure')); await request; h.render();
  const retry = h.submit(); assert.equal(uploads.length, 1); assert.deepEqual(saves[1].body, saves[0].body);
  await finish(retry, 1); assert.equal(h.saved(), 1);
});
test('저장 실패 후 새 파일로 바꾸면 이전 업로드 번호를 재사용하지 않는다', async () => {
  const h = harness(); h.pick(file('A.pdf')); const request = h.submit(); await uploaded();
  saves[0].reject(new Error('save failed')); await request; h.render(); h.pick(file('B.pdf'));
  const retry = h.submit(); assert.equal(uploads.length, 2); await uploaded(1, 99); assert.equal(saves[1].body.uploadId, 99); await finish(retry, 1);
});
test('보류 중 ×·Esc·취소·입력변경·첨부변경·중복submit을 렌더 전후 모두 막는다', async () => {
  const h = harness('file', manual()); h.pick(file()); const request = h.submit();
  h.button('취소').props.onClick(); h.find(n => n.props['aria-label'] === '닫기').props.onClick(); h.escape(); await h.submit();
  h.change('text', '전송 중 덮어쓰기'); h.pick(file('다른파일.pdf')); h.render();
  assert.equal(h.closed(), 0); assert.equal(uploads.length, 1); assert.equal(h.field('text').props.value, '원래 설명');
  assert.equal(h.find(n => n.type === 'fieldset').props.disabled, true);
  await uploaded(); h.button('취소').props.onClick(); h.escape(); await h.submit();
  assert.equal(saves.length, 1); assert.equal(h.closed(), 0); await finish(request); assert.equal(h.saved(), 1);
});
test('잘못된 업로드 응답은 기존 첨부를 null로 바꿔 저장하지 않는다', async () => {
  const h = harness('text', manual()); h.pick(file()); const request = h.submit(); uploads[0].resolve({ id: null }); await request; h.render();
  assert.equal(saves.length, 0); assert.match(h.text(), /저장하지 못했습니다/); assert.equal(h.field('text').props.value, '원래 설명');
});
test('단순 취소·×·Esc와 삭제 선택 후 취소는 네트워크 요청 없이 닫는다', () => {
  for (const close of [h => h.click('취소'), h => h.find(n => n.props['aria-label'] === '닫기').props.onClick(), h => h.escape()]) {
    const h = harness('file', manual()); h.click('기존 근거 지우기'); close(h);
    assert.equal(h.closed(), 1); assert.equal(uploads.length, 0); assert.equal(saves.length, 0);
  }
});
