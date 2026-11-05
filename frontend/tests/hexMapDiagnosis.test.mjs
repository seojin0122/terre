import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, context;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  ({ hexDiagnosisContext: context } = await server.ssrLoadModule('/src/lib/hexDiagnosis.ts'));
});
after(async () => { await server?.close(); });
const assessment = () => ({ id: 8, createdAt: '2026-11-05T03:00:00Z', stale: false, actionSnapshotAvailable: true,
  site: { id: 12, orgId: 7, name: '저장된 사업장' }, summary: { coreRadiusM: 5000 },
  issues: [{ code: 'A', name: '열린 이슈', group: 'FIRST', locked: false },
    { code: 'SECRET', name: '비공개', group: 'CHECK', locked: true },
    { code: 'NONE', name: '해당 없음', group: 'NOT_RELEVANT', locked: false }] });

test('같은 사업장·같은 최신 진단에만 범위와 열린 이슈를 연결한다', () => {
  const a = assessment();
  const result = context({ siteId: 12, assessmentId: 8 }, a);
  assert.equal(result.site.name, '저장된 사업장');
  assert.equal(result.coreRadiusM, 5000);
  assert.deepEqual(result.issues.map(issue => issue.code), ['A']);
});

test('다른 사업장·과거 진단·추천 미보존·다른 진단 번호에는 이슈 연결을 표시하지 않는다', () => {
  for (const [params, a] of [
    [{ siteId: 13, assessmentId: 8 }, assessment()],
    [{ siteId: 12, assessmentId: 9 }, assessment()],
    [{ siteId: 12, assessmentId: 8 }, { ...assessment(), stale: true }],
    [{ siteId: 12, assessmentId: 8 }, { ...assessment(), actionSnapshotAvailable: false }],
    [{ siteId: 12, assessmentId: null }, assessment()],
    [null, assessment()],
  ]) assert.equal(context(params, a), null);
});
