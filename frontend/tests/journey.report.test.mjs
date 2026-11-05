// 실제 보고서 연결 판정과 SSR 렌더 검사. DOM focus·scroll 및 실제 HTTP 검사는 별도다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router';
import { createServer } from 'vite';

let server, loadReportJourney, reportEvidenceSelection, reportJourneyQuery, positiveJourneyId, ReportJourneyCard, ReportEvidenceCard, ReportExport, ReportItemAction;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  ({ loadReportJourney, reportEvidenceSelection, reportJourneyQuery, positiveJourneyId } = await server.ssrLoadModule('/src/lib/reportJourney.ts'));
  ({ ReportJourneyCard } = await server.ssrLoadModule('/src/pages/Report.tsx'));
  ({ ReportEvidenceCard } = await server.ssrLoadModule('/src/pages/ReportEvidenceList.tsx'));
  ({ ReportExport } = await server.ssrLoadModule('/src/pages/ReportExport.tsx'));
  ({ ReportItemAction } = await server.ssrLoadModule('/src/pages/ReportItemAction.tsx'));
});
after(async () => { await server?.close(); });

const sites = [{ id: 7, orgId: 10, name: '합성 사업장', orgName: '합성 기업' }, { id: 8, orgId: 20, name: '다른 기업 사업장' }];
const params = extra => new URLSearchParams({ site: '7', org: '10', assessment: '30', issue: 'water', activity: 'restore', framework: 'TNFD', ...extra });
const current = extra => ({ id: 30, createdAt: '2026-10-30T00:00:00Z', stale: false, actionSnapshotAvailable: true,
  site: { id: 7, orgId: 10, name: '합성 사업장' }, issues: [{ code: 'water', name: '물 이용', group: 'FIRST', locked: false }], ...extra });
const plan = { groups: [{ code: 'G', issueCode: 'water', activities: [{ code: 'restore', name: '합성 복원 활동' }] }] };
const api = (assessment = current(), actions = plan) => {
  const calls = [];
  return { calls, latest: async id => { calls.push(['latest', id]); return assessment; },
    plan: async (id, sort) => { calls.push(['plan', id, sort]); return actions; } };
};

test('보고서 연결은 현재 진단과 열린 이슈에 실제 연결된 활동만 반환한다', async () => {
  const source = api();
  const result = await loadReportJourney(params(), sites, 10, true, source);
  assert.deepEqual(result.context, { site: sites[0], assessmentId: 30, issueCode: 'water', issueName: '물 이용', activityCode: 'restore', activityName: '합성 복원 활동' });
  assert.deepEqual(source.calls, [['latest', 7], ['plan', 30, 'priority']]);
});

test('이슈만 전달하면 활동을 추정하지 않고 추천 API를 부르지 않는다', async () => {
  const source = api(), p = params(); p.delete('activity');
  const result = await loadReportJourney(p, sites, 10, true, source);
  assert.equal(result.context.issueCode, 'water'); assert.equal(result.context.activityCode, undefined);
  assert.deepEqual(source.calls, [['latest', 7]]);
});

test('사업장·기업·ID·공시 기준이 잘못되면 서버 요청 전 연결을 거절한다', async () => {
  for (const [p, org, allowed] of [[params({ site: '8' }), 10, true], [params({ org: '20' }), 10, true],
    [params({ org: '010' }), 10, true], [params({ site: '7.5' }), 10, true], [params({ assessment: '0' }), 10, true],
    [params({ assessment: '9007199254740992' }), 10, true], [params(), null, true], [params(), 10, false]]) {
    const source = api();
    assert.deepEqual(await loadReportJourney(p, sites, org, allowed, source), { context: null, assessment: null });
    assert.equal(source.calls.length, 0);
  }
});

test('과거·snapshot 누락·다른 최신 진단·숨긴 이슈를 현재 활동으로 사용하지 않는다', async () => {
  for (const a of [current({ stale: true }), current({ stale: undefined }), current({ actionSnapshotAvailable: false }),
    current({ id: 31 }), current({ issues: [{ code: 'water', name: '잠김', group: 'FIRST', locked: true }] }),
    current({ issues: [{ code: 'water', name: '해당 없음', group: 'NOT_RELEVANT', locked: false }] })]) {
    const source = api(a), result = await loadReportJourney(params(), sites, 10, true, source);
    assert.equal(result.context, null); assert.equal(result.assessment, a);
    assert.deepEqual(source.calls, [['latest', 7]]);
  }
});

test('다른 사업장 응답·다른 이슈의 같은 코드 활동·API 실패를 유효 연결로 바꾸지 않는다', async () => {
  assert.deepEqual(await loadReportJourney(params(), sites, 10, true, api(current({ site: { id: 8, orgId: 20 } }))), { context: null, assessment: null });
  const wrong = await loadReportJourney(params(), sites, 10, true, api(current(), { groups: [{ issueCode: 'land', activities: [{ code: 'restore', name: '남의 활동' }] }] }));
  assert.equal(wrong.context, null);
  const failing = { latest: async () => { throw new Error('합성 조회 실패'); }, plan: async () => plan };
  await assert.rejects(loadReportJourney(params(), sites, 10, true, failing), /합성 조회 실패/);
});

test('근거 선택은 같은 공시 기준·유효 단계에서만 허용하며 숫자 ID를 엄격히 읽는다', async () => {
  const p = params({ evidence: '101' });
  const { context } = await loadReportJourney(p, sites, 10, true, api());
  assert.equal(reportEvidenceSelection(p, true, context), 101);
  assert.equal(reportEvidenceSelection(p, false, context), null);
  assert.equal(reportEvidenceSelection(p, true, null), null);
  const standalone = new URLSearchParams('framework=TNFD&evidence=101');
  assert.equal(reportEvidenceSelection(standalone, true, null), 101);
  for (const value of ['0', '-1', '1.2', '1e2', '01', ' 1', '9007199254740992', '', null]) assert.equal(positiveJourneyId(value), null);
});

test('근거 ID와 목록 필터 변경은 활동 연결 조회 범위를 바꾸지 않는다', () => {
  const p = params();
  const original = reportJourneyQuery(p);
  p.set('evidence', '101'); p.set('status', 'unmet'); p.set('class', 'CORP_INPUT');
  assert.equal(reportJourneyQuery(p), original);
  for (const [key, value] of [['site', '8'], ['org', '20'], ['assessment', '31'], ['issue', 'land'], ['activity', 'avoid'], ['framework', 'GRI']]) {
    const next = new URLSearchParams(p); next.set(key, value);
    assert.notEqual(reportJourneyQuery(next), original);
  }
});

const render = (component, props) => renderToStaticMarkup(createElement(MemoryRouter, null, createElement(component, props)));
test('검증된 컨텍스트만 이름과 되돌아갈 주소로 표시하고 오류·과거 안내를 구분한다', () => {
  const context = { site: sites[0], assessmentId: 30, issueCode: 'water', issueName: '<물 이용>', activityCode: 'restore', activityName: '복원 활동' };
  const props = { loading: false, context, stale: false, onClear() {}, onRetry() {} };
  const valid = render(ReportJourneyCard, props);
  assert.ok(valid.includes('&lt;물 이용&gt;')); assert.ok(valid.includes('활동 후보'));
  assert.ok(valid.includes('assessment=30')); assert.ok(valid.includes('activity=restore'));
  const old = render(ReportJourneyCard, { ...props, context: null, stale: true });
  assert.ok(old.includes('예전 진단')); assert.ok(!old.includes('복원 활동'));
  const fail = render(ReportJourneyCard, { ...props, context: null, error: '합성 연결 실패' });
  assert.ok(fail.includes('합성 연결 실패')); assert.ok(fail.includes('선택을 풀고 보고서 보기'));
});

test('준비할 근거 카드는 실제 항목을 펼치고 강조하지만 충족 상태를 바꾸지 않는다', () => {
  const item = { id: 101, code: 'TNFD-01', name: '<합성 근거>', pillar: '전략', disclosureCode: 'S-A', disclosureName: '전략',
    leapStage: 'A', evidenceClass: 'CORP_INPUT', inputType: 'text', requiredData: '합성 계획서', status: 'unmet', evidence: null, explanation: null };
  const html = render(ReportEvidenceCard, { it: item, preparing: true });
  assert.ok(html.includes('aria-expanded="true"')); assert.ok(html.includes('준비 중인 근거'));
  assert.ok(html.includes('report-preparing')); assert.ok(html.includes('&lt;합성 근거&gt;'));
  assert.ok(html.includes('미충족')); assert.ok(html.includes('합성 계획서'));
  const plain = render(ReportEvidenceCard, { it: item });
  assert.ok(plain.includes('aria-expanded="false"')); assert.ok(!plain.includes('준비 중인 근거'));
});

test('내보내기는 보고서 요약·목록과 같은 기업 전체 범위를 표시한다', () => {
  const html = render(ReportExport, { framework: { code: 'TNFD', name: '합성 공시 기준' }, org: 10 });
  assert.ok(html.includes('기업 전체'));
  assert.ok(html.includes('내보내기 · 기업 전체'));
  assert.ok(html.includes('aria-label="합성 공시 기준 · 기업 전체 내보내기"'));
  assert.ok(html.includes('합성 공시 기준'));
  assert.ok(!html.includes('<select'));
});

const perSiteItem = { id: 103, code: 'SITE', name: '사업장 근거', rule: 'corp', siteScoped: true, evidenceClass: 'CORP_INPUT',
  inputType: 'number', status: 'unmet', evidence: null, explanation: null,
  sites: [{ siteId: 7, siteName: '사업장 A', status: 'met', evidence: { valueText: null, valueNum: 0, unit: 'ha', sourceKind: 'MANUAL', sourceLabel: '기업 입력', verification: 'POTENTIAL', updatedAt: '2026-11-05T00:00:00Z' } },
    { siteId: 8, siteName: '사업장 B', status: 'unmet', evidence: null, explanation: null }] };

test('사업장별 입력은 각 사업장 근거 블록 안에 정확한 번호의 버튼을 둔다', () => {
  const html = render(ReportEvidenceCard, { it: perSiteItem, preparing: true,
    renderSiteAction: siteId => createElement('button', { 'data-site': siteId }, `사업장 ${siteId} 입력`) });
  assert.match(html, /사업장 A[\s\S]*?data-site="7"[\s\S]*?<\/section>/);
  assert.match(html, /사업장 B[\s\S]*?data-site="8"[\s\S]*?<\/section>/);
  assert.ok(html.includes('0 ha')); assert.ok(!html.includes('<select'));
});

test('고정 사업장 버튼은 드롭다운 없이 해당 사업장의 기존 상태를 사용하고 잘못된 번호를 대체하지 않는다', () => {
  const met = render(ReportItemAction, { item: perSiteItem, scope: { org: 10, site: 7 }, onSaved() {} });
  assert.ok(met.includes('근거 고치기')); assert.ok(!met.includes('<select'));
  assert.ok(!met.includes('채우지 못한 이유 적기')); assert.ok(!met.includes('disabled=""'));
  const missing = render(ReportItemAction, { item: perSiteItem, scope: { org: 10, site: 999 }, onSaved() {} });
  assert.ok(missing.includes('disabled=""')); assert.ok(!missing.includes('근거 고치기')); assert.ok(!missing.includes('<select'));
  const fallback = render(ReportItemAction, { item: perSiteItem, scope: { org: 10 }, onSaved() {} });
  assert.ok(fallback.includes('<select'));
});
