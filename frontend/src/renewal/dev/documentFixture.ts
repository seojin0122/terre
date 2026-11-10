// 문서 근거 분석 합성 자료: 분석 서버를 연결하기 전에 화면 흐름을 확인한다(VITE_DOCUMENT_ANALYSIS=fixture 일 때만 불러온다).
// 문서는 가상 기업의 합성 PDF(synthetic-report.pdf)이고, 인용 · 수치는 그 PDF 에 있는 그대로다. 응답 모양은 팀 서버의 PdfAnalysisResponse 와 같다.
// 처음 분석은 일부 단위가 실패한 PARTIAL 로 끝나고, 다시 분석하면 실패한 단위의 후보가 뒤에 붙는다(기존 후보 순번은 그대로).

import { api, ApiError } from '../lib/api';
import type { AnalysisCandidate, AnalysisIndicator, AnalysisMeasurement, DocumentAnalysis, DocumentAnalysisClient, StatementKind } from '../lib/documentAnalysis';
import page1 from './documentFixture/page-1.png';
import page2 from './documentFixture/page-2.png';
import page3 from './documentFixture/page-3.png';
import pdfUrl from './documentFixture/synthetic-report.pdf?url';

const PAGES = [page1, page2, page3];
export const FIXTURE_FILE_NAME = '가람소재_자연환경_운영현황_합성자료.pdf';
const EXTRACTOR = 'fixture:synthetic-report';
const KEY = 'terre.documentFixture';

/** 합성 PDF 를 파일로 돌려준다(실제 업로드 경로로 올려 근거에 첨부할 수 있게) */
export async function fixturePdf(): Promise<File> {
  const blob = await (await fetch(pdfUrl)).blob();
  return new File([blob], FIXTURE_FILE_NAME, { type: 'application/pdf' });
}

const NOT_SYNTHETIC = '합성 자료 화면에서는 합성 문서만 분석합니다. 이 파일에는 분석 결과를 보여 줄 수 없습니다.';
const sameBytes = (a: ArrayBuffer, b: ArrayBuffer) => {
  if (a.byteLength !== b.byteLength) return false;
  const x = new Uint8Array(a), y = new Uint8Array(b);
  return x.every((v, i) => v === y[i]);
};
/** 올라간 파일이 합성 PDF 와 내용까지 같은지 본다. 이름은 믿지 않는다. 다른 파일에 합성 원문을 붙이지 않기 위해서다 */
async function rejectReason(uploadId: number): Promise<string | null> {
  const [stored, synthetic] = await Promise.all([api.fileBytes(`/uploads/${uploadId}/file`), fetch(pdfUrl).then(r => r.arrayBuffer())]);
  return sameBytes(stored, synthetic) ? null : NOT_SYNTHETIC;
}

/** 팀 서버처럼 항목 정의가 같으면 같은 실행, 다르면 새 실행이다 */
const identity = (definitions: AnalysisIndicator[]) => definitions.map(d => [d.id, d.framework, d.code, d.name, d.requirements, d.inputType, d.siteScoped].join('|')).sort().join('\n');

const measure = (metric: string, value: string, unit: string, kind: AnalysisMeasurement['kind'], sourceQuote: string, period: string | null, scope: string | null, aggregation: string | null = null): AnalysisMeasurement =>
  ({ sourceQuote, metric, value, unit, period, scope, kind, aggregation });

interface Seed {
  pattern: RegExp; page: number; quote: string; statementKind: StatementKind; period: string | null; scope: string | null;
  measurements?: AnalysisMeasurement[]; evidenceType?: AnalysisCandidate['evidenceType']; ocrRegions?: number[][];
}
const PERIOD = '2026년 1~9월', PLANT = '청명 제조사업장 한정';
const WATER_LINE = '2026년 1~9월 청명 제조사업장의 용수 사용량은 82,000 m³이며, 폐수 배출량은 65,600 m³다.';

/** 처음 분석에서 찾는 후보 */
const FIRST: Seed[] = [
  { pattern: /GovernanceA/, page: 1, quote: '이사회는 분기마다 자연 관련 의존·영향·리스크·기회에 관한 보고를 받고, 용수 의존과 방류수 관리 안건 및 대응 예산을 심의한다.', statementKind: 'DOCUMENTED', period: null, scope: '가람소재 기업 공통' },
  { pattern: /GovernanceB/, page: 1, quote: '대표이사는 자연 관련 리스크 관리의 최종 책임자이며, ESG운영팀은 자료 취합과 목표 점검을, 사업장 환경관리팀은 용수·폐수 기록 관리와 이상 보고를 담당한다.', statementKind: 'DOCUMENTED', period: null, scope: '가람소재 기업 공통' },
  { pattern: /GovernanceC/, page: 2, quote: '지역주민 간담회는 2027년 개최를 검토 중이다. 이번 보고 기간의 개최 실적은 없으며, 별도의 이해관계자 참여 정책도 아직 제정하지 않았다.', statementKind: 'NEGATIVE', period: null, scope: '가람소재 기업 공통' },
  { pattern: /MTC-1/, page: 2, quote: '청명 제조사업장은 2025년 연간 용수 사용량 120,000 m³를 기준으로, 2026년 연간 사용량을 111,600 m³ 이하로 줄이는 것을 목표로 한다. 목표 감축률은 7%다.', statementKind: 'DOCUMENTED', period: '2026년', scope: PLANT,
    measurements: [measure('연간 용수 사용량(기준)', '120,000', 'm³', 'BASELINE', '2025년 연간 용수 사용량 120,000 m³', '2025년', PLANT), measure('연간 용수 사용량(목표)', '111,600', 'm³', 'TARGET', '2026년 연간 사용량을 111,600 m³ 이하', '2026년', PLANT)] },
  { pattern: /MTB-3/, page: 3, quote: WATER_LINE, statementKind: 'DOCUMENTED', period: PERIOD, scope: PLANT,
    measurements: [measure('용수 사용량', '82,000', 'm³', 'ACTUAL', WATER_LINE, PERIOD, PLANT, '계량 기록 합계'), measure('폐수 배출량', '65,600', 'm³', 'ACTUAL', WATER_LINE, PERIOD, PLANT, '방류 계량 기록 합계')] },
  { pattern: /C1\.0-1/, page: 2, quote: '2027년 3,000 m² 규모의 수변 녹지 조성안을 검토하고 있다.', statementKind: 'PLANNED', period: '2027년', scope: null,
    measurements: [measure('수변 녹지 조성 면적', '3,000', 'm²', 'PLANNED', '2027년 3,000 m² 규모의 수변 녹지 조성안', '2027년', null)] },
];
/** 다시 분석해야 찾는 후보(처음에는 문자 인식 서버가 사용 중이었던 단위) */
const RETRY: Seed[] = [
  { pattern: /C2\.1-1/, page: 3, quote: '폐수 배출량 65,600 m³ 보고 기간의 방류 계량 기록 합계', statementKind: 'DOCUMENTED', period: PERIOD, scope: PLANT, evidenceType: 'OCR', ocrRegions: [[0.085, 0.307, 0.95, 0.345]],
    measurements: [measure('폐수 배출량', '65,600', 'm³', 'ACTUAL', '폐수 배출량 65,600 m³', PERIOD, PLANT, '보고 기간의 방류 계량 기록 합계')] },
];

const candidate = (seed: Seed, ordinal: number, indicatorId: number): AnalysisCandidate => ({
  ordinal, indicatorId, page: seed.page, quote: seed.quote, valueText: null, statementKind: seed.statementKind, period: seed.period, scope: seed.scope,
  measurements: seed.measurements ?? [], verification: 'PREDICTED', requiresInputReview: true, evidenceType: seed.evidenceType ?? 'TEXT',
  visualEvidence: [], visualRanges: [], ocrRegions: seed.ocrRegions ?? [],
});

interface Stored { analyses: DocumentAnalysis[]; polls: Record<number, number> }
function load(): Stored {
  try { return JSON.parse(sessionStorage.getItem(KEY) ?? '') as Stored; } catch { return { analyses: [], polls: {} }; }
}
function save(state: Stored) {
  try { sessionStorage.setItem(KEY, JSON.stringify(state)); } catch { /* 저장소를 못 쓰면 새로 고침할 때 사라진다 */ }
}
const now = () => new Date().toISOString();

function matched(seeds: Seed[], definitions: AnalysisIndicator[]) {
  return seeds.flatMap(seed => {
    const d = definitions.find(x => seed.pattern.test(x.code));
    return d ? [{ seed, indicatorId: d.id }] : [];
  });
}

/** 분석이 끝난 모습. 재시도 대상이 없으면 처음부터 전체 결과가 된다 */
function finish(a: DocumentAnalysis): DocumentAnalysis {
  const first = matched(FIRST, a.indicators), retry = matched(RETRY, a.indicators);
  const candidates = first.map(({ seed, indicatorId }, i) => candidate(seed, i, indicatorId));
  const ok = first.map(({ seed, indicatorId }) => ({ firstPage: seed.page, lastPage: seed.page, indicatorIds: [indicatorId], status: 'SUCCEEDED' as const, errorCode: null, attempts: 1 }));
  const failed = retry.map(({ seed, indicatorId }) => ({ firstPage: seed.page, lastPage: seed.page, indicatorIds: [indicatorId], status: 'FAILED' as const, errorCode: 'OCR_BUSY', attempts: 1 }));
  const status = failed.length ? 'PARTIAL' as const : candidates.length ? 'SUCCEEDED' as const : 'NO_EVIDENCE' as const;
  return { ...a, status, errorCode: failed.length ? 'OCR_BUSY' : null, candidates, units: [...ok, ...failed], updatedAt: now() };
}

/** 다시 분석: 완료한 단위와 후보는 그대로 두고 실패한 단위만 처리해 뒤에 붙인다 */
function finishRetry(a: DocumentAnalysis): DocumentAnalysis {
  const added = matched(RETRY, a.indicators).map(({ seed, indicatorId }, i) => candidate(seed, a.candidates.length + i, indicatorId));
  return { ...a, status: 'SUCCEEDED', errorCode: null, candidates: [...a.candidates, ...added],
    units: a.units.map(u => (u.status === 'FAILED' ? { ...u, status: 'SUCCEEDED' as const, errorCode: null, attempts: u.attempts + 1 } : u)), attempts: a.attempts + 1, updatedAt: now() };
}

export const fixtureDocumentAnalysis: DocumentAnalysisClient = {
  async list(uploadId) { return load().analyses.filter(a => a.uploadId === uploadId).sort((x, y) => y.id - x.id); },
  rejectReason,
  forgetUpload(uploadId) {
    const state = load();
    state.analyses = state.analyses.filter(a => a.uploadId !== uploadId);
    save(state);
  },
  async analyze(uploadId, indicatorIds, retry, definitions) {
    const reason = await rejectReason(uploadId);
    if (reason) throw new ApiError(409, reason);
    const state = load();
    const asked = definitions.filter(d => indicatorIds.includes(d.id));
    const existing = state.analyses.find(a => a.uploadId === uploadId && identity(a.indicators) === identity(asked));
    if (existing) {
      if (!retry || existing.status === 'PROCESSING') return existing;
      existing.status = 'PROCESSING';
      state.polls[existing.id] = -1;
      save(state);
      return existing;
    }
    // 시각으로 번호를 매긴다. 처음부터 다시 세면 앞 리허설의 제외 표시(실행 번호로 저장)가 새 실행에 붙는다
    const id = Math.max(Math.floor(Date.now() / 1000), state.analyses.reduce((n, a) => Math.max(n, a.id), 0) + 1);
    const created: DocumentAnalysis = {
      id, uploadId, status: 'PROCESSING', extractor: EXTRACTOR, pageCount: PAGES.length, errorCode: null, warnings: [], candidates: [],
      indicators: asked, fileSha256: 'synthetic', attempts: 1, createdAt: now(), updatedAt: now(), units: [],
    };
    state.analyses.push(created);
    state.polls[id] = 0;
    save(state);
    return created;
  },
  async get(id) {
    const state = load();
    const i = state.analyses.findIndex(a => a.id === id);
    if (i < 0) throw new ApiError(404, '분석 결과를 찾을 수 없습니다.');
    const a = state.analyses[i];
    if (a.status === 'PROCESSING') {
      // 서버처럼 몇 번 조회한 뒤에 끝난다
      const polled = state.polls[id] ?? 0;
      if (polled === 1 || polled === -2) state.analyses[i] = polled === 1 ? finish(a) : finishRetry(a);
      else state.polls[id] = polled < 0 ? polled - 1 : polled + 1;
      save(state);
    }
    return state.analyses[i];
  },
  pageUrl: (_id, page) => PAGES[page - 1] ?? PAGES[0],
  async registerRanges() { throw new ApiError(409, '합성 자료에는 등록할 수 있는 범위가 없습니다.'); },
};
