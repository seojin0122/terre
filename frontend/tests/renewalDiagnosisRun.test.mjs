// 실제 리뉴얼 사업 활동 카드를 서버 렌더링으로 그린다. 진단 요청 중 상태는 부모가 가지므로,
// 입력 저장 뒤 카드가 새로 그려져도(busy=true로 다시 그려져도) 버튼이 잠긴 채 '진단 중…'으로 남아야 한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const root = fileURLToPath(new URL('..', import.meta.url));
let server, ActivityCard, UIProvider, h, render;

const previousLocation = Object.getOwnPropertyDescriptor(globalThis, 'location');
before(async () => {
  // 지도 모듈이 불러올 때 타일 주소의 기준으로 location 을 읽는다
  Object.defineProperty(globalThis, 'location', { configurable: true, value: new URL('http://localhost/') });
  server = await createServer({ root, configFile: false, logLevel: 'silent', appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false }, optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ ActivityCard } = await server.ssrLoadModule('/src/renewal/pages/Diagnosis.tsx'));
  ({ UIProvider } = await server.ssrLoadModule('/src/renewal/lib/ui.tsx'));
  ({ createElement: h } = await import('react'));
  ({ renderToStaticMarkup: render } = await import('react-dom/server'));
});
after(async () => {
  await server?.close();
  if (previousLocation) Object.defineProperty(globalThis, 'location', previousLocation); else delete globalThis.location;
});

const site = {
  id: 38, orgId: 36, name: '시험 사업장', regionName: '시험동', areaHa: 1, hasBoundary: false, activityNote: null,
  industryCode: '20202', industryName: '합성수지 제조업', energySource: null, energyMode: 'none',
  processText: null, materialText: null, scaleM2: null, scaleText: null,
};
const card = busy => render(h(UIProvider, null, h(ActivityCard, {
  s: site, editable: true, hasResult: true, needsRefresh: true, busy, setBusy() {}, onSaved() {}, onDone() {},
})));
const button = html => html.match(/<div class="card-f"><button[^>]*>.*?<\/button>/s)?.[0] ?? '';

test('진단 요청 중으로 다시 그려진 카드는 버튼을 잠그고 진행 중으로 보인다', () => {
  const b = button(card(true));
  assert.match(b, /disabled=""/);
  assert.match(b, /진단 중…/);
});

test('요청이 없으면 다시 진단 버튼을 누를 수 있다', () => {
  const b = button(card(false));
  assert.doesNotMatch(b, /진단 중…/);
  assert.match(b, /저장하고 다시 진단/);
});

test('사업 활동 정보의 입력 칸은 칸 사이 간격을 주는 공통 상자 안에 쌓는다', () => {
  const html = card(false);
  assert.match(html, /<div class="fold-body form-stack">/, '칸 사이 간격이 없는 상자에 칸을 바로 쌓지 않는다');
  // 업종 · 주요 공정 · 규모와 원료 줄이 모두 그 상자의 바로 아래 칸이어야 같은 간격을 받는다
  const body = html.slice(html.indexOf('<div class="fold-body form-stack">'));
  for (const label of ['업종', '주요 공정', '사업 활동 규모', '주요 원료']) assert.match(body, new RegExp(`<label[^>]*>${label}`));
});
