// 실제 API 검사가 아니다. #158 화면이 쓰는 api.ts 의 screeningApi 와 개발용 mock(mockScreening.ts)을
// 현재 Java 계약(PdfAnalysisController) 모양대로 왕복한다. 파일 · 값은 모두 합성이다.
import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

let server, api, uploadApi, screeningApi, ApiError;
const storage = new Map();
const previousStorage = Object.getOwnPropertyDescriptor(globalThis, 'sessionStorage');

before(async () => {
  Object.defineProperty(globalThis, 'sessionStorage', { configurable: true, value: {
    getItem: key => storage.get(key) ?? null, setItem: (key, value) => storage.set(key, String(value)), removeItem: key => storage.delete(key),
  } });
  server = await createServer({ root: fileURLToPath(new URL('..', import.meta.url)), configFile: false, envDir: false, logLevel: 'silent',
    server: { middlewareMode: true, watch: null, hmr: false, ws: false }, appType: 'custom',
    define: { 'import.meta.env.VITE_MOCK_API': '"true"' } });
  ({ api, uploadApi, screeningApi, ApiError } = await server.ssrLoadModule('/src/lib/api.ts'));
});
after(async () => {
  await server?.close();
  if (previousStorage) Object.defineProperty(globalThis, 'sessionStorage', previousStorage); else delete globalThis.sessionStorage;
});
beforeEach(() => storage.clear());

const login = email => api.post('/auth/login', { email, password: 'synthetic-test' });
const corpUpload = async name => { await login('corp@terre.dev'); return uploadApi.upload(new File(['%PDF-synthetic'], name)); };
// mock 의 기업 입력 근거항목(합성 목록의 CORP_INPUT)
const items = async () => { await login('corp@terre.dev'); return (await api.get('/report/items?framework=TNFD')).filter(it => it.rule === 'corp'); };
const rejects = async (promise, status, code) => {
  await assert.rejects(promise, e => e instanceof ApiError && e.status === status && (code == null || e.code === code));
};

test('여러 지표로 분석을 요청하면 같은 실행을 다시 주고, 이력은 파일별 최신순이다', async () => {
  const [a, b] = await items();
  const up = await corpUpload('합성_보고서.pdf');
  const first = await screeningApi.analyze(up.id, [b.id, a.id], false);
  assert.equal(first.status, 'SUCCEEDED');
  assert.deepEqual(first.indicators.map(d => d.id), [a.id, b.id].sort((x, y) => x - y));
  assert.ok(first.candidates.every(c => c.verification === 'PREDICTED' && c.requiresInputReview));
  const again = await screeningApi.analyze(up.id, [a.id, b.id], false);
  assert.equal(again.id, first.id, '지표 순서만 바꾼 요청은 같은 실행');
  const other = await screeningApi.analyze(up.id, [a.id], false);
  const history = await screeningApi.history(up.id);
  assert.deepEqual(history.map(r => r.id), [other.id, first.id]);
  assert.equal((await screeningApi.read(first.id)).id, first.id);
});

test('지표 묶음 · 열람용 자료 · 형식 오류를 서버 계약대로 거절하거나 상태로 돌려준다', async () => {
  const [a] = await items();
  const up = await corpUpload('합성.pdf');
  await rejects(screeningApi.analyze(up.id, [], false), 400, 'INVALID_REQUEST');
  await rejects(screeningApi.analyze(up.id, [a.id, a.id], false), 400, 'INVALID_REQUEST');
  await rejects(screeningApi.analyze(up.id, [999999], false), 404, 'INDICATOR_NOT_FOUND');
  const ibat = await corpUpload('합성_IBAT_열람.pdf');
  await rejects(screeningApi.analyze(ibat.id, [a.id], false), 400, 'MATERIAL_ANALYSIS_NOT_ALLOWED');
  const docx = await corpUpload('합성.docx');
  assert.equal((await screeningApi.analyze(docx.id, [a.id], false)).status, 'UNSUPPORTED');
  for (const [name, status] of [['합성_notext.pdf', 'NO_TEXT'], ['합성_invalid.pdf', 'INVALID_FILE'], ['합성_noevidence.pdf', 'NO_EVIDENCE'], ['합성_failed.pdf', 'FAILED']]) {
    const f = await corpUpload(name);
    const res = await screeningApi.analyze(f.id, [a.id], false);
    assert.equal(res.status, status, name);
    if (status === 'NO_EVIDENCE') assert.deepEqual(res.candidates, []);
  }
});

test('부분 실패는 기본 요청에서 재조회하고, retry=true 일 때만 실패 단위를 처리하며 기존 후보 순번을 보존한다', async () => {
  const [a, b] = await items();
  const up = await corpUpload('합성_partial.pdf');
  const partial = await screeningApi.analyze(up.id, [a.id, b.id], false);
  assert.equal(partial.status, 'PARTIAL');
  assert.ok(partial.units.some(u => u.status === 'FAILED' && u.attempts === 0), '시작하지 못한 단위는 시도 0회');
  const kept = partial.candidates.map(c => [c.ordinal, c.quote]);
  assert.equal((await screeningApi.analyze(up.id, [a.id, b.id], false)).status, 'PARTIAL', '기본 요청은 재시도하지 않는다');
  const retried = await screeningApi.analyze(up.id, [a.id, b.id], true);
  assert.equal(retried.id, partial.id);
  assert.equal(retried.status, 'SUCCEEDED');
  assert.equal(retried.attempts, partial.attempts + 1);
  assert.deepEqual(retried.candidates.slice(0, kept.length).map(c => [c.ordinal, c.quote]), kept);
  assert.ok(retried.candidates.length > kept.length);
});

test('이미 처리 중인 실행은 PROCESSING 으로 돌려주고, 다시 조회하면 끝난 결과를 받는다', async () => {
  const [a] = await items();
  const up = await corpUpload('합성_processing.pdf');
  const first = await screeningApi.analyze(up.id, [a.id], false);
  assert.equal(first.status, 'PROCESSING');
  assert.equal((await screeningApi.analyze(up.id, [a.id], false)).status, 'PROCESSING');
  assert.equal((await screeningApi.read(first.id)).status, 'PROCESSING');
  assert.equal((await screeningApi.read(first.id)).status, 'SUCCEEDED');
});

test('원문 미리보기는 분석 당시 파일 그림을 주고, 원본이 바뀌면 404 UPLOAD_PAGE_NOT_FOUND', async () => {
  const [a] = await items();
  const up = await corpUpload('합성.pdf');
  const run = await screeningApi.analyze(up.id, [a.id], false);
  const blob = await screeningApi.page(run.id, 3);
  assert.ok(blob instanceof Blob && blob.size > 0);
  await rejects(screeningApi.page(run.id, 99), 404, 'UPLOAD_PAGE_NOT_FOUND');
  const changed = await corpUpload('합성_changed.pdf');
  const run2 = await screeningApi.analyze(changed.id, [a.id], false);
  await rejects(screeningApi.page(run2.id, 2), 404, 'UPLOAD_PAGE_NOT_FOUND');
});

test('범위 등록은 컨설턴트 · 관리자만, OCR 범위 순번만 받고 같은 선택은 같은 근거 · 다른 선택은 409', async () => {
  const [a] = await items();
  const up = await corpUpload('합성.pdf');
  const run = await screeningApi.analyze(up.id, [a.id], false);
  const c = run.candidates.find(x => x.visualRanges.length);
  const ocr = c.visualRanges.flatMap((r, i) => (r.status === 'OCR_MATCHED' ? [i] : []));
  const review = c.visualRanges.findIndex(r => r.status === 'REVIEW_REQUIRED');
  await rejects(screeningApi.registerRanges(run.id, c.ordinal, [ocr[0]], null), 403);
  await rejects(screeningApi.rangeEvidence(run.id, c.ordinal, null), 404, 'PDF_ANALYSIS_NOT_FOUND');
  await login('consultant@terre.dev');
  await rejects(screeningApi.registerRanges(run.id, c.ordinal, [review], null), 400, 'INVALID_REQUEST');
  await rejects(screeningApi.registerRanges(run.id, c.ordinal, [ocr[0]], 5), 400, 'INVALID_REQUEST');
  const saved = await screeningApi.registerRanges(run.id, c.ordinal, [ocr[0]], null);
  assert.equal(saved.details.ordinal, c.ordinal);
  assert.equal(saved.details.statementKind, c.statementKind);
  assert.deepEqual(saved.details.ranges, [c.visualRanges[ocr[0]]], '서버가 가진 범위를 그대로 돌려준다');
  assert.equal((await screeningApi.registerRanges(run.id, c.ordinal, [ocr[0]], null)).id, saved.id);
  await rejects(screeningApi.registerRanges(run.id, c.ordinal, ocr, null), 409, 'PDF_RANGE_ALREADY_REGISTERED');
  assert.equal((await screeningApi.rangeEvidence(run.id, c.ordinal, null)).id, saved.id);
  await login('admin@terre.dev');
  assert.equal((await screeningApi.rangeEvidence(run.id, c.ordinal, null)).id, saved.id, '관리자도 같은 등록을 조회한다');
});

test('정의 · 버전이 바뀐 결과의 범위 등록은 409 코드로 구분된다', async () => {
  const [a] = await items();
  for (const [name, code] of [['합성_defchanged.pdf', 'PDF_ANALYSIS_DEFINITION_CHANGED'], ['합성_version.pdf', 'PDF_ANALYSIS_VERSION_CHANGED']]) {
    const up = await corpUpload(name);
    const run = await screeningApi.analyze(up.id, [a.id], false);
    const c = run.candidates.find(x => x.visualRanges.some(r => r.status === 'OCR_MATCHED'));
    await login('consultant@terre.dev');
    await rejects(screeningApi.registerRanges(run.id, c.ordinal, [0], null), 409, code);
  }
});

test('범위 등록은 수치를 다시 보내지 않고 순번 · 필요한 사업장만 보낸다', async () => {
  const sent = [];
  const realPost = api.post;
  api.post = (path, body) => { sent.push({ path, body }); return Promise.resolve({}); };
  try {
    await screeningApi.registerRanges(3, 1, [0, 2], null);
    await screeningApi.registerRanges(3, 1, [0], 12);
  } finally { api.post = realPost; }
  assert.deepEqual(sent, [
    { path: '/screenings/3/candidates/1/range-evidence', body: { rangeOrdinals: [0, 2] } },
    { path: '/screenings/3/candidates/1/range-evidence', body: { siteId: 12, rangeOrdinals: [0] } },
  ]);
});
