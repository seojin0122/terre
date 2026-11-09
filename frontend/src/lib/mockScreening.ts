// [가짜 API] PDF 근거 후보 분석(#135 · #136 · #146, 화면 #158). 개발 서버의 mock 에서만 쓴다(빌드에 들어가지 않는다).
// 실제 담당: #135 · #146 백승학 · 상태: 반영(PdfAnalysisController). 응답 모양은 backend PdfAnalysisResponse 와 같다.
// 값은 모두 합성이다. 분석 결과는 브라우저 저장소에 쓰지 않고 이 모듈의 메모리에만 둔다(새로 고치면 사라진다).
//
// 파일 이름으로 상황을 고른다(대소문자 무시):
//   ibat · brf → 400 MATERIAL_ANALYSIS_NOT_ALLOWED      pdf 가 아님 → UNSUPPORTED
//   notext → NO_TEXT   invalid → INVALID_FILE   noevidence → NO_EVIDENCE   failed → FAILED(재시도하면 SUCCEEDED)
//   partial → PARTIAL(재시도하면 실패 단위만 처리해 SUCCEEDED)   processing → 202 PROCESSING(두 번째 조회부터 SUCCEEDED)
//   changed → 원문 미리보기 · 범위 등록 404 UPLOAD_PAGE_NOT_FOUND
//   defchanged → 범위 등록 409 PDF_ANALYSIS_DEFINITION_CHANGED   version → 409 PDF_ANALYSIS_VERSION_CHANGED

import type {
  Me,
  PdfAnalysis,
  PdfAnalysisDefinition,
  PdfCandidate,
  RangeEvidence,
  RawResponse,
  ReportItem,
} from './api';

export interface MockUpload { id: number; fileName: string; sizeBytes: number; orgId?: number | null; token?: string }

interface Run { analysis: PdfAnalysis; token: string; key: string; reads: number }

const runs: Run[] = [];
const ranges = new Map<string, { picked: number[]; evidence: RangeEvidence }>();
let nextRunId = 1;
let nextRangeId = 1;

const ok = (data: unknown, status = 200): RawResponse => ({ status, data });
const fail = (status: number, message: string, code?: string): RawResponse => ({ status, data: { message, code } });
const now = () => new Date().toISOString();
const has = (u: MockUpload, word: string) => u.fileName.toLowerCase().includes(word);
/** 분석 뒤 원본이 바뀐 상황(defchanged 와 구분) */
const sourceChanged = (u: MockUpload) => has(u, 'changed') && !has(u, 'defchanged');

const definition = (it: ReportItem): PdfAnalysisDefinition => ({
  id: it.id, framework: it.code.split('-')[0] ?? '', code: it.code, name: it.name,
  requirements: it.requiredData, inputType: it.inputType, siteScoped: !!it.siteScoped,
});

/** 지표 하나의 합성 후보(본문 실측 · OCR 범위 · 계획 · 이미지 관찰) */
function candidatesFor(def: PdfAnalysisDefinition): Omit<PdfCandidate, 'ordinal'>[] {
  const base = { indicatorId: def.id, verification: 'PREDICTED', requiresInputReview: true, visualEvidence: [], visualRanges: [], ocrRegions: [] };
  return [
    { ...base, page: 2, evidenceType: 'TEXT', statementKind: 'DOCUMENTED',
      quote: '2025년 상반기 방류수 BOD 측정 결과 0.050 mg/L 로 확인되었다.', valueText: '0.050 mg/L',
      period: '2025년 상반기', scope: '합성 제1사업장 방류구',
      measurements: [{ sourceQuote: 'BOD 측정 결과 0.050 mg/L', metric: 'BOD', value: '0.050', unit: 'mg/L', period: '2025년 상반기', scope: '합성 제1사업장 방류구', kind: 'ACTUAL', aggregation: null }] },
    { ...base, page: 3, evidenceType: 'OCR', statementKind: 'DOCUMENTED',
      quote: '2025년 3분기 BOD(mg/L): 1.5~3.25 / SS(mg/L): 0~12', valueText: null, period: '2025년 3분기', scope: null, measurements: [],
      visualRanges: [
        { metric: 'BOD', lowerBound: 1.5, upperBound: 3.25, unit: 'mg/L', period: '2025년 3분기', page: 3, region: [0.12, 0.3, 0.55, 0.36], status: 'OCR_MATCHED' },
        { metric: 'SS', lowerBound: 0, upperBound: 12, unit: 'mg/L', period: '2025년 3분기', page: 3, region: [0.12, 0.38, 0.55, 0.44], status: 'OCR_MATCHED' },
        { metric: 'T-N', lowerBound: 2, upperBound: 4, unit: 'mg/L', period: null, page: 3, region: null, status: 'REVIEW_REQUIRED' },
      ],
      ocrRegions: [[0.1, 0.28, 0.6, 0.46]] },
    { ...base, page: 4, evidenceType: 'TEXT', statementKind: 'PLANNED',
      quote: '2026년까지 BOD 목표 0 mg/L 달성을 위한 저감 시설 설치를 계획하고 있다.', valueText: null, period: '2026년', scope: null,
      measurements: [{ sourceQuote: 'BOD 목표 0 mg/L', metric: 'BOD 목표', value: '0', unit: 'mg/L', period: '2026년', scope: null, kind: 'TARGET', aggregation: null }] },
    { ...base, page: 5, evidenceType: 'IMAGE', statementKind: 'UNCLEAR', quote: '', valueText: null, period: null, scope: null, measurements: [],
      visualEvidence: [{ page: 5, observation: '저감 시설로 보이는 구조물 사진', transcribedText: null, previewUrl: '', verification: 'VISUAL_UNVERIFIED' }] },
  ];
}

function withOrdinals(analysisId: number, list: Omit<PdfCandidate, 'ordinal'>[], start: number): PdfCandidate[] {
  return list.map((c, i) => ({
    ...c, ordinal: start + i,
    visualEvidence: c.visualEvidence.map(v => ({ ...v, previewUrl: `/api/v1/screenings/${analysisId}/pages/${v.page}` })),
  }));
}

function newAnalysis(upload: MockUpload, defs: PdfAnalysisDefinition[]): PdfAnalysis {
  const id = nextRunId++;
  const base: PdfAnalysis = {
    id, uploadId: upload.id, status: 'SUCCEEDED', extractor: 'mock:pdf-evidence', pageCount: 6, errorCode: null, warnings: [],
    candidates: [], indicators: defs, fileSha256: `mock-${upload.token ?? upload.id}`, attempts: 1, createdAt: now(), updatedAt: now(),
    units: defs.map(d => ({ firstPage: 1, lastPage: 6, indicatorIds: [d.id], status: 'SUCCEEDED', errorCode: null, attempts: 1 })),
  };
  const all = (only: PdfAnalysisDefinition[]) => withOrdinals(id, only.flatMap(candidatesFor), 0);
  if (!upload.fileName.toLowerCase().endsWith('.pdf')) return { ...base, status: 'UNSUPPORTED', units: [], attempts: 0, pageCount: 0, errorCode: 'UNSUPPORTED' };
  if (has(upload, 'notext')) return { ...base, status: 'NO_TEXT', units: [], errorCode: 'NO_TEXT' };
  if (has(upload, 'invalid')) return { ...base, status: 'INVALID_FILE', units: [], errorCode: 'UNAPPLIED_REDACTION' };
  if (has(upload, 'noevidence')) return { ...base, status: 'NO_EVIDENCE', units: base.units.map(u => ({ ...u, status: 'NO_EVIDENCE' })) };
  if (has(upload, 'failed')) return { ...base, status: 'FAILED', errorCode: 'ANALYSIS_TIMEOUT', units: base.units.map(u => ({ ...u, status: 'FAILED', errorCode: 'ANALYSIS_TIMEOUT' })) };
  if (has(upload, 'partial')) {
    const failed = defs.length > 1 ? defs.slice(-1) : [];
    const okDefs = defs.filter(d => !failed.includes(d));
    return {
      ...base, status: 'PARTIAL', errorCode: 'UNGROUNDED_CANDIDATE', candidates: all(okDefs),
      warnings: ['일부 후보가 원문과 대조되지 않아 제외되었습니다.'],
      units: [
        ...okDefs.map(d => ({ firstPage: 1, lastPage: 6, indicatorIds: [d.id], status: 'SUCCEEDED' as const, errorCode: null, attempts: 1 })),
        ...failed.map(d => ({ firstPage: 1, lastPage: 3, indicatorIds: [d.id], status: 'FAILED' as const, errorCode: 'UNGROUNDED_CANDIDATE', attempts: 1 })),
        ...failed.map(d => ({ firstPage: 4, lastPage: 6, indicatorIds: [d.id], status: 'FAILED' as const, errorCode: 'ANALYSIS_TIMEOUT', attempts: 0 })),
      ],
    };
  }
  if (has(upload, 'processing')) return { ...base, status: 'PROCESSING', units: [], candidates: [] };
  return { ...base, candidates: all(defs) };
}

/** 재시도: 실패 단위만 다시 처리하고 기존 후보 순서 · 완료 단위는 그대로 둔다 */
function retried(a: PdfAnalysis): PdfAnalysis {
  const failedIds = new Set(a.units.filter(u => u.status === 'FAILED').flatMap(u => u.indicatorIds));
  const redo = a.indicators.filter(d => failedIds.has(d.id) && !a.candidates.some(c => c.indicatorId === d.id));
  const added = withOrdinals(a.id, redo.flatMap(candidatesFor), a.candidates.length);
  const done = a.units.filter(u => u.status !== 'FAILED');
  const redone = a.indicators.filter(d => failedIds.has(d.id))
    .map(d => ({ firstPage: 1, lastPage: 6, indicatorIds: [d.id], status: 'SUCCEEDED' as const, errorCode: null, attempts: 2 }));
  return { ...a, status: 'SUCCEEDED', errorCode: null, warnings: [], attempts: a.attempts + 1, updatedAt: now(),
    candidates: [...a.candidates, ...added], units: [...done, ...redone] };
}

/** 쪽 그림 대신 합성 SVG. 실제 원문이 아니다 */
function pageBlob(page: number): Blob {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="600" height="800" viewBox="0 0 600 800"><rect width="600" height="800" fill="#fff"/><text x="40" y="60" font-size="28" fill="#333">합성 PDF ${page}쪽</text><rect x="72" y="240" width="258" height="48" fill="none" stroke="#999"/><text x="80" y="270" font-size="18" fill="#333">BOD 1.5~3.25 mg/L</text><text x="80" y="335" font-size="18" fill="#333">SS 0~12 mg/L</text></svg>`;
  return new Blob([svg], { type: 'image/svg+xml' });
}

/**
 * 분석 주소면 응답, 아니면 null. uploads 는 mock 에 올린 파일, indicator 는 활성 근거항목 찾기.
 */
export function mockScreeningRoute(method: string, pathname: string, params: URLSearchParams, body: unknown, me: Me, ctx: {
  upload: (id: number) => MockUpload | null;
  indicator: (id: number) => ReportItem | null;
}): RawResponse | null {
  const visibleUpload = (id: number) => {
    const u = ctx.upload(id);
    if (!u) return null;
    if (me.role === 'CORP' && (me.org?.id == null || u.orgId !== me.org.id)) return null;
    return u;
  };
  const visibleRun = (id: number) => {
    const run = runs.find(r => r.analysis.id === id);
    if (!run) return null;
    const u = visibleUpload(run.analysis.uploadId);
    return u && u.token === run.token ? { run, upload: u } : null;
  };

  // POST /uploads/{id}/screenings { indicatorIds, retry }
  // GET  /uploads/{id}/screenings → 그 파일의 실행 최신순
  const onUpload = pathname.match(/^\/uploads\/(\d+)\/screenings$/);
  if (onUpload) {
    const upload = visibleUpload(Number(onUpload[1]));
    if (!upload) return fail(404, '파일을 찾을 수 없습니다.', 'UPLOAD_NOT_FOUND');
    const mine = runs.filter(r => r.token === upload.token && r.analysis.uploadId === upload.id);
    if (method === 'GET') return ok(mine.map(r => r.analysis).reverse());
    if (method !== 'POST') return fail(405, '지원하지 않는 요청입니다.');
    if (has(upload, 'ibat') || has(upload, 'brf')) return fail(400, '이 자료는 원본 열람용이며 문서 분석 대상이 아닙니다.', 'MATERIAL_ANALYSIS_NOT_ALLOWED');
    const { indicatorIds, retry } = (body ?? {}) as { indicatorIds?: unknown; retry?: unknown };
    if (!Array.isArray(indicatorIds) || indicatorIds.length === 0 || indicatorIds.length > 100
      || indicatorIds.some(id => !Number.isSafeInteger(id) || id <= 0) || new Set(indicatorIds).size !== indicatorIds.length) {
      return fail(400, '중복 없는 활성 근거항목을 1~100개 골라 주세요.', 'INVALID_REQUEST');
    }
    const items = (indicatorIds as number[]).map(ctx.indicator);
    if (items.some(it => !it)) return fail(404, '찾는 근거항목이 없습니다.', 'INDICATOR_NOT_FOUND');
    const defs = (items as ReportItem[]).map(definition).sort((a, b) => a.id - b.id);
    const key = defs.map(d => d.id).join(',');
    const existing = mine.find(r => r.key === key);
    if (existing) {
      if (retry === true && (existing.analysis.status === 'PARTIAL' || existing.analysis.status === 'FAILED')) existing.analysis = retried(existing.analysis);
      return ok(existing.analysis, existing.analysis.status === 'PROCESSING' ? 202 : 200);
    }
    const run: Run = { analysis: newAnalysis(upload, defs), token: upload.token ?? '', key, reads: 0 };
    runs.push(run);
    return ok(run.analysis, run.analysis.status === 'PROCESSING' ? 202 : 200);
  }

  // GET /screenings/{id}
  const read = method === 'GET' ? pathname.match(/^\/screenings\/(\d+)$/) : null;
  if (read) {
    const found = visibleRun(Number(read[1]));
    if (!found) return fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    found.run.reads += 1;
    const a = found.run.analysis;
    if (a.status === 'PROCESSING' && found.run.reads >= 2) {
      found.run.analysis = { ...a, status: 'SUCCEEDED', updatedAt: now(),
        candidates: withOrdinals(a.id, a.indicators.flatMap(candidatesFor), 0),
        units: a.indicators.map(d => ({ firstPage: 1, lastPage: 6, indicatorIds: [d.id], status: 'SUCCEEDED', errorCode: null, attempts: 1 })) };
    }
    return ok(found.run.analysis);
  }

  // GET /screenings/{id}/pages/{page} → 그림(Blob)
  const page = method === 'GET' ? pathname.match(/^\/screenings\/(\d+)\/pages\/(\d+)$/) : null;
  if (page) {
    const found = visibleRun(Number(page[1]));
    if (!found) return fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    const n = Number(page[2]);
    if (n < 1 || n > 500) return fail(400, 'PDF 페이지는 1~500 사이로 골라 주세요.', 'INVALID_REQUEST');
    if (sourceChanged(found.upload) || n > found.run.analysis.pageCount) return fail(404, 'PDF 페이지를 찾을 수 없습니다.', 'UPLOAD_PAGE_NOT_FOUND');
    return ok(pageBlob(n));
  }

  // GET · POST /screenings/{id}/candidates/{ordinal}/range-evidence
  const range = pathname.match(/^\/screenings\/(\d+)\/candidates\/(\d+)\/range-evidence$/);
  if (range) {
    const found = visibleRun(Number(range[1]));
    if (!found) return fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    const { run, upload } = found;
    const ordinal = Number(range[2]);
    const c = run.analysis.candidates[ordinal];
    if (!c) return fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    if (method === 'GET') {
      const siteId = params.get('siteId') ? Number(params.get('siteId')) : null;
      const saved = ranges.get(`${run.analysis.id}:${ordinal}:${siteId ?? ''}`);
      return saved ? ok(saved.evidence) : fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    }
    if (method !== 'POST') return fail(405, '지원하지 않는 요청입니다.');
    if (me.role !== 'CONSULTANT' && me.role !== 'ADMIN') return fail(403, '컨설턴트와 관리자만 원문을 검토해 범위를 등록할 수 있습니다.', 'FORBIDDEN');
    if (run.analysis.status !== 'SUCCEEDED' && run.analysis.status !== 'PARTIAL') return fail(404, '분석 결과를 찾을 수 없습니다.', 'PDF_ANALYSIS_NOT_FOUND');
    if (sourceChanged(upload)) return fail(404, 'PDF 페이지를 찾을 수 없습니다.', 'UPLOAD_PAGE_NOT_FOUND');
    if (has(upload, 'defchanged')) return fail(409, '공시 지표 정의가 바뀌었습니다. 현재 정의로 다시 분석한 뒤 등록해 주세요.', 'PDF_ANALYSIS_DEFINITION_CHANGED');
    if (has(upload, 'version')) return fail(409, '분석기 버전이 바뀌었습니다. 현재 버전으로 다시 분석한 뒤 등록해 주세요.', 'PDF_ANALYSIS_VERSION_CHANGED');
    const { siteId = null, rangeOrdinals } = (body ?? {}) as { siteId?: number | null; rangeOrdinals?: unknown };
    const def = run.analysis.indicators.find(d => d.id === c.indicatorId);
    if (!def || def.siteScoped !== (siteId != null)) return fail(400, '기업 입력 지표와 해당 사업장 범위를 확인해 주세요.', 'INVALID_REQUEST');
    if (!Array.isArray(rangeOrdinals) || rangeOrdinals.length === 0 || rangeOrdinals.length > 50
      || new Set(rangeOrdinals).size !== rangeOrdinals.length || rangeOrdinals.some(i => !Number.isInteger(i) || i < 0 || i >= c.visualRanges.length)) {
      return fail(400, '원문과 대조한 측정 범위를 중복 없이 골라 주세요.', 'INVALID_REQUEST');
    }
    if ((rangeOrdinals as number[]).some(i => c.visualRanges[i].status !== 'OCR_MATCHED')) {
      return fail(400, 'OCR에서 대조된 측정 범위만 공시 근거로 등록할 수 있습니다.', 'INVALID_REQUEST');
    }
    const key = `${run.analysis.id}:${ordinal}:${siteId ?? ''}`;
    const picked = [...(rangeOrdinals as number[])].sort((a, b) => a - b);
    const saved = ranges.get(key);
    if (saved) {
      return saved.picked.join(',') === picked.join(',') ? ok(saved.evidence)
        : fail(409, '이 후보에서 이미 다른 범위를 공시 근거로 등록했습니다.', 'PDF_RANGE_ALREADY_REGISTERED');
    }
    const chosen = picked.map(i => c.visualRanges[i]);
    const evidence: RangeEvidence = {
      id: nextRangeId++, uploadId: upload.id, indicatorId: c.indicatorId, siteId, reviewedAt: now(),
      valueText: chosen.map(r => `${r.metric} ${r.lowerBound}~${r.upperBound} ${r.unit ?? ''}`.trim()).join('; '),
      details: { analysisId: run.analysis.id, ordinal, reviewedBy: me.id, ranges: chosen, statementKind: c.statementKind, quote: c.quote, period: c.period, scope: c.scope },
    };
    ranges.set(key, { picked, evidence });
    return ok(evidence);
  }
  return null;
}
