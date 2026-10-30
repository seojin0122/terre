// 단계 주소·선택 검증의 실제 제품 함수를 실행한다. 브라우저/권한 HTTP 검사를 대신하지 않는다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, journey;
before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent',
  });
  journey = await server.ssrLoadModule('/src/lib/journey.ts');
});
after(async () => { await server?.close(); });

const assessment = () => ({
  id: 9, createdAt: '2026-10-30T10:00:00+09:00', stale: false, actionSnapshotAvailable: true,
  site: { id: 7, orgId: 10, name: '합성 사업장' },
  issues: [
    { code: 'water', name: '물 이용', group: 'FIRST', locked: false, evidence: ['합성 근거'] },
    { code: 'land', name: '토지 이용', group: 'CHECK', locked: false, evidence: [] },
    { code: 'hidden', name: '잠금 응답에 섞인 이름', group: 'FIRST', locked: true, evidence: ['비공개'] },
    { code: 'none', name: '해당 없음', group: 'NOT_RELEVANT', locked: false, evidence: [] },
  ],
});
const group = (issueCode, activityCode = `${issueCode}_A`) => ({
  code: `${issueCode}_GROUP`, name: `${issueCode} 활동 그룹`, issueCode, issueName: issueCode,
  issueGroup: 'FIRST', issueGroupName: null, effect: '높음', difficulty: '낮음', steps: ['저감'],
  activities: [{ code: activityCode, name: `${issueCode} 합성 활동`, mitigationStep: '저감', difficulty: '낮음',
    effect: '높음', ecosystem: null, description: '합성 활동 설명', execAvailable: null }],
});
const groups = () => [group('water'), group('land'), group('hidden'), group('none')];
const selected = (patch = {}) => new URLSearchParams({
  site: '7', org: '10', assessment: '9', issue: 'water', activity: 'water_A', evidence: '101', framework: 'TNFD', ...patch,
});
const assertRejected = value => {
  assert.equal(value.invalid, true);
  assert.equal(value.issue, null);
  assert.equal(value.activity, null);
  assert.equal(value.group, null);
};

test('네 단계는 같은 식별자를 유지하고 근거항목은 보고서에만 전달한다', () => {
  const input = selected(); input.set('status', 'unmet'); input.set('class', 'CORP_INPUT'); input.set('view', 'crosswalk');
  input.set('unknown', '전달하지 않을 값');
  const before = input.toString();
  for (const path of ['/map', '/diagnosis', '/action', '/report']) {
    const result = new URLSearchParams(journey.journeySearch(input, path));
    for (const key of ['site', 'org', 'assessment', 'issue', 'activity', 'framework']) assert.equal(result.get(key), input.get(key));
    assert.equal(result.get('evidence'), path === '/report' ? '101' : null);
    for (const key of ['status', 'class', 'view', 'unknown']) assert.equal(result.has(key), false);
  }
  assert.equal(input.toString(), before, '단계 링크를 만들 때 현재 주소 객체를 변경하지 않는다');
});

test('전달할 값이 없거나 빈 값뿐이면 물음표 없는 주소가 된다', () => {
  for (const params of [new URLSearchParams(), new URLSearchParams('site=&org=&assessment=&issue=&framework=&status=unmet')]) {
    assert.equal(journey.journeySearch(params, '/report'), '');
  }
  assert.equal(journey.journeyUrl('/map', { siteId: 7, orgId: 10 }), '/map?site=7&org=10');
});

test('한글·공백·예약 문자가 있는 코드는 인코딩 후 같은 식별자로 왕복한다', () => {
  const issue = '물 & 토지?/#한글=값', activity = '활동+1%&issue=오염', framework = '기준 / A+B';
  const url = journey.journeyUrl('/report', { siteId: 7, orgId: 10, assessmentId: 9,
    issueCode: issue, activityCode: activity, framework, evidenceId: 101 });
  const parsed = new URL(url, 'http://synthetic.invalid');
  assert.equal(parsed.pathname, '/report'); assert.equal(parsed.hash, '');
  assert.equal(parsed.searchParams.get('issue'), issue);
  assert.equal(parsed.searchParams.getAll('issue').length, 1, '코드 내용이 추가 query로 해석되지 않는다');
  assert.equal(parsed.searchParams.get('activity'), activity);
  assert.equal(parsed.searchParams.get('framework'), framework);
  assert.equal(parsed.searchParams.get('evidence'), '101');
  assert.match(url, /%26/); assert.match(url, /%3F/);
  const action = new URL(journey.journeyUrl('/action', { siteId: 7, orgId: 10, assessmentId: 9,
    issueCode: issue, activityCode: activity, framework, evidenceId: 101 }), 'http://synthetic.invalid');
  assert.equal(action.searchParams.has('evidence'), false);
  assert.equal(action.searchParams.get('activity'), activity);
});

test('선택 해제는 진단·이슈·활동·근거 네 키만 모두 지운다', () => {
  const params = selected(); params.append('issue', '중복'); params.set('status', 'unmet');
  assert.deepEqual(journey.JOURNEY_KEYS, ['assessment', 'issue', 'activity', 'evidence']);
  assert.equal(journey.clearJourney(params), params);
  for (const key of journey.JOURNEY_KEYS) assert.equal(params.has(key), false);
  assert.equal(params.get('site'), '7'); assert.equal(params.get('org'), '10');
  assert.equal(params.get('framework'), 'TNFD'); assert.equal(params.get('status'), 'unmet');
});

test('동일 기업의 같은 사업장을 다시 고르면 기존 선택을 유지한다', () => {
  const params = selected(), before = params.toString();
  assert.equal(journey.changeJourneySite(params, { id: 7, orgId: 10 }), params);
  assert.equal(params.toString(), before);
  params.delete('org');
  journey.changeJourneySite(params, { id: 7, orgId: 10 });
  assert.equal(params.get('org'), '10');
  assert.equal(params.get('assessment'), '9'); assert.equal(params.get('activity'), 'water_A');
});

test('사업장이나 기업이 달라지면 이전 선택을 버리고 새 소속을 기록한다', () => {
  for (const site of [{ id: 8, orgId: 10 }, { id: 8, orgId: 11 }, { id: 7, orgId: 11 }]) {
    const params = selected();
    journey.changeJourneySite(params, site);
    assert.equal(params.get('site'), String(site.id)); assert.equal(params.get('org'), String(site.orgId));
    for (const key of journey.JOURNEY_KEYS) assert.equal(params.has(key), false);
    assert.equal(params.get('framework'), 'TNFD');
  }
});

test('사업장 선택 해제는 이전 기업도 지우고 다른 화면 조건은 보존한다', () => {
  const params = selected(); params.set('status', 'unmet');
  journey.changeJourneySite(params, null);
  for (const key of ['site', 'org', ...journey.JOURNEY_KEYS]) assert.equal(params.has(key), false);
  assert.equal(params.get('framework'), 'TNFD'); assert.equal(params.get('status'), 'unmet');
});

test('양의 식별자는 정규 십진수 안전 정수만 받아들인다', () => {
  assert.equal(journey.positiveId('1'), 1); assert.equal(journey.positiveId('7'), 7);
  assert.equal(journey.positiveId(String(Number.MAX_SAFE_INTEGER)), Number.MAX_SAFE_INTEGER);
  for (const value of [null, undefined, '', '0', '-1', '+1', '01', '1.0', '1e2', ' 7', '7 ', 'Infinity',
    'NaN', '７', '7x', '0x10', '1%20', String(Number.MAX_SAFE_INTEGER + 1)]) {
    assert.equal(journey.positiveId(value), null, String(value));
  }
});

test('현재 판정과 활동 스냅샷이 명시된 경우에만 다음 단계로 진행한다', () => {
  assert.equal(journey.isAssessmentCurrent({ stale: false }), true);
  assert.equal(journey.canContinueJourney(assessment()), true);
  for (const value of [null, undefined, {}, { stale: true }, { stale: 'false' }, { stale: 0 }]) {
    assert.equal(journey.isAssessmentCurrent(value), false);
    assert.equal(journey.canContinueJourney(value), false);
  }
  for (const value of [{ stale: false }, { stale: false, actionSnapshotAvailable: false },
    { stale: false, actionSnapshotAvailable: 'true' }, { stale: false, actionSnapshotAvailable: 1 }]) {
    assert.equal(journey.canContinueJourney(value), false);
  }
});

test('유효한 진단·사업장·기업·이슈·활동 조합만 선택으로 복원한다', () => {
  const result = journey.resolveJourney(assessment(), groups(), selected());
  assert.equal(result.invalid, false);
  assert.equal(result.issue.code, 'water'); assert.equal(result.issue.name, '물 이용');
  assert.equal(result.group.code, 'water_GROUP'); assert.equal(result.activity.code, 'water_A');
});

test('선택이 없는 직접 방문과 이슈만 선택한 상태를 구분한다', () => {
  const a = assessment();
  const none = journey.resolveJourney(a, groups(), new URLSearchParams('site=7&org=10&framework=TNFD'));
  assert.equal(none.invalid, false); assert.equal(none.issue, null); assert.equal(none.activity, null);
  const issueOnly = selected(); issueOnly.delete('activity'); issueOnly.delete('evidence');
  const issue = journey.resolveJourney(a, groups(), issueOnly);
  assert.equal(issue.invalid, false); assert.equal(issue.issue.code, 'water');
  assert.equal(issue.group, null); assert.equal(issue.activity, null);
  assertRejected(journey.resolveJourney(a, groups(), new URLSearchParams('evidence=101')));
});

test('다른 진단·사업장·기업 또는 필수 식별자가 없는 선택을 거절한다', () => {
  const a = assessment();
  for (const patch of [{ assessment: '8' }, { assessment: '09' }, { site: '8' }, { site: '07' },
    { org: '11' }, { org: '010' }, { issue: 'absent' }, { issue: '' }]) {
    assertRejected(journey.resolveJourney(a, groups(), selected(patch)));
  }
  for (const key of ['assessment', 'site', 'issue']) {
    const params = selected(); params.delete(key);
    assertRejected(journey.resolveJourney(a, groups(), params));
  }
  const noOrg = selected(); noOrg.delete('org');
  assert.equal(journey.resolveJourney(a, groups(), noOrg).invalid, false, '기업은 응답의 사업장 소속으로 확인할 수 있다');
});

test('잠금·해당 없음·잘못된 이슈는 응답에 활동이 섞여 있어도 거절한다', () => {
  const a = assessment();
  for (const issue of ['hidden', 'none']) {
    assertRejected(journey.resolveJourney(a, groups(), selected({ issue, activity: `${issue}_A` })));
  }
  for (const locked of ['false', 0, null]) {
    const malformed = assessment(); malformed.issues[0].locked = locked;
    assertRejected(journey.resolveJourney(malformed, groups(), selected()));
  }
});

test('과거·최신성 미판정·스냅샷 없음·사업장 누락 응답은 현재 선택이 아니다', () => {
  for (const patch of [{ stale: true }, { stale: undefined }, { actionSnapshotAvailable: false },
    { actionSnapshotAvailable: undefined }, { site: undefined }, { issues: undefined }]) {
    assertRejected(journey.resolveJourney({ ...assessment(), ...patch }, groups(), selected()));
  }
  assert.equal(journey.resolveJourney({ ...assessment(), site: undefined }, groups(), new URLSearchParams()).invalid, false);
});

test('다른 이슈의 활동·없는 활동은 이슈와 함께 선택을 거절한다', () => {
  const a = assessment();
  for (const activity of ['land_A', 'absent']) {
    assertRejected(journey.resolveJourney(a, groups(), selected({ activity })));
  }
  assertRejected(journey.resolveJourney(a, [], selected()));
  const sameCodes = [group('land', 'same'), group('water', 'same')];
  const result = journey.resolveJourney(a, sameCodes, selected({ activity: 'same' }));
  assert.equal(result.invalid, false); assert.equal(result.group.issueCode, 'water');
});

test('선택을 검증하는 동안 진단 스냅샷·활동 목록·현재 주소를 변경하지 않는다', () => {
  const a = assessment(), actions = groups(), params = selected();
  const before = { a: structuredClone(a), actions: structuredClone(actions), params: params.toString() };
  journey.resolveJourney(a, actions, params);
  assert.deepEqual(a, before.a); assert.deepEqual(actions, before.actions); assert.equal(params.toString(), before.params);
});
