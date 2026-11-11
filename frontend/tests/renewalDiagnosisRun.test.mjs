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
