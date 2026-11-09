// PDF 근거 후보 분석(#158) 화면 규칙(src/lib/pdfAnalysis.ts). 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, R, ApiError;
before(async () => {
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom' });
  R = await server.ssrLoadModule('/src/lib/pdfAnalysis.ts');
  ({ ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});
after(async () => { await server?.close(); });

const candidate = (patch = {}) => ({
  ordinal: 0, indicatorId: 1, page: 2, quote: '방류수 BOD 0.050 mg/L', valueText: '0.050 mg/L', statementKind: 'DOCUMENTED',
  period: '2025년', scope: null, measurements: [{ sourceQuote: 'BOD 0.050 mg/L', metric: 'BOD', value: '0.050', unit: 'mg/L', period: null, scope: null, kind: 'ACTUAL', aggregation: null }],
  verification: 'PREDICTED', requiresInputReview: true, evidenceType: 'TEXT', visualEvidence: [], visualRanges: [], ocrRegions: [], ...patch,
});
const range = (status, patch = {}) => ({ metric: 'BOD', lowerBound: 1.5, upperBound: 3.25, unit: 'mg/L', period: '2025년', page: 3, region: [0.1, 0.1, 0.5, 0.2], status, ...patch });
const run = (id, ids) => ({ id, indicators: ids.map(i => ({ id: i, code: `C${i}`, name: '', framework: 'T', requirements: null, inputType: 'text', siteScoped: false })) });

test('8개 실행 상태를 서로 다른 말로 구분하고, 후보 없음과 실패 · 일부와 전체 성공을 섞지 않는다', () => {
  const statuses = ['PROCESSING', 'SUCCEEDED', 'PARTIAL', 'NO_EVIDENCE', 'NO_TEXT', 'UNSUPPORTED', 'INVALID_FILE', 'FAILED'];
  const labels = statuses.map(s => R.ANALYSIS_STATUS[s].label);
  assert.equal(new Set(labels).size, 8);
  assert.notEqual(R.ANALYSIS_STATUS.NO_EVIDENCE.tone, R.ANALYSIS_STATUS.FAILED.tone);
  assert.notEqual(R.ANALYSIS_STATUS.PARTIAL.tone, R.ANALYSIS_STATUS.SUCCEEDED.tone);
  assert.match(R.ANALYSIS_STATUS.NO_EVIDENCE.desc, /실패가 아닙니다/);
  assert.match(R.ANALYSIS_STATUS.PROCESSING.desc, /취소되지 않습니다/);
  assert.deepEqual(statuses.filter(R.canRetry), ['PARTIAL', 'FAILED']);
  assert.deepEqual(statuses.filter(R.canRegisterIn), ['SUCCEEDED', 'PARTIAL']);
  assert.deepEqual(statuses.filter(s => !R.isSettled(s)), ['PROCESSING']);
});

test('지표 선택은 1~100개 · 중복 없음이고, 같은 묶음은 순서와 상관없이 이력에서 찾는다', () => {
  assert.ok(R.indicatorSelectionProblem([]));
  assert.ok(R.indicatorSelectionProblem(Array.from({ length: 101 }, (_, i) => i + 1)));
  assert.equal(R.indicatorSelectionProblem(Array.from({ length: 100 }, (_, i) => i + 1)), null);
  assert.ok(R.indicatorSelectionProblem([3, 3]));
  assert.equal(R.sameIndicatorSet([1, 2], [2, 1]), true);
  assert.equal(R.sameIndicatorSet([1, 1], [1, 2]), false);
  const history = [run(9, [1, 2, 3]), run(8, [2, 1]), run(7, [1, 2])];
  assert.equal(R.findRun(history, [1, 2]).id, 8, '최신순 이력의 첫 일치');
  assert.equal(R.findRun(history, [4]), null);
});

test('측정값은 원문 문자열을 그대로 쓰고 0 과 null 을 구분한다', () => {
  assert.equal(R.measurementValue({ value: '0.050', unit: 'mg/L' }), '0.050 mg/L');
  assert.equal(R.measurementValue({ value: '0', unit: null }), '0');
  assert.equal(R.measurementValue({ value: null, unit: 'mg/L' }), '값 없음');
  assert.equal(R.measurementValue({ value: '1,234.500', unit: 't' }), '1,234.500 t');
  assert.equal(R.rangeText({ lowerBound: 0, upperBound: '12.50', unit: 'mg/L' }), '0 ~ 12.50 mg/L');
  assert.equal(R.rangeText({ lowerBound: null, upperBound: 3, unit: null }), '? ~ 3');
});

test('범위 등록은 OCR 위치가 대조된 범위만 · 1~50개 · 중복 없이 고른다', () => {
  const c = candidate({ visualRanges: [range('OCR_MATCHED'), range('REVIEW_REQUIRED', { region: null }), range('OCR_MATCHED')] });
  assert.deepEqual(R.selectableRanges(c), [0, 2]);
  assert.equal(R.rangeSelectionProblem(c, [0, 2]), null);
  assert.ok(R.rangeSelectionProblem(c, []));
  assert.match(R.rangeSelectionProblem(c, [1]), /OCR/);
  assert.ok(R.rangeSelectionProblem(c, [0, 0]));
  const many = candidate({ visualRanges: Array.from({ length: 51 }, () => range('OCR_MATCHED')) });
  assert.match(R.rangeSelectionProblem(many, Array.from({ length: 51 }, (_, i) => i)), /50/);
  assert.deepEqual(R.rangeSite(false, 5), { siteId: null }, '기업 공통 지표는 사업장을 보내지 않는다');
  assert.deepEqual(R.rangeSite(true, 5), { siteId: 5 });
  assert.ok('problem' in R.rangeSite(true, null));
});

test('역할별 권한: 범위 등록은 컨설턴트 · 관리자, 근거 입력 가져오기는 기업 담당자 · 관리자', () => {
  assert.deepEqual(R.analysisPermissions('CORP'), { analyze: true, registerRange: false, useForInput: true });
  assert.deepEqual(R.analysisPermissions('CONSULTANT'), { analyze: true, registerRange: true, useForInput: false });
  assert.deepEqual(R.analysisPermissions('ADMIN'), { analyze: true, registerRange: true, useForInput: true });
  assert.deepEqual(R.analysisPermissions(undefined), { analyze: false, registerRange: false, useForInput: false });
});

test('근거 입력 초안: 글은 값 또는 원문, 숫자는 단일 원문 값만 · 이미지 관찰 · 범위 · 여러 값은 넣지 않는다', () => {
  assert.deepEqual(R.evidenceDraft(candidate(), 'text'), { kind: 'text', text: '0.050 mg/L', source: 'PDF 2쪽 원문: “방류수 BOD 0.050 mg/L”' });
  assert.equal(R.evidenceDraft(candidate({ valueText: null }), 'text').text, '방류수 BOD 0.050 mg/L');
  assert.deepEqual(R.evidenceDraft(candidate(), 'number'), { kind: 'number', number: '0.050', unit: 'mg/L', source: 'PDF 2쪽 원문: “방류수 BOD 0.050 mg/L”' });
  const comma = candidate({ measurements: [{ ...candidate().measurements[0], value: '1,234.50', unit: 't' }] });
  assert.equal(R.evidenceDraft(comma, 'number').number, '1234.50', '자릿수 쉼표만 빼고 소수 자리는 그대로');
  assert.equal(R.evidenceDraft(candidate({ measurements: [] }), 'number'), null);
  assert.equal(R.evidenceDraft(candidate({ measurements: [candidate().measurements[0], candidate().measurements[0]] }), 'number'), null);
  assert.equal(R.evidenceDraft(candidate({ measurements: [{ ...candidate().measurements[0], value: '1~3' }] }), 'number'), null);
  assert.equal(R.evidenceDraft(candidate({ measurements: [{ ...candidate().measurements[0], value: null }] }), 'number'), null);
  assert.equal(R.evidenceDraft(candidate({ evidenceType: 'IMAGE', quote: '' }), 'text'), null);
});

test('계획 · 부정 · 미측정 · 목표값 후보는 주의 문구를 붙이고 실측 기록에는 붙이지 않는다', () => {
  assert.equal(R.draftCaution(candidate()), null);
  assert.match(R.draftCaution(candidate({ statementKind: 'PLANNED' })), /계획/);
  assert.match(R.draftCaution(candidate({ statementKind: 'NOT_MEASURED' })), /측정하지 않음/);
  assert.match(R.draftCaution(candidate({ measurements: [{ ...candidate().measurements[0], kind: 'TARGET' }] })), /목표값/);
});

test('서버 오류 코드를 구분해 안내하고, 응답이 끊긴 분석은 이력 복구 대상으로 본다', () => {
  const err = (status, code) => new ApiError(status, '서버 문구', code);
  assert.match(R.analysisErrorMessage(err(400, 'MATERIAL_ANALYSIS_NOT_ALLOWED'), 'analyze'), /열람용/);
  assert.match(R.analysisErrorMessage(err(409, 'PDF_ANALYSIS_DEFINITION_CHANGED'), 'range'), /정의/);
  assert.match(R.analysisErrorMessage(err(409, 'PDF_ANALYSIS_VERSION_CHANGED'), 'range'), /버전/);
  assert.match(R.analysisErrorMessage(err(409, 'PDF_RANGE_ALREADY_REGISTERED'), 'range'), /이미 다른 범위/);
  assert.match(R.analysisErrorMessage(err(404, 'UPLOAD_PAGE_NOT_FOUND'), 'page'), /원본이 바뀌었거나/);
  assert.match(R.analysisErrorMessage(err(403, 'FORBIDDEN'), 'range'), /권한/);
  assert.match(R.analysisErrorMessage(err(409, 'OTHER'), 'range'), /겹쳤/);
  assert.match(R.analysisErrorMessage(err(0), 'analyze'), /이력을 다시 확인/);
  assert.equal(R.mayStillRun(err(0)), true);
  assert.equal(R.mayStillRun(err(504)), true);
  assert.equal(R.mayStillRun(err(400, 'INVALID_REQUEST')), false);
  assert.equal(R.isNotRegistered(err(404, 'PDF_ANALYSIS_NOT_FOUND')), true);
  assert.equal(R.isNotRegistered(err(404, 'UPLOAD_PAGE_NOT_FOUND')), false);
});

test('순번표는 마지막 요청만 현재로 보고, OCR 영역은 0~1 범위의 올바른 사각형만 그린다', () => {
  const gate = R.createGate();
  const first = gate.next(); const second = gate.next();
  assert.equal(gate.isCurrent(first), false); assert.equal(gate.isCurrent(second), true);
  assert.deepEqual(R.regionStyle([0.1, 0.2, 0.6, 0.5]), { left: '10%', top: '20%', width: '50%', height: '30%' });
  for (const bad of [null, [0, 0, 0, 0], [0.5, 0.1, 0.2, 0.3], [0, 0, 1.2, 1], [0, 0, 1]]) assert.equal(R.regionStyle(bad), null);
});

test('분석 대상 지표는 기업 입력 항목만이며, 이력의 분석 당시 지표를 겹치지 않게 더한다', () => {
  const items = [{ id: 1, code: 'A', name: '가', rule: 'corp', inputType: 'text' }, { id: 2, code: 'B', name: '나', rule: 'map', inputType: 'map' },
    { id: 3, code: 'C', name: '다', inputType: 'number', siteScoped: true }];
  assert.deepEqual(R.analysisChoices(items).map(d => d.id), [1, 3]);
  assert.deepEqual(R.mergeChoices([{ id: 1, code: 'A', name: '가' }], [run(5, [1, 9])]).map(d => d.id), [1, 9]);
  const item = { id: 1, evidence: { uploadId: 7, fileName: '보고서.PDF' }, sites: [{ siteId: 4, evidence: { uploadId: 8, fileName: 'a.xlsx' } }] };
  assert.deepEqual(R.pdfEvidenceOf(item), { uploadId: 7, fileName: '보고서.PDF' });
  assert.equal(R.pdfEvidenceOf(item, 4), null, 'PDF 가 아니면 분석 진입을 보이지 않는다');
});
