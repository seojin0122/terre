// #158 분석 결과 표시(AnalysisSummary · CandidateCard)를 실제 JSX 로 그려 확인한다. 브라우저 확인을 대체하지 않는다. 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

let server, AnalysisSummary, CandidateCard;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false,
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom', logLevel: 'silent' });
  ({ AnalysisSummary, CandidateCard } = await server.ssrLoadModule('/src/pages/PdfAnalysisPanel.tsx'));
});
after(async () => { await server?.close(); });

const def = { id: 1, framework: 'TNFD', code: 'TNFD-01', name: '합성 방류수 관리', requirements: null, inputType: 'number', siteScoped: false };
const analysis = (patch = {}) => ({
  id: 7, uploadId: 3, status: 'PARTIAL', extractor: 'mock:v', pageCount: 12, errorCode: 'UNGROUNDED_CANDIDATE', warnings: ['합성 경고'],
  candidates: [], indicators: [def, { ...def, id: 2, code: 'TNFD-02' }], fileSha256: 'x', attempts: 2, createdAt: '', updatedAt: '',
  units: [
    { firstPage: 1, lastPage: 10, indicatorIds: [1], status: 'SUCCEEDED', errorCode: null, attempts: 1 },
    { firstPage: 11, lastPage: 12, indicatorIds: [2], status: 'FAILED', errorCode: 'ANALYSIS_TIMEOUT', attempts: 0 },
  ], ...patch,
});
const m = (patch = {}) => ({ sourceQuote: null, metric: 'BOD', value: '0.050', unit: 'mg/L', period: '2025년', scope: null, kind: 'ACTUAL', aggregation: null, ...patch });
const candidate = (patch = {}) => ({
  ordinal: 4, indicatorId: 1, page: 2, quote: 'BOD 0.050 mg/L 측정', valueText: null, statementKind: 'DOCUMENTED', period: null, scope: '합성 방류구',
  measurements: [m()], verification: 'PREDICTED', requiresInputReview: true, evidenceType: 'TEXT', visualEvidence: [], visualRanges: [], ocrRegions: [], ...patch,
});
const summary = (a, extra = {}) => renderToStaticMarkup(createElement(AnalysisSummary, { analysis: a, onRetry: () => {}, onRecheck: () => {}, ...extra }));
const card = (c, extra = {}) => renderToStaticMarkup(createElement(CandidateCard, { candidate: c, def, ...extra }));

test('처리 단위의 쪽 범위 · 지표 · 상태 · 오류 · 시도 횟수를 그대로 보이고 진행률을 만들지 않는다', () => {
  const html = summary(analysis());
  for (const text of ['일부만 처리됨', '1~10쪽', '11~12쪽', 'TNFD-01', 'TNFD-02', 'ANALYSIS_TIMEOUT', '0회', '1회', '합성 경고', '시도 2회', '원본 12쪽', '실패 1개'])
    assert.ok(html.includes(text), text);
  assert.ok(!/\d+\s*%/.test(html), '추정 진행률 없음');
  assert.ok(html.includes('실패 · 미처리 단위만 다시 분석'));
});

test('재시도 버튼은 PARTIAL · FAILED 에만, 상태 다시 확인은 PROCESSING 에만 보이고 요청 중에는 막는다', () => {
  for (const status of ['SUCCEEDED', 'NO_EVIDENCE', 'NO_TEXT', 'UNSUPPORTED', 'INVALID_FILE', 'PROCESSING'])
    assert.ok(!summary(analysis({ status })).includes('다시 분석'), status);
  assert.ok(summary(analysis({ status: 'FAILED' })).includes('다시 분석'));
  assert.ok(summary(analysis({ status: 'PROCESSING' })).includes('상태 다시 확인'));
  assert.ok(summary(analysis(), { disabled: true }).includes('disabled=""'));
  assert.ok(summary(analysis({ status: 'NO_EVIDENCE', units: [] })).includes('실패가 아닙니다'));
});

test('후보는 AI 예측으로 표시하고 원문 값 · 0 · null · 목표값 · 계획을 실적처럼 꾸미지 않는다', () => {
  const html = card(candidate({ statementKind: 'PLANNED', measurements: [m(), m({ value: '0', kind: 'TARGET' }), m({ value: null, kind: 'NOT_MEASURED' })] }));
  for (const text of ['AI 예측 · 검토 필요', '0.050 mg/L', '0 mg/L', '값 없음', '목표값', '미측정', '계획(아직 실행 전)', '합성 방류구', '원문에서 확인 안 됨'])
    assert.ok(html.includes(text), text);
  assert.ok(!html.includes('검증 완료'));
});

test('이미지 관찰은 미검증으로, 범위는 OCR 대조 여부를 구분해 보인다', () => {
  const html = card(candidate({ evidenceType: 'IMAGE', quote: '', measurements: [], statementKind: 'UNCLEAR',
    visualEvidence: [{ page: 5, observation: '합성 시설 사진', transcribedText: null, previewUrl: '', verification: 'VISUAL_UNVERIFIED' }],
    visualRanges: [
      { metric: 'BOD', lowerBound: 1.5, upperBound: 3.25, unit: 'mg/L', period: '2025년 3분기', page: 3, region: [0.1, 0.1, 0.4, 0.2], status: 'OCR_MATCHED' },
      { metric: 'SS', lowerBound: 0, upperBound: 12, unit: 'mg/L', period: null, page: 3, region: null, status: 'REVIEW_REQUIRED' },
    ] }));
  for (const text of ['이미지 관찰(미검증)', '이미지 관찰 · 미검증', '원문 인용 없음', 'OCR 위치 대조됨', '검토 필요(등록 불가)', '1.5 ~ 3.25 mg/L', '0 ~ 12 mg/L', '기간 확인 안 됨'])
    assert.ok(html.includes(text), text);
});

test('근거 입력에 사용은 근거 입력 창에서 연 경우의 단일 값 후보에만 보인다', () => {
  assert.ok(!card(candidate()).includes('근거 입력에 사용'), '컨설턴트 · 관리자 검토 창에는 없다');
  assert.ok(card(candidate(), { draftFor: 'number', onUse: () => {} }).includes('근거 입력에 사용'));
  const many = card(candidate({ measurements: [m(), m()] }), { draftFor: 'number', onUse: () => {} });
  assert.ok(!many.includes('근거 입력에 사용') && many.includes('직접 입력해 주세요'));
  assert.ok(!card(candidate({ evidenceType: 'IMAGE', quote: '' }), { draftFor: 'text', onUse: () => {} }).includes('근거 입력에 사용'));
});
