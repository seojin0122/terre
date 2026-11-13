import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { MemoryRouter } from 'react-router';

let server, Menu, Router, h, render;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    logLevel: 'silent', appType: 'custom', server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ WorkspaceMenu: Menu } = await server.ssrLoadModule('/src/renewal/layout/Shell.tsx'));
  Router = MemoryRouter;
  ({ createElement: h } = await import('react'));
  ({ renderToStaticMarkup: render } = await import('react-dom/server'));
});
after(async () => { await server?.close(); });
const menu = (role, at = '/map?org=2&site=21') => render(h(Router, { initialEntries: [at] }, h(Menu, { role, params: new URLSearchParams(at.split('?')[1] ?? '') })));

test('관리자는 고객 업무 · 운영 관리 두 단추로 오가고, 고객 업무 화면에서는 고객 업무 메뉴만 보며 고객 문맥을 단계 이동에 보존한다', () => {
  const html = menu('ADMIN');
  for (const label of ['고객 업무', '운영 관리', '고객사 조회', '지도(현황)', '진단', '액션', '보고서', '모니터링']) assert.ok(html.includes(label), label);
  for (const path of ['/map', '/diagnosis', '/action', '/report']) assert.ok(html.includes(`href="${path}?site=21&amp;org=2"`), path);
  // 운영 관리 단추는 계정 관리로 간다. 운영 메뉴 항목은 고객 업무 화면에서 줄에 늘어놓지 않는다
  assert.ok(html.includes('href="/admin/users"'));
  for (const label of ['레이어 설정', '활동유형 · 대조표 관리', '업로드 현황']) assert.ok(!html.includes(label), label);
  assert.match(html, /<a[^>]*class="on"[^>]*aria-current="true"[^>]*>고객 업무<\/a>/);
});

test('운영 관리 화면에서는 운영 메뉴만 보이고, 고객 업무 단추는 보던 고객사를 이어서 연다', () => {
  const html = menu('ADMIN', '/admin/users?org=2&site=21');
  for (const label of ['계정 관리', '가입 · 서비스 설정', '레이어 설정', '업로드 현황']) assert.ok(html.includes(label), label);
  assert.ok(!html.includes('지도(현황)'));
  assert.match(html, /<a[^>]*class="on"[^>]*aria-current="true"[^>]*>운영 관리<\/a>/);
  assert.ok(html.includes('href="/admin/customers?site=21&amp;org=2"'));
});

test('기업 담당자는 운영·고객사 전환 메뉴 없이 자기 업무만 본다', () => {
  const html = menu('CORP');
  assert.ok(html.includes('사업장 문서'));
  assert.ok(!html.includes('/admin/'));
  assert.ok(!html.includes('/monitoring'));
});

test('컨설턴트의 기존 고객 업무 메뉴와 문서 접근 범위를 유지한다', () => {
  const html = menu('CONSULTANT');
  assert.ok(!html.includes('사업장 문서'));
  assert.ok(html.includes('/projects'));
  assert.ok(html.includes('/review'));
  assert.ok(html.includes('/monitoring'));
  assert.ok(!html.includes('/admin/users'));
});
