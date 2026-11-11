// 실제 리뉴얼 LocationDetail을 서버 렌더링으로 그린다. 저장 당시 가까운 민감지역 목록이 없는 과거 진단(nearest: null)이
// 화면 전체를 멈추지 않고, '등록 자료 없음'이 아닌 '당시 상세 미기록'으로 보이는지 확인한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const root = fileURLToPath(new URL('..', import.meta.url));
let server, LocationDetail, h, render;

before(async () => {
  server = await createServer({ root, configFile: false, logLevel: 'silent', appType: 'custom',
    server: { middlewareMode: true, hmr: false, ws: false }, optimizeDeps: { noDiscovery: true, include: [] }, esbuild: { jsx: 'automatic' } });
  ({ LocationDetail } = await server.ssrLoadModule('/src/renewal/components/Diagnosis.tsx'));
  ({ createElement: h } = await import('react'));
  ({ renderToStaticMarkup: render } = await import('react-dom/server'));
});
after(async () => { await server?.close(); });

const assessment = (spatial, summary = {}) => ({
  id: 1, createdAt: '2026-11-03T07:52:00Z', stale: false, staleReason: null, actionSnapshotAvailable: false,
  speciesGradeBasis: '', speciesGradeChanged: false, tableVersions: [], legend: {}, pressures: [], issues: [],
  input: { industryCode: '20111', industryName: '', areaHa: null, processText: null, scaleText: null, materialText: null },
  summary: { locationLevel: 'HIGH', coreRadiusM: 5000, protectedLayerAvailable: true, insideSensitive: false, protectedWithinCore: 1, topIssue: null, ...summary },
  spatial,
});
const nearestText = html => html.match(/가장 가까운 민감지역<\/span><b>([^<]*)<\/b>/)?.[1];

test('목록이 없는 과거 진단은 멈추지 않고 당시 상세 미기록으로 보인다', () => {
  const html = render(h(LocationDetail, { a: assessment({ nearestSensitiveAreaM: 2100, nearest: null }) }));
  assert.equal(nearestText(html), '당시 상세 미기록');
  assert.doesNotMatch(html, /등록 자료 없음/);
});

test('빈 목록은 지금처럼 반경 안 등록 자료 없음으로 보인다', () => {
  const html = render(h(LocationDetail, { a: assessment({ nearest: [] }) }));
  assert.equal(nearestText(html), '반경 5 km 내 등록 자료 없음');
});

test('목록이 있으면 국립공원 주변 3 km를 뺀 가장 가까운 곳을 보인다', () => {
  const html = render(h(LocationDetail, { a: assessment({ nearest: [
    { kind: 'NATIONAL_PARK_3KM', kindName: '국립공원 주변', name: '무등산 주변', distanceM: 0 },
    { kind: 'NATIONAL_PARK', kindName: '국립공원', name: '무등산국립공원', distanceM: 2100 },
  ] }) }));
  assert.match(nearestText(html), /^무등산국립공원 2\.1 km$/);
});

test('보호지역 자료가 없던 진단은 목록 기록과 상관없이 데이터 없음이다', () => {
  const html = render(h(LocationDetail, { a: assessment({ nearest: null }, { protectedLayerAvailable: false }) }));
  assert.equal(nearestText(html), '데이터 없음');
});
