// 실제 DB/HTTP 검사가 아니다. V9 입력 변경 필드와 실제 mock 저장·재조회·진단 경로의 회귀 검사다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, api, siteBody, diagnosisApi, reportApi, ApiError;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');
before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: key => storage.delete(key),
  } });
  server = await createServer({
    root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' },
  });
  ({ api, siteBody, diagnosisApi, reportApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  await api.post('/auth/login', { email: 'corp@terre.dev', password: 'synthetic-test' });
});
after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage);
  else delete globalThis.sessionStorage;
});

const createSite = name => api.post('/sites', {
  name: `70 합성 검증 ${name}`, lat: 34.94, lng: 127.5, industryCode: '20111', areaHa: 12.34,
  boundary: null, energySource: null, activityNote: '합성 사업 활동', processText: '합성 공정',
  scaleText: '100 ㎡', materialText: '합성 원료',
});
const savedAssessments = () => JSON.parse(storage.get('terre.mock.assessments') ?? '[]');
const rejectWithStatus = async (promise, status) => {
  const error = await promise.then(() => assert.fail('실패 응답이어야 합니다.'), error => error);
  assert.ok(error instanceof ApiError);
  assert.equal(error.status, status);
};

test('입력 버전 8사례 중 이름만 변경하면 같은 진단과 활동 스냅샷을 현재로 유지한다(mock)', async () => {
  const site = await createSite('이름');
  const before = await diagnosisApi.run(site.id);
  await api.put(`/sites/${site.id}`, siteBody(site, { name: '70 이름만 바꿈' }));
  const reloaded = await api.get(`/sites/${site.id}`);
  const latest = await diagnosisApi.latest(site.id);
  assert.equal(reloaded.name, '70 이름만 바꿈');
  assert.equal(latest.site.name, reloaded.name);
  assert.equal(latest.id, before.id);
  assert.equal(latest.stale, false);
  assert.equal(latest.actionSnapshotAvailable, true);
  assert.deepEqual(latest.input, before.input);
  assert.deepEqual(latest.issues, before.issues);
  assert.deepEqual(latest.pressures, before.pressures);
});

// Jira70: 이름 + 면적/활동/공정/규모/원료/업종/좌표 = 8사례. 각 사례를 독립 사업장으로 검사한다.
for (const [label, patch] of [
  ['면적', { areaHa: 13.34 }],
  ['활동 내용', { activityNote: '변경된 합성 사업 활동' }],
  ['공정', { processText: '변경된 합성 공정' }],
  ['규모', { scaleText: '101 ㎡' }],
  ['원료', { materialText: '변경된 합성 원료' }],
  ['업종', { industryCode: '24111' }],
  ['좌표', { lat: 34.95, lng: 127.51 }],
]) {
  test(`입력 버전 8사례: ${label} 변경·원래 값 복원은 과거, 새 진단만 현재다(mock)`, async () => {
    const site = await createSite(label);
    const original = await diagnosisApi.run(site.id);
    const originalRecord = savedAssessments().find(row => row.id === original.id);
    await api.put(`/sites/${site.id}`, siteBody(site, patch));
    const changedSite = await api.get(`/sites/${site.id}`);
    for (const [key, expected] of Object.entries(patch)) assert.deepEqual(changedSite[key], expected);
    const changed = await diagnosisApi.latest(site.id);
    assert.equal(changed.id, original.id, '저장은 진단을 새로 만들지 않는다');
    assert.equal(changed.stale, true);
    assert.deepEqual(changed.input, original.input);
    assert.deepEqual(changed.issues, original.issues);
    assert.deepEqual(changed.pressures, original.pressures);

    await api.put(`/sites/${site.id}`, siteBody(site));
    const restored = await diagnosisApi.latest(site.id);
    assert.equal(restored.id, original.id);
    assert.equal(restored.stale, true, '입력을 되돌려도 변경 번호를 되돌리지 않는다');
    const renewed = await diagnosisApi.run(site.id);
    assert.notEqual(renewed.id, original.id);
    assert.equal(renewed.stale, false);
    assert.equal(renewed.actionSnapshotAvailable, true);
    assert.deepEqual(await diagnosisApi.latest(site.id), renewed);

    // 과거 진단 조회 API가 없는 mock에서 보존 여부만 저장소로 확인한다. 판정 로직을 복제하지 않는다.
    const oldRecord = savedAssessments().find(row => row.id === original.id);
    assert.deepEqual(oldRecord.input, originalRecord.input);
    assert.deepEqual(oldRecord.issues, originalRecord.issues);
    assert.deepEqual(oldRecord.actionPlan, originalRecord.actionPlan);
  });
}

test('동일 입력 반복 저장은 현재 진단과 과거 기록을 변경하지 않는다(mock)', async () => {
  const site = await createSite('같은 값');
  const original = await diagnosisApi.run(site.id);
  const record = savedAssessments().find(row => row.id === original.id);
  await api.put(`/sites/${site.id}`, siteBody(site));
  await api.put(`/sites/${site.id}`, siteBody(await api.get(`/sites/${site.id}`)));
  assert.deepEqual(await diagnosisApi.latest(site.id), original);
  assert.deepEqual(savedAssessments().find(row => row.id === original.id), record);
});

test('저장 성공·진단 503 실패에도 입력과 과거 결과를 유지하고 재진단 성공 후만 현재다(mock)', async () => {
  const site = await createSite('저장 성공 진단 실패');
  const original = await diagnosisApi.run(site.id);
  const originalRecord = savedAssessments().find(row => row.id === original.id);
  const patch = { processText: '저장된 새 공정', scaleText: '123.45 ㎡', materialText: '저장된 새 원료' };
  await api.put(`/sites/${site.id}`, siteBody(site, patch));
  // mock의 공개 실패 주입 경로: 지정한 요청 1회만 503. 실제 배포 API에는 사용하지 않는다.
  storage.set('terre.mock.failOnce', `POST /sites/${site.id}/assessments`);
  await rejectWithStatus(diagnosisApi.run(site.id), 503);
  const saved = await api.get(`/sites/${site.id}`);
  for (const [key, expected] of Object.entries(patch)) assert.equal(saved[key], expected);
  const failed = await diagnosisApi.latest(site.id);
  assert.equal(failed.id, original.id);
  assert.equal(failed.stale, true);
  assert.deepEqual(failed.input, original.input);
  assert.deepEqual(failed.issues, original.issues);
  assert.equal(savedAssessments().filter(row => row.siteId === site.id).length, 1);
  assert.deepEqual(savedAssessments().find(row => row.id === original.id).actionPlan, originalRecord.actionPlan);

  const success = await diagnosisApi.run(site.id);
  assert.notEqual(success.id, original.id);
  assert.equal(success.stale, false);
  assert.equal(success.actionSnapshotAvailable, true);
  for (const key of Object.keys(patch)) assert.equal(success.input[key], patch[key]);
  assert.deepEqual(await diagnosisApi.latest(site.id), success);
});

test('저장 503 실패는 기존 입력과 현재 진단·활동 스냅샷을 바꾸지 않는다(mock)', async () => {
  const site = await createSite('저장 실패');
  const original = await diagnosisApi.run(site.id);
  const record = savedAssessments().find(row => row.id === original.id);
  storage.set('terre.mock.failOnce', `PUT /sites/${site.id}`);
  await rejectWithStatus(api.put(`/sites/${site.id}`, siteBody(site, { materialText: '저장되지 않을 원료' })), 503);
  const reloaded = await api.get(`/sites/${site.id}`);
  assert.equal(reloaded.materialText, site.materialText);
  assert.deepEqual(await diagnosisApi.latest(site.id), original);
  assert.deepEqual(savedAssessments().find(row => row.id === original.id), record);
});

test('액션 준비 자료와 보고서 근거 목록은 같은 근거항목 번호·이름을 사용한다(mock)', async () => {
  const preparation = await api.get('/reports/summary?framework=TNFD');
  const items = await reportApi.items('TNFD');
  assert.ok(preparation.indicators.length > 0);
  for (const row of preparation.indicators) {
    const item = items.find(item => item.id === row.indicatorId);
    assert.ok(item, `준비 자료 ${row.indicatorId}가 보고서에도 존재해야 한다`);
    assert.equal(item.name, row.name);
    assert.equal(item.disclosureCode, row.disclosureCode);
    assert.equal(item.evidenceClass, row.state);
  }
});

test('근거 저장 후 준비·목록·요약이 일치하고 활동 조회만으로 근거 상태를 바꾸지 않는다(mock)', async () => {
  const site = await createSite('활동과 근거 구분');
  const assessment = await diagnosisApi.run(site.id);
  const preparation = await api.get('/reports/summary?framework=TNFD');
  const target = preparation.indicators.find(row => row.status === 'OPEN');
  assert.ok(target);
  const before = await reportApi.summary('TNFD');
  const saved = await reportApi.saveEvidence(target.indicatorId, {
    valueText: '70 합성 기업 전체 근거', valueNum: null, unit: null, uploadId: null,
  });
  assert.equal(saved.status, 'met');
  const items = await reportApi.items('TNFD');
  const summary = await reportApi.summary('TNFD');
  assert.equal(items.find(row => row.id === target.indicatorId)?.evidence.valueText, '70 합성 기업 전체 근거');
  assert.equal(summary.met, before.met + 1);
  assert.equal(summary.unmet, before.unmet - 1);
  assert.equal(summary.totalItems, items.length);
  for (const status of ['met', 'explained', 'unmet']) assert.equal(summary[status], items.filter(row => row.status === status).length);
  const prepared = await api.get('/reports/summary?framework=TNFD');
  assert.equal(prepared.indicators.find(row => row.indicatorId === target.indicatorId)?.status, 'FULFILLED');

  await api.get(`/assessments/${assessment.id}/actions?sort=priority`);
  await api.get(`/assessments/${assessment.id}/actions?sort=effect`);
  assert.deepEqual(await reportApi.items('TNFD'), items);
  assert.deepEqual(await reportApi.summary('TNFD'), summary);
  assert.deepEqual(await api.get('/reports/summary?framework=TNFD'), prepared);
});

test('합성 기업별 근거 저장은 격리되고 다른 기업·고객 미선택 요청을 거절한다(mock)', async () => {
  const owner = await api.get('/me');
  const aItems = await reportApi.items('TNFD');
  const target = aItems.find(row => row.status === 'unmet');
  assert.ok(target);
  const aSaved = await reportApi.saveEvidence(target.id, {
    valueText: '70 합성 기업 A만의 근거', valueNum: null, unit: null, uploadId: null,
  });
  let other;
  try {
    other = await api.post('/auth/signup', {
      email: 'journey70-other@example.invalid', password: 'Synthetic123!', name: '70 합성 담당자 B',
      orgName: '70 합성 기업 B', agreedTerms: true,
    });
    assert.notEqual(other.org.id, owner.org.id);
    const bItems = await reportApi.items('TNFD');
    assert.deepEqual(bItems.find(row => row.id === target.id), target, 'B는 A의 저장값을 물려받지 않는다');
    const bSaved = await reportApi.saveEvidence(target.id, {
      valueText: '70 합성 기업 B만의 근거', valueNum: null, unit: null, uploadId: null,
    });
    assert.equal(bSaved.evidence.valueText, '70 합성 기업 B만의 근거');
    await rejectWithStatus(reportApi.items('TNFD', { org: owner.org.id }), 403);
    await rejectWithStatus(reportApi.summary('TNFD', { org: owner.org.id }), 403);
    await rejectWithStatus(api.get(`/reports/summary?framework=TNFD&orgId=${owner.org.id}`), 403);

    await api.post('/auth/login', { email: 'consultant@terre.dev', password: 'synthetic-test' });
    await rejectWithStatus(reportApi.items('TNFD'), 400);
    await rejectWithStatus(reportApi.summary('TNFD'), 400);
    await rejectWithStatus(api.get('/reports/summary?framework=TNFD'), 400);
    const aRead = await reportApi.items('TNFD', { org: owner.org.id });
    const bRead = await reportApi.items('TNFD', { org: other.org.id });
    assert.deepEqual(aRead.find(row => row.id === target.id), aSaved);
    assert.deepEqual(bRead.find(row => row.id === target.id), bSaved);
  } finally {
    await api.post('/auth/login', { email: owner.email, password: 'synthetic-test' });
  }
  assert.deepEqual((await reportApi.items('TNFD')).find(row => row.id === target.id), aSaved);
});

test('담당 계정이 없는 기존 고객사도 같은 범위로 조회·내보내며 없는 기업은 거절한다(mock)', async () => {
  const owner = await api.get('/me');
  try {
    await api.post('/auth/login', { email: 'consultant@terre.dev', password: 'synthetic-test' });
    const customers = await api.get('/projects/customers');
    assert.ok(customers.some(org => org.id === 11));
    assert.ok(Array.isArray(await reportApi.frameworks({ org: 11 })));
    const items = await reportApi.items('TNFD', { org: 11 });
    const summary = await reportApi.summary('TNFD', { org: 11 });
    assert.equal(summary.totalItems, items.length);
    const preparation = await api.get('/reports/summary?framework=TNFD&orgId=11');
    assert.ok(preparation.indicators.every(row => items.some(item => item.id === row.indicatorId)));
    const exported = await reportApi.createExport({ format: 'PDF', framework: 'TNFD', siteId: null }, { org: 11 });
    assert.equal(exported.framework, 'TNFD'); assert.equal(exported.siteId, null);
    assert.equal(exported.status, 'QUEUED');
    for (const url of ['/report/frameworks?org=999', '/report/items?framework=TNFD&org=999',
      '/report/summary?framework=TNFD&org=999', '/reports/summary?framework=TNFD&orgId=999']) {
      await rejectWithStatus(api.get(url), 400);
    }
    await rejectWithStatus(reportApi.createExport({ format: 'PDF', framework: 'TNFD', siteId: null }, { org: 999 }), 400);
  } finally {
    await api.post('/auth/login', { email: owner.email, password: 'synthetic-test' });
  }
});
