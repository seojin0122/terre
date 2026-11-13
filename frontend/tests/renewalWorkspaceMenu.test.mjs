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
const menu = role => render(h(Router, { initialEntries: ['/map?org=2&site=21'] }, h(Menu, { role, params: new URLSearchParams('org=2&site=21') })));

test('관리자는 고객 업무와 운영 관리 메뉴를 함께 쓰고 고객 문맥을 단계 이동에 보존한다', () => {
  const html = menu('ADMIN');
  for (const label of ['고객 업무', '운영 관리', '고객사 조회', '지도(현황)', '진단', '액션', '보고서', '모니터링', '계정 관리']) assert.ok(html.includes(label), label);
  for (const path of ['/map', '/diagnosis', '/action', '/report']) assert.ok(html.includes(`href="${path}?site=21&amp;org=2"`), path);
  assert.ok(html.includes('href="/admin/users"'));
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
