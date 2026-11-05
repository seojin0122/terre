// 서버 대응률의 범위 전달·부분 실패와 실제 표시 컴포넌트를 검사한다. 실배포 API/브라우저 검사는 별도다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';
import { coveragePercent, isCoverageSummary, loadCoverageRows } from '../src/lib/diagnosisCoverage.ts';

const framework = (code = 'TNFD') => ({ code, name: code });
const summary = (extra = {}) => ({ framework: framework(), totalItems: 28, met: 2, explained: 2, unmet: 24,
  responseRate: 2 / 28, evidenceClass: { SECURED: 10, OBTAINABLE: 8, CORP_INPUT: 10 }, updatedAt: null, ...extra });
const row = (s = summary()) => ({ framework: s.framework, summary: s, error: null });

test('사업장과 기업 전체의 범위를 구분하고 서버 대응률을 사용한다', async () => {
  const calls = [];
  const load = async (code, scope) => { calls.push({ code, scope }); return summary({ framework: framework(code) }); };
  const site = await loadCoverageRows([framework()], { org: 12, site: 13 }, load);
  const org = await loadCoverageRows([framework()], { org: 12 }, load);
  assert.deepEqual(calls, [{ code: 'TNFD', scope: { org: 12, site: 13 } }, { code: 'TNFD', scope: { org: 12 } }]);
  assert.equal(coveragePercent(site[0].summary), 7);
  assert.equal(coveragePercent(org[0].summary), 7); // 설명 완료를 더한 14%가 아니다.
});

test('한 공시 기준의 실패는 다른 기준 결과를 지우거나 0%로 바꾸지 않는다', async () => {
  const rows = await loadCoverageRows([framework('TNFD'), framework('GRI101')], { site: 13 }, async code => {
    if (code === 'GRI101') throw new Error('조회 실패');
    return summary();
  });
  assert.equal(rows[0].summary.met, 2);
  assert.equal(rows[0].error, null);
  assert.equal(rows[1].summary, null);
  assert.equal(rows[1].error, '조회 실패');
});

test('분모0과 실제0%를 구분하고 손상·다른 공시 기준 응답을 거부한다', () => {
  const empty = summary({ totalItems: 0, met: 0, explained: 0, unmet: 0, responseRate: null });
  assert.equal(isCoverageSummary(empty, 'TNFD'), true);
  assert.equal(coveragePercent(empty), null);
  assert.equal(coveragePercent(summary({ met: 0, explained: 0, unmet: 28, responseRate: 0 })), 0);
  for (const s of [null, summary({ framework: framework('GRI101') }), summary({ met: -1 }),
    summary({ unmet: 0 }), summary({ responseRate: 3 }), summary({ responseRate: NaN }),
    summary({ totalItems: 0, met: 0, explained: 0, unmet: 0, responseRate: 0 })]) {
    assert.equal(isCoverageSummary(s, 'TNFD'), false);
  }
});

let server, CoverageRows, api;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  ({ CoverageRows } = await server.ssrLoadModule('/src/pages/DiagnosisCoverage.tsx'));
  ({ reportApi: api } = await server.ssrLoadModule('/src/lib/api.ts'));
});
after(async () => { await server?.close(); });

const render = extra => renderToStaticMarkup(createElement(CoverageRows, {
  title: '사업장 기준', rows: [row()], loading: false, onRetry() {}, ...extra,
}));

test('실제 표시 컴포넌트가 로딩·실패·빈 분모를 0%로 표시하지 않는다', () => {
  const loading = render({ loading: true });
  assert.ok(loading.includes('공시 준비 수준을 받는 중'));
  assert.ok(!loading.includes('7%'));
  const failure = render({ error: '네트워크 오류', rows: undefined });
  assert.ok(failure.includes('네트워크 오류'));
  assert.ok(!failure.includes('0%'));
  const empty = render({ rows: [row(summary({ totalItems: 0, met: 0, explained: 0, unmet: 0, responseRate: null }))] });
  assert.ok(empty.includes('대상 근거항목 없음'));
  assert.ok(empty.includes('—'));
  assert.ok(!empty.includes('0%'));
});

test('충족·설명·미충족을 따로 표시하고 부분 실패 기준에는 재시도 버튼을 보인다', () => {
  const html = render({ rows: [row(), { framework: framework('GRI101'), summary: null, error: '조회 실패' }] });
  assert.ok(html.includes('7%'));
  assert.ok(html.includes('충족 2/28'));
  assert.ok(html.includes('설명 완료 2'));
  assert.ok(html.includes('미충족 24'));
  assert.ok(html.includes('조회 실패'));
  assert.ok(html.includes('준비 수준 다시 불러오기'));
});

test('요약·근거 저장 요청은 명시한 site를 보내고 기존 기업 전체 요청에는 넣지 않는다', async () => {
  const originalFetch = globalThis.fetch;
  const paths = [];
  globalThis.fetch = async path => { paths.push(String(path)); return new Response('{}', { status: 200 }); };
  try {
    await api.summary('TNFD', { org: 12, site: 13 });
    await api.summary('TNFD', { org: 12 });
    await api.saveEvidence(42, {}, { org: 12, site: 13 });
    await api.saveExplanation(42, {}, { org: 12, site: 13 });
  } finally { globalThis.fetch = originalFetch; }
  assert.deepEqual(paths, ['/api/v1/report/summary?framework=TNFD&org=12&site=13',
    '/api/v1/report/summary?framework=TNFD&org=12', '/api/v1/report/items/42/evidence?org=12&site=13',
    '/api/v1/report/items/42/explanation?org=12&site=13']);
});
