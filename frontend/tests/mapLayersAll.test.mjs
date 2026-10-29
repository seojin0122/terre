// 보호지역 레이어 전체 선택 · 해제의 상태 계산과 서버 렌더 회귀 검사. 클릭과 지도 반응은 브라우저에서 확인한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server;
let MapLayersAll;
let allState;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)),
    configFile: false,
    envDir: false,
    logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false },
    appType: 'custom',
  });
  ({ MapLayersAll, allState } = await server.ssrLoadModule('/src/analysis/MapLayersAll.tsx'));
});

after(async () => { await server?.close(); });

const render = (props = {}) => renderToStaticMarkup(createElement(MapLayersAll, {
  on: 0, total: 3, disabled: false, onChange: () => {}, ...props,
}));

test('켠 수에 따라 전체 · 일부 · 없음을 정한다', () => {
  assert.equal(allState(3, 3), 'all');
  assert.equal(allState(1, 3), 'some');
  assert.equal(allState(0, 3), 'none');
});

test('레이어 목록이 비면 켠 수와 관계없이 없음이다', () => {
  assert.equal(allState(0, 0), 'none');
  assert.equal(allState(2, 0), 'none');
});

test('다른 토글과 같은 버튼이고 전체 · 일부 · 없음을 눌림 상태로 알린다', () => {
  assert.match(render({ on: 3 }), /<button[^>]*class="tg tg-all all"[^>]*aria-pressed="true"/);
  assert.match(render({ on: 1 }), /class="tg tg-all some"[^>]*aria-pressed="mixed"/);
  assert.match(render({ on: 0 }), /class="tg tg-all none"[^>]*aria-pressed="false"/);
});

test('목록이 비거나 받는 중 · 실패면 누를 수 없다', () => {
  assert.match(render({ total: 0 }), /disabled/);
  assert.match(render({ disabled: true }), /disabled/);
  assert.doesNotMatch(render(), /disabled/);
  assert.ok(render().includes('보호지역 전체'));
});
