// 관리자의 '조회 중인 고객사' 줄을 서버 렌더링으로 그린다. 고객사 목록 요청은 화면이 뜬 뒤에 하므로 여기서는 첫 모습만 본다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { MemoryRouter } from 'react-router';

let server, Bar, h, render;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    logLevel: 'silent', appType: 'custom', server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ AdminCustomerBar: Bar } = await server.ssrLoadModule('/src/renewal/components/AdminCustomerPicker.tsx'));
  ({ createElement: h } = await import('react'));
  ({ renderToStaticMarkup: render } = await import('react-dom/server'));
});
after(async () => { await server?.close(); });
const bar = (at, props = {}) => render(h(MemoryRouter, { initialEntries: [at] }, h(Bar, props)));

test('고객사를 고르기 전에는 고르라고 먼저 알리고, 보기 전용이라는 것과 할 수 없는 일을 함께 알린다', () => {
  const html = bar('/map');
  assert.match(html, /class="admin-context none"/);
  assert.match(html, /조회할 고객사를 고르세요<small>보기 전용<\/small>/);
  assert.match(html, /입력과 진단 실행은 기업 담당자만 할 수 있습니다/);
  assert.match(html, /<a class="linkbtn" href="\/admin\/customers"[^>]*>고객사 목록<\/a>/);
});

test('고른 고객사가 있으면 같은 자리에서 바꿀 수 있고, 목록으로 가도 그 고객사를 기억한다', () => {
  const html = bar('/report?org=36&site=38');
  assert.match(html, /class="admin-context"/);
  assert.match(html, /조회 중인 고객사<small>보기 전용<\/small>/);
  assert.match(html, /<select[^>]*aria-label="조회할 고객사"/);
  assert.match(html, /href="\/admin\/customers\?org=36"/);
  assert.doesNotMatch(html, /입력과 진단 실행은/, '고른 뒤에는 긴 안내를 되풀이하지 않는다');
});

test('여러 고객사를 함께 다루는 목록 화면(all)은 전체 고객사를 고를 수 있고 보기 전용 표시를 하지 않는다', () => {
  const html = bar('/projects', { all: true, page: true });
  assert.match(html, /class="admin-context page-bar"/);
  assert.match(html, /조회 중인 고객사<\/span>/);
  assert.doesNotMatch(html, /보기 전용/);
  assert.match(html, /<option value="" selected="">고객사 확인 중…<\/option>/);
  assert.doesNotMatch(html, /입력과 진단 실행은/);
});
