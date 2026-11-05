import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server, DiagnosisSummary, DiagnosisLocation;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  ({ DiagnosisSummary, DiagnosisLocation } = await server.ssrLoadModule('/src/pages/DiagnosisReference.tsx'));
});
after(async () => { await server?.close(); });
const assessment = (summary = {}, issues = []) => ({ id: 1, createdAt: '2026-11-05T03:10:00Z', stale: false,
  summary: { industry: {}, ...summary }, issues });
const render = (Component, a) => renderToStaticMarkup(createElement(Component, { a }));

test('요약은 저장된 그룹 건수와 반경을 표시하고 잠긴 이슈 이름은 노출하지 않는다', () => {
  const a = assessment({ groupCounts: { FIRST: 2, CHECK: 1, REFERENCE: 0, INCALCULABLE: 0 }, locationLevel: 'HIGH', coreRadiusM: 3000 },
    [{ code: 'A', name: '공개 이슈', locked: false, group: 'FIRST' },
      { code: 'SECRET', name: '비공개 이름', locked: true, group: 'FIRST' }]);
  const html = render(DiagnosisSummary, a);
  assert.ok(html.includes('공개 이슈'));
  assert.ok(!html.includes('비공개 이름'));
  assert.ok(html.includes('위치 민감도 높음'));
  assert.ok(html.includes('반경 3.0 km 기준'));
  assert.ok(html.includes('<b>2</b>'));
});

test('저장하지 않은 위치 상세를 실제 0건이나 아니요로 바꾸지 않는다', () => {
  const html = render(DiagnosisLocation, assessment({ locationLevel: 'MID', coreRadiusM: 5000 }));
  assert.ok(html.includes('데이터 없음'));
  assert.ok(!html.includes('0종'));
  assert.ok(!html.includes('0건'));
  assert.ok(!html.includes('아니요'));
});

test('저장된 보호지역 자료 없음은 잘못 기록된 0과 내부 여부보다 우선한다', () => {
  const a = assessment({ locationLevel: 'ND', protectedLayerAvailable: false, insideSensitive: false,
    protectedWithinCore: 0, speciesWithinCore: 0, endangeredWithinCore: 0 });
  a.spatial = { nearestSensitiveAreaM: 50 };
  const html = render(DiagnosisLocation, a);
  assert.ok(!html.includes('0.05 km'));
  assert.ok(!html.includes('아니요'));
  assert.ok(!html.includes('0건'));
  assert.ok(html.includes('0종'));
});

test('새 진단의 저장된 보호지역 이름과 실제 빈 목록을 과거 미기록과 구분한다', () => {
  const a = assessment({ protectedLayerAvailable: true, coreRadiusM: 5000 });
  a.spatial = { nearest: [{ name: '보전지역A', kind: 'NATURE_RESERVE', distanceM: 250 }] };
  assert.ok(render(DiagnosisLocation, a).includes('보전지역A 0.25 km'));
  a.spatial = { nearest: [] };
  assert.ok(render(DiagnosisLocation, a).includes('반경 5.0 km 안에 없음'));
  a.spatial = { nearest: null };
  assert.ok(!render(DiagnosisLocation, a).includes('반경 5.0 km 안에 없음'));
});


test('멸종위기 종수만 기록한 진단은 전체 관측종 수로 바꾸지 않고 정확한 범위를 표시한다', () => {
  const html = render(DiagnosisLocation, assessment({ endangeredWithinCore: 3 }));
  assert.ok(html.includes('멸종위기종 기록'));
  assert.ok(html.includes('3종'));
  assert.ok(!html.includes('보호종 기록</span><b>3종'));
});
