// 실제 표시 컴포넌트의 서버 렌더 회귀 검사. 클릭·HTTP·지도 동작은 브라우저에서 별도로 확인한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let MapLayersStatus;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)),
    configFile: false,
    envDir: false,
    logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false },
    appType: 'custom',
  });
  ({ MapLayersStatus } = await server.ssrLoadModule('/src/analysis/MapLayersStatus.tsx'));
});

after(async () => { await server?.close(); });

const render = (props = {}) => renderToStaticMarkup(createElement(MapLayersStatus, {
  loading: false, error: undefined, empty: false, onRetry: () => {}, ...props,
}));
const buttonCount = html => (html.match(/<button\b/g) ?? []).length;

test('최초 조회 중에는 진행 상태를 알리고 빈 목록이나 실패로 표시하지 않는다', () => {
  const html = render({ loading: true, empty: true });
  assert.ok(html.includes('role="status"'));
  assert.ok(html.includes('보호지역 정보를 불러오는 중…'));
  assert.ok(!html.includes('role="alert"'));
  assert.ok(!html.includes('현재 제공되는 보호지역 레이어가 없습니다.'));
  assert.equal(buttonCount(html), 0);
});

test('조회 실패는 정상 빈 목록과 구분하고 접근 가능한 재시도 버튼을 표시한다', () => {
  const html = render({ error: '합성 서버 오류', empty: true });
  assert.ok(html.includes('role="alert"'));
  assert.ok(html.includes('보호지역 정보를 불러오지 못했습니다.'));
  assert.match(html, /<button[^>]*type="button"[^>]*>다시 시도<\/button>/);
  assert.equal(buttonCount(html), 1);
  assert.ok(!html.includes('현재 제공되는 보호지역 레이어가 없습니다.'));
  assert.ok(!html.includes('보호지역 정보를 불러오는 중…'));
});

test('정상 빈 목록은 오류나 재시도가 아닌 제공 목록 안내를 표시한다', () => {
  const html = render({ empty: true });
  assert.ok(html.includes('현재 제공되는 보호지역 레이어가 없습니다.'));
  assert.ok(!html.includes('role="alert"'));
  assert.ok(!html.includes('role="status"'));
  assert.ok(!html.includes('불러오지 못했습니다'));
  assert.equal(buttonCount(html), 0);
});

test('정상 레이어 목록이 있으면 불필요한 상태 안내를 만들지 않는다', () => {
  assert.equal(render(), '');
});

test('재시도 중에는 이전 오류보다 로딩을 우선하며 재시도 버튼을 다시 노출하지 않는다', () => {
  const html = render({ loading: true, error: '이전 합성 오류', empty: true });
  assert.ok(html.includes('role="status"'));
  assert.ok(html.includes('보호지역 정보를 불러오는 중…'));
  assert.ok(!html.includes('role="alert"'));
  assert.ok(!html.includes('이전 합성 오류'));
  assert.ok(!html.includes('다시 시도'));
  assert.equal(buttonCount(html), 0);
});

test('실패 상태에서는 오래된 목록 유무와 관계없이 사용자용 오류를 표시한다', () => {
  const html = render({ error: 'SYNTHETIC_INTERNAL_DATABASE_DETAIL', empty: false });
  assert.ok(html.includes('role="alert"'));
  assert.ok(html.includes('보호지역 정보를 불러오지 못했습니다.'));
  assert.equal(buttonCount(html), 1);
  assert.ok(!html.includes('SYNTHETIC_INTERNAL_DATABASE_DETAIL'));
  assert.ok(!html.includes('현재 제공되는 보호지역 레이어가 없습니다.'));
});
