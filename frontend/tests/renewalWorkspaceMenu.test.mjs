import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { MemoryRouter } from 'react-router';

let server, Menu, Router, h, render, view;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    logLevel: 'silent', appType: 'custom', server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ WorkspaceMenu: Menu } = await server.ssrLoadModule('/src/renewal/layout/Shell.tsx'));
  view = await server.ssrLoadModule('/src/renewal/lib/viewState.ts');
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
  // 프로젝트 · 모니터링 · 종 후보 검토도 보던 고객사(만)를 넘긴다
  for (const path of ['/projects', '/monitoring', '/review']) assert.ok(html.includes(`href="${path}?org=2"`), path);
});

test('운영 관리 화면에서는 운영 메뉴만 보이고, 고객 업무 단추는 보던 고객사를 이어서 연다', () => {
  const html = menu('ADMIN', '/admin/users?org=2&site=21');
  for (const label of ['계정 관리', '서비스 설정', '공시 기준', '활동유형 · 대조표 관리', '레이어 설정', '기준 자료', '업로드 현황']) assert.ok(html.includes(label), label);
  assert.ok(!html.includes('지도(현황)'));
  assert.match(html, /<a[^>]*class="on"[^>]*aria-current="true"[^>]*>운영 관리<\/a>/);
  assert.ok(html.includes('href="/admin/customers?site=21&amp;org=2"'));
});

test('실제 왕복 순서: 고객 업무(고객사 · 사업장) → 운영 관리 → 고객 업무 단추가 보던 고객사 · 사업장을 이어서 연다', () => {
  view.clearViewState();
  const links = (at, query) => {
    const params = new URLSearchParams(query);
    const ctx = view.rememberWorkContext(1, 'ADMIN', at, params);   // Shell 이 렌더마다 정하고 저장한다
    return render(h(Router, { initialEntries: [at + (query ? `?${query}` : '')] }, h(Menu, { role: 'ADMIN', params: view.workContextParams(ctx, params) })));
  };
  assert.ok(links('/map', 'org=2&site=21').includes('href="/admin/users"'));
  const atOps = links('/admin/users', '');
  assert.ok(atOps.includes('href="/admin/customers?site=21&amp;org=2"'), '고객 업무 단추가 고객사 · 사업장을 이어야 한다');
  assert.ok(atOps.includes('href="/admin/settings"'), '운영 메뉴 링크에는 고객 문맥을 붙이지 않는다');
  // 같은 고객사의 프로젝트 목록을 거쳐도 지도 링크에 사업장이 남는다
  const atProjects = links('/projects', 'org=2');
  assert.ok(atProjects.includes('href="/map?site=21&amp;org=2"'), atProjects.match(/href="\/map[^"]*"/)?.[0]);
  // 전체 고객사를 고르면 그 렌더부터 고객사 문맥을 붙이지 않는다
  const atAll = links('/projects', '');
  assert.ok(atAll.includes('href="/map"'), atAll.match(/href="\/map[^"]*"/)?.[0]);
  view.clearViewState();
});

test('같은 설정을 두 메뉴에 두지 않는다: 가입 · 서비스 설정과 ISIC5 연계 메뉴가 없고 서비스 설정 · 대조표 관리 한 곳씩이다', () => {
  const html = menu('ADMIN', '/admin/settings');
  for (const label of ['가입 · 서비스 설정', 'ISIC5 연계']) assert.ok(!html.includes(label), label);
  for (const path of ['/admin/preferences', '/admin/isic5']) assert.ok(!html.includes(`href="${path}"`), path);
  assert.equal(html.match(/href="\/admin\/settings"/g)?.length, 1);
});

/** 메뉴 항목마다 그린 아이콘(svg 안쪽)을 모은다 */
const icons = html => [...html.matchAll(/<a[^>]*aria-label="([^"]+)"[^>]*><span class="sq"><svg[^>]*>(.*?)<\/svg>/g)].map(m => ({ label: m[1], svg: m[2] }));

test('메뉴 아이콘은 역할마다 모든 메뉴에서 서로 다른 모양이다(관리자는 두 묶음을 합쳐서)', () => {
  for (const [role, pages] of [['ADMIN', ['/map', '/admin/users']], ['CORP', ['/map']], ['CONSULTANT', ['/map']]]) {
    const all = pages.flatMap(at => icons(menu(role, at)));
    assert.ok(all.length >= (role === 'ADMIN' ? 16 : 6), `${role} 메뉴 ${all.length}개`);
    const seen = new Map();
    for (const { label, svg } of all) {
      assert.ok(!seen.has(svg), `${role}: '${label}' 아이콘이 '${seen.get(svg)}'와 같다`);
      seen.set(svg, label);
    }
  }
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
