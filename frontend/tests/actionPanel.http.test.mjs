// 실제 네트워크 대신 fetch 응답을 주입해 HTTP 경로·직렬화·오류 전달을 확인한다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';
let server, actionApi, ApiError;
const originalFetch = globalThis.fetch;
const requests = [];
let next = { status: 200, body: {} };
before(async () => {
  globalThis.fetch = async (url, init) => { requests.push({ url, ...init }); if (next instanceof Error) throw next;
    return new Response(next.status === 204 ? null : JSON.stringify(next.body), { status: next.status }); };
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"false"' } });
  ({ ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
  ({ actionApi } = await server.ssrLoadModule('/src/lib/actionApi.ts'));
});
after(async () => { await server?.close(); globalThis.fetch = originalFetch; });

test('최근 진단 204와 추천 정렬·준비 자료의 실제 팀 HTTP 경로를 사용한다', async () => {
  next = { status: 204 }; assert.equal(await actionApi.latest(7), undefined);
  assert.equal(requests.at(-1).url, '/api/v1/sites/7/assessments/latest');
  next = { status: 200, body: { sort: 'effect', groups: [], source: '', lockedGroups: null, lockedIssues: null } };
  await actionApi.plan(9, 'effect'); assert.equal(requests.at(-1).url, '/api/v1/assessments/9/actions?sort=effect');
  next = { status: 200, body: [] };
  await actionApi.preparation('TNFD', 10); assert.equal(requests.at(-1).url, '/api/v1/report/items?framework=TNFD&org=10');
  assert.equal(requests.at(-1).credentials, 'include');
});

test('준비 자료는 실제 항목 ID·세 상태·선택 사업장 상태와 메타를 보존한다', async () => {
  next = { status: 200, body: [
    { id: 17, name: '위치 근거', disclosureCode: 'Strategy D', evidenceClass: 'SECURED', inputType: 'auto',
      requiredData: '보호지역 목록', rule: 'map', mvpScope: 'MVP', supplyChannel: 'Terre 지도', siteScoped: false,
      status: 'met', sites: [{ siteId: 7, siteName: '사업장 7', status: 'unmet' }] },
    { id: 18, name: '기업 계획', disclosureCode: null, evidenceClass: 'CORP_INPUT', inputType: 'text',
      requiredData: null, rule: 'corp', mvpScope: null, supplyChannel: null, siteScoped: false,
      status: 'explained', sites: [] },
  ] };
  const result = await actionApi.preparation('TNFD');
  assert.equal(requests.at(-1).url, '/api/v1/report/items?framework=TNFD');
  assert.equal(result.framework, 'TNFD');
  const [map, corp] = result.indicators;
  assert.equal(map.indicatorId, 17);
  assert.equal(map.guide, '보호지역 목록');
  assert.equal(map.status, 'FULFILLED');
  assert.equal(map.siteScoped, true);
  assert.equal(map.sites[0].status, 'OPEN');
  assert.equal(map.supplyChannel, 'Terre 지도');
  assert.equal(corp.status, 'EXPLAINED');
  assert.equal(corp.siteScoped, false);
  assert.equal(corp.mvpScope, null);
});

test('알 수 없는 상태·규칙·분류와 빠진 메타를 미충족 0건으로 표시하지 않는다', async () => {
  const row = { id: 17, name: '위치 근거', disclosureCode: null, evidenceClass: 'SECURED', inputType: 'auto',
    requiredData: null, rule: 'map', mvpScope: 'MVP', supplyChannel: null, siteScoped: false,
    status: 'unmet', sites: [] };
  for (const changed of [{ status: 'unknown' }, { rule: 'unknown' }, { evidenceClass: 'unknown' },
    { sites: [{ siteId: 7, siteName: '사업장', status: 'unknown' }] }, { siteScoped: undefined }]) {
    next = { status: 200, body: [{ ...row, ...changed }] };
    await assert.rejects(actionApi.preparation('TNFD'), e => e instanceof ApiError && e.message.includes('공시 준비 항목 응답'));
  }
  const { mvpScope: _mvpScope, ...missing } = row;
  next = { status: 200, body: [missing] };
  await assert.rejects(actionApi.preparation('TNFD'), e => e instanceof ApiError && e.message.includes('공시 준비 항목 응답'));
  next = { status: 200, body: [row, row] };
  await assert.rejects(actionApi.preparation('TNFD'), e => e instanceof ApiError && e.message.includes('공시 준비 항목 응답'));
});

test('문의 본문은 선택 그룹·사업장·명시 동의 그대로 전송하고 근거 저장 API를 호출하지 않는다', async () => {
  const body = { type: 'PROJECT', activityGroup: 'group', siteId: 7, contactName: '합성 담당자', email: 'qa@example.invalid', wishPeriod: '미정', message: '합성 상담', agree: true };
  next = { status: 201, body: { id: 1, ticketNo: 'SYN-1', status: 'NEW' } };
  assert.equal((await actionApi.inquire(body)).ticketNo, 'SYN-1');
  const sent = requests.at(-1); assert.equal(sent.url, '/api/v1/inquiries');
  assert.equal(sent.method, 'POST'); assert.deepEqual(JSON.parse(sent.body), body);
  assert.ok(!requests.some(r => r.url.includes('/evidence')));
});

test('저장 실패·권한 실패·연결 실패를 성공으로 바꾸지 않고 같은 본문으로 재시도한다', async () => {
  const body = { type: 'PROJECT', activityGroup: null, siteId: 7, contactName: '합성 담당자', email: 'qa@example.invalid', wishPeriod: '', message: '보존할 문의', agree: true };
  for (const failure of [{ status: 500, body: { message: '합성 일시 오류' } }, { status: 403, body: { message: '합성 권한 오류' } }, new Error('synthetic offline')]) {
    next = failure;
    await assert.rejects(actionApi.inquire(body), e => e instanceof ApiError && e.status === (failure.status ?? 0));
    assert.deepEqual(JSON.parse(requests.at(-1).body), body);
  }
  next = { status: 201, body: { id: 2, ticketNo: 'SYN-2', status: 'NEW' } };
  assert.equal((await actionApi.inquire(body)).ticketNo, 'SYN-2');
  assert.deepEqual(JSON.parse(requests.at(-1).body), body);
});

test('누락·형식 오류 응답을 추천 0개나 준비 완료·문의 성공으로 처리하지 않는다', async () => {
  next = { status: 200, body: { groups: null } };
  await assert.rejects(actionApi.plan(9, 'priority'), e => e instanceof ApiError && e.message.includes('활동 후보 응답'));
  next = { status: 200, body: { framework: 'TNFD' } };
  await assert.rejects(actionApi.preparation('TNFD'), e => e instanceof ApiError && e.message.includes('공시 준비 항목 응답'));
  next = { status: 201, body: {} };
  await assert.rejects(actionApi.inquire({}), e => e instanceof ApiError && e.message.includes('접수번호'));
});
