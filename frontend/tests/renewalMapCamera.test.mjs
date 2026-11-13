// 실제 MapCtl 카메라 메서드를 지도 대역(명령 기록기)으로 실행한다. WebGL · 지도 타일 · 실제 load 이벤트는 쓰지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, MapCtl;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    logLevel: 'silent', appType: 'custom', server: { middlewareMode: true, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] } });
  ({ MapCtl } = await server.ssrLoadModule('/src/renewal/lib/map/MapCtl.ts'));
});
after(async () => { await server?.close(); });

/** 준비 전 상태의 MapCtl(생성자 없이 실제 메서드만). 지도는 받은 카메라 명령을 순서대로 적는다 */
function controller() {
  const calls = [];
  const map = {
    cameraForBounds: () => ({ center: [127, 36], zoom: 11 }),
    easeTo: o => calls.push(['easeTo', o.center]),
    jumpTo: o => calls.push(['jumpTo', o.center]),
    fitBounds: () => calls.push(['fitBounds']),
    panBy: () => calls.push(['panBy']),
  };
  const ctl = Object.create(MapCtl.prototype);
  Object.assign(ctl, { map, ready: false, queue: [], pendingCam: null, intent: 0, cameraSet: false, layers: { admin: true, relief: true, rings: true, kinds: {} } });
  ctl.applyLayers = () => {};
  return { ctl, calls };
}
const site = { id: 1, lat: 34.85, lng: 127.69 };
const pad = { top: 40, bottom: 40, left: 40, right: 450 };

test('지도 준비 전에 받은 카메라 명령은 마지막 하나만 실행된다(첫 진단 → 준비 전 지도 메뉴 복귀)(재검토 3-B)', () => {
  const { ctl, calls } = controller();
  ctl.flyToSite(site, pad);                                         // 진단에 처음 들어옴
  ctl.overview(pad);                                                // 준비 전에 지도 메뉴로 돌아옴(전체 지도)
  assert.equal(calls.length, 0, '준비 전에는 실행하지 않는다');
  ctl.applyLayersWhenReady();
  assert.deepEqual(calls.map(c => c[0]), ['fitBounds'], '옛 사업장 이동이 나중에 실행되어 전체 지도를 덮지 않는다');

  const second = controller();
  second.ctl.flyToSite(site, pad);
  second.ctl.restoreCamera({ center: [128, 35], zoom: 7, pitch: 0, bearing: 0 });   // 준비 전에 기억한 위치 복원
  second.ctl.applyLayersWhenReady();
  assert.deepEqual(second.calls, [['jumpTo', [128, 35]]]);
});

test('카메라 명령마다 의도 번호가 늘어 늦은 응답이 그사이의 이동을 알아챌 수 있고, 준비 뒤에는 바로 실행된다', () => {
  const { ctl, calls } = controller();
  ctl.applyLayersWhenReady();
  const before = ctl.cameraIntent();
  ctl.overview(pad, true);
  assert.equal(ctl.cameraIntent(), before + 1);
  ctl.flyToSite(site, pad);
  ctl.panX(100);
  assert.equal(ctl.cameraIntent(), before + 3, '사업장 이동 · 카드 접기 이동도 의도 변경이다');
  assert.deepEqual(calls.map(c => c[0]), ['fitBounds', 'easeTo', 'panBy']);
});
