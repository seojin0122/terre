// 실제 화면 컴포넌트(관리자 공시 기준 #17)의 서버 렌더 결과를 검사한다. 클릭 · 브라우저 레이아웃 검사는 아니다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let FrameworkList;
let RegisterForm;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
  });
  ({ FrameworkList, RegisterForm } = await server.ssrLoadModule('/src/pages/AdminFrameworks.tsx'));
});

after(async () => { await server?.close(); });

const noop = () => {};
const items = [
  { code: 'SYN_A', name: '합성 기준 A', version: '2000', sort: 1 },
  { code: 'SYN_B', name: '합성 기준 B', version: null, sort: 2 },
];
const list = props => renderToStaticMarkup(createElement(FrameworkList, {
  loading: false, items, editing: null, busy: null,
  onRetry: noop, onEdit: noop, onEditChange: noop, onSave: noop, onCancel: noop, ...props,
}));
const emptyForm = { code: '', name: '', version: '', sort: '' };
const register = props => renderToStaticMarkup(createElement(RegisterForm, {
  form: emptyForm, problems: {}, busy: null, next: 3, onChange: noop, onSubmit: noop, ...props,
}));
const buttons = html => [...html.matchAll(/<button([^>]*)>([^<]*)<\/button>/g)].map(m => ({ text: m[2], disabled: m[1].includes('disabled') }));

test('목록 불러오는 중 · 실패(다시 시도) · 빈 목록을 따로 보인다', () => {
  assert.ok(list({ loading: true, items: undefined }).includes('불러오는 중'));
  const failed = list({ items: undefined, error: '합성 오류 문구' });
  assert.ok(failed.includes('합성 오류 문구'));
  assert.ok(failed.includes('role="alert"'));
  assert.deepEqual(buttons(failed).map(b => b.text), ['다시 시도']);
  assert.ok(list({ items: [] }).includes('등록된 공시 기준이 없습니다.'));
});

test('목록은 코드 · 이름 · 판 · 정렬과 행별 수정 버튼. 비어 있는 판은 — 로 보인다', () => {
  const html = list();
  for (const t of ['SYN_A', '합성 기준 A', '2000', 'SYN_B', '—']) assert.ok(html.includes(t), t);
  assert.ok(html.includes('aria-label="SYN_A 수정"'));
  assert.ok(!html.includes('정렬 값을 받지 못해'));
});

test('sort 를 모르는 목록(공용 목록으로 대신 받음)은 안내를 보이고 정렬 칸을 비운다', () => {
  const html = list({ items: [{ code: 'SYN_A', name: '합성', version: null }] });
  assert.ok(html.includes('정렬 값을 받지 못해'));
});

test('수정 중인 행은 코드를 바꿀 수 없고 이름 · 판 · 정렬 입력칸과 저장 · 취소를 보인다', () => {
  const editing = { code: 'SYN_B', form: { code: 'SYN_B', name: '합성 기준 B', version: '', sort: '2' }, tried: false };
  const html = list({ editing });
  assert.ok(html.includes('코드는 바꿀 수 없습니다'));
  assert.ok(!html.includes('value="SYN_B"'), '코드는 입력칸이 아니다');
  assert.ok(html.includes('aria-label="SYN_B 이름"'));
  assert.deepEqual(buttons(html).map(b => b.text), ['수정', '취소', '저장']);
});

test('저장을 누른 뒤에는 서버와 같은 문구로 칸마다 문제를 보인다', () => {
  const editing = { code: 'SYN_B', form: { code: 'SYN_B', name: ' ', version: '', sort: '-1' }, tried: true };
  const html = list({ editing });
  assert.ok(html.includes('공시 기준 이름을 입력해 주세요.'));
  assert.ok(html.includes('정렬 순서는 0 이상의 정수여야 합니다.'));
  assert.ok(html.includes('aria-invalid="true"'));
});

test('요청 중에는 등록 · 수정 · 저장 · 취소 버튼을 모두 막고, 처리 중 문구를 보인다', () => {
  const editing = { code: 'SYN_B', form: { code: 'SYN_B', name: 'n', version: '', sort: '2' }, tried: false };
  const saving = buttons(list({ editing, busy: { kind: 'update', code: 'SYN_B' } }));
  assert.ok(saving.every(b => b.disabled));
  assert.ok(saving.some(b => b.text === '저장 중…'));
  const other = buttons(list({ busy: { kind: 'register' } }));
  assert.ok(other.every(b => b.disabled && b.text === '수정'));
  const form = register({ busy: { kind: 'register' } });
  assert.deepEqual(buttons(form), [{ text: '등록 중…', disabled: true }]);
  assert.equal((form.match(/disabled=""/g) ?? []).length, 5, '입력칸 4개와 버튼');
});

test('등록 폼: 판은 선택, 정렬 안내값, 문제가 있으면 칸 아래 문구', () => {
  const html = register();
  assert.ok(html.includes('판(선택)'));
  assert.ok(html.includes('placeholder="예: 3"'));
  assert.deepEqual(buttons(html), [{ text: '등록', disabled: false }]);
  const bad = register({ problems: { code: 'codeConflict', sort: 'required' } });
  assert.ok(bad.includes('대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 등록할 수 없습니다.'));
  assert.ok(bad.includes('정렬 순서를 입력해 주세요.'));
  assert.ok(bad.includes('aria-describedby="fw-code-err"'));
});
