import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
import { canUseActions, clearActionSelection, inquiryMessage, openActionIssues, preparationStatus, resolveActionSelection, visibleActionGroups } from '../src/lib/actionPanel.ts';
let server, mockActionPlan, sortMockActions, groups;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  ({ mockActionPlan, sortMockActions } = await server.ssrLoadModule('/src/lib/mockActions.ts'));
  groups = mockActionPlan(a).groups;
});
after(async () => { await server?.close(); });

const a = { id: 9, createdAt: '2026-10-30T10:00:00+09:00', stale: false, actionSnapshotAvailable: true,
  site: { id: 7, orgId: 10, name: '합성 사업장' }, issues: [
    { code: 'water', name: '물 이용', group: 'FIRST', evidence: ['합성 근거'] },
    { code: 'land', name: '토지 이용', group: 'CHECK', evidence: [] },
    { code: 'hidden', name: '잠긴 이름', group: 'FIRST', locked: true, evidence: ['비공개'] },
    { code: 'none', name: '무관', group: 'NOT_RELEVANT' },
  ] };
const params = (more = {}) => new URLSearchParams({ site: '7', org: '10', assessment: '9', issue: 'water', activity: 'water_A', ...more });

test('현재 입력·활동 스냅샷·사업장·기업이 모두 일치해야 활동을 사용한다', () => {
  assert.equal(canUseActions(a, 7, 10), true);
  for (const overrides of [{ stale: true }, { stale: undefined }, { actionSnapshotAvailable: false }, { actionSnapshotAvailable: undefined }, { site: undefined }, { site: { id: 8, orgId: 10 } }, { site: { id: 7, orgId: 11 } }]) {
    assert.equal(canUseActions({ ...a, ...overrides }, 7, 10), false);
  }
  assert.equal(canUseActions(undefined, 7, 10), false);
});

test('열린 이슈만 표시하고 잠금·해당 없음 이슈의 잘못 섞인 활동을 제거한다', () => {
  assert.deepEqual(openActionIssues(a).map(i => i.code), ['water', 'land']);
  const plan = { groups: [...groups, { ...groups[0], issueCode: 'hidden' }, { ...groups[0], issueCode: 'none' }] };
  assert.deepEqual(visibleActionGroups(a, plan).map(g => g.issueCode), ['water', 'land']);
  assert.deepEqual(openActionIssues({ ...a, issues: undefined }), []);
});

test('이슈·활동은 같은 진단·사업장·기업과 서버 연결 관계로 확인한다', () => {
  const found = resolveActionSelection(a, groups, params(), 7, 10);
  assert.equal(found.invalid, false);
  assert.equal(found.activity.code, 'water_A');
  for (const more of [{ assessment: '8' }, { site: '8' }, { org: '11' }, { issue: 'hidden' }, { issue: 'none' }, { activity: 'land_A' }, { activity: 'absent' }]) {
    const invalid = resolveActionSelection(a, groups, params(more), 7, 10);
    assert.equal(invalid.invalid, true);
    assert.equal(invalid.activity, null);
    assert.equal(invalid.issue, null);
  }
  assert.equal(resolveActionSelection(a, groups, new URLSearchParams(), 7, 10).invalid, false);
  assert.equal(resolveActionSelection({ ...a, stale: true }, groups, params(), 7, 10).activity, null);
});

test('이슈만 고를 수 있고 사업장 전환은 이슈·활동·근거를 비운다', () => {
  const p = params(); p.delete('activity');
  assert.equal(resolveActionSelection(a, groups, p, 7, 10).issue.code, 'water');
  p.set('framework', 'TNFD'); p.set('evidence', '4');
  clearActionSelection(p);
  assert.equal(p.toString(), 'site=7&org=10&framework=TNFD');
});

test('과거 선택을 일반 상담 메시지에 넣지 않는다', () => {
  const general = inquiryMessage('합성 사업장');
  assert.ok(!general.includes('진단:'));
  assert.ok(!general.includes('활동 후보:'));
  const selected = inquiryMessage('합성 사업장', a, openActionIssues(a)[0], groups[0].activities[0]);
  assert.ok(selected.includes('#9'));
  assert.ok(selected.includes('이슈: 물 이용'));
  assert.ok(selected.includes('활동 후보: 합성 서식환경 개선'));
});

test('사업장별 상태 누락을 기업 전체 충족으로 대체하지 않는다', () => {
  const row = { status: 'FULFILLED', siteScoped: true, sites: [{ siteId: 8, status: 'FULFILLED' }] };
  assert.equal(preparationStatus(row, 7), null);
  assert.equal(preparationStatus({ ...row, sites: [{ siteId: 7, status: 'OPEN' }] }, 7), 'OPEN');
  assert.equal(preparationStatus({ ...row, siteScoped: false }, 7), 'FULFILLED');
});

test('합성 정렬은 완성본처럼 효과·난이도·그룹 순이며 스냅샷은 바꾸지 않는다', () => {
  const plan = mockActionPlan(a);
  const before = structuredClone(plan);
  assert.deepEqual(sortMockActions(plan, 'priority').groups.map(g => g.issueCode), ['water', 'land']);
  assert.deepEqual(sortMockActions(plan, 'effect').groups.map(g => g.issueCode), ['water', 'land']);
  assert.deepEqual(sortMockActions(plan, 'difficulty').groups.map(g => g.issueCode), ['land', 'water']);
  assert.deepEqual(plan, before);
});
