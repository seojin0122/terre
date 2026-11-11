// 사업장 자료(사후환경영향조사 · IBAT · WWF BRF): 기업 회신 기준의 화면 규칙.
// 고객사 안에서만 쓰는 자료다. 진단 계산과 공시 충족에 넣지 않고, 공통 지역 관측 자료와도 섞지 않는다.

import { api } from './api';

export type MaterialKind = 'DOCUMENT' | 'POST_EIA' | 'IBAT' | 'WWF_BRF';
export type MaterialStatus = 'REGISTERED' | 'EXTRACTED' | 'EXTRACT_FAILED' | 'MANUAL';
export type ValueState = 'VALUE' | 'NOT_APPLICABLE' | 'NOT_ASSESSED' | 'EMPTY';
export type ReviewState = 'UNREVIEWED' | 'CONFIRMED' | 'CORRECTED' | 'EXCLUDED';
export type CriterionMet = 'MET' | 'NOT_MET' | 'NOT_APPLICABLE' | 'UNKNOWN';
export type FileRole = 'ORIGINAL' | 'SOURCE_XLSX' | 'VIEW_PDF';

export interface ReviewCounts { total: number; unreviewed: number; confirmed: number; corrected: number; excluded: number }
export interface MaterialSummary {
  id: number; siteId: number; siteName: string; orgId: number; orgName: string; kind: MaterialKind; revisionNo: number;
  reportYear: number | null; surveyRound: number | null; surveyScope: string | null; referenceDate: string | null;
  status: MaterialStatus; extractMessage: string | null; mappingVersion: string | null; fileCount: number; sizeBytes: number;
  counts: ReviewCounts; surveyRows: number; createdAt: string;
  /** 일반 문서 제목(올릴 때 입력, 비우면 파일 이름). 다른 종류는 null */
  title: string | null;
}
export interface MaterialFile { id: number; role: FileRole; fileName: string; mime: string; sizeBytes: number; sha256: string; uploadId?: number | null }
export interface MaterialValue {
  id: number; section: string; key: string; label: string; unit: string | null; state: ValueState; text: string | null; num: number | null;
  extractedState: ValueState; extractedText: string | null; extractedNum: number | null; reviewState: ReviewState;
  sourceFileId: number | null; sourceFileName: string | null; sourceSheet: string | null; sourceCell: string | null; sourcePage: number | null; reviewedAt: string | null;
}
export interface SurveyRow {
  id: number; item: string; period: string; baselinePeriod: string | null; baselineValue: string | null; currentValue: string | null; unit: string | null; criterion: string | null;
  criterionMet: CriterionMet; issueCause: string | null; actionTaken: string | null; method: string | null; sourceFileId: number; sourceFileName: string; sourcePage: number; updatedAt: string;
}
export interface MaterialRevision { id: number; revisionNo: number; status: MaterialStatus; extractMessage: string | null; current: boolean; createdAt: string; fileCount: number }
export interface MaterialDetail {
  summary: MaterialSummary | null; editable: boolean; revisionId: number; revisionNo: number; reportYear: number | null; surveyRound: number | null;
  surveyScope: string | null; referenceDate: string | null; status: MaterialStatus; extractMessage: string | null; mappingVersion: string | null;
  extractNotes: string[]; files: MaterialFile[]; values: MaterialValue[]; surveyRows: SurveyRow[]; revisions: MaterialRevision[];
  evidenceLinks?: { indicatorId: number; code: string; name: string; framework: string; siteId: number | null; siteName: string | null; fileId: number; pageRef: string | null }[];
}
export interface RegisterResult { material: MaterialDetail; applied: boolean; message: string | null; warnings: string[] }
export interface ValueSource { valueId: number; fileName: string; sheet: string; cell: string; storedText: string | null; extractedText: string | null; matches: boolean }

export const KINDS: MaterialKind[] = ['DOCUMENT', 'POST_EIA', 'IBAT', 'WWF_BRF'];
export const KIND_NAME: Record<MaterialKind, string> = { DOCUMENT: '문서', POST_EIA: '사후환경영향조사', IBAT: 'IBAT', WWF_BRF: 'WWF BRF' };
export const STATUS_TEXT: Record<MaterialStatus, string> = { REGISTERED: '원본만 등록', EXTRACTED: '추출 완료', EXTRACT_FAILED: '추출 실패', MANUAL: '요약표 입력' };
export const REVIEW_TEXT: Record<ReviewState, string> = { UNREVIEWED: '확인 전', CONFIRMED: '확인함', CORRECTED: '고침', EXCLUDED: '제외' };
export const VALUE_STATE_TEXT: Record<ValueState, string> = { VALUE: '값 있음', NOT_APPLICABLE: '해당 없음', NOT_ASSESSED: '미평가', EMPTY: '원본 빈칸' };
export const CRITERION_TEXT: Record<CriterionMet, string> = { MET: '만족', NOT_MET: '미달', NOT_APPLICABLE: '해당 없음', UNKNOWN: '확인 전' };
export const ROLE_TEXT: Record<FileRole, string> = { ORIGINAL: '원본', SOURCE_XLSX: '값을 읽는 Excel', VIEW_PDF: '열람용 PDF' };

/** 값을 화면 글로. 해당 없음 · 미평가 · 빈칸을 0 이나 빈 글자로 합치지 않는다 */
export function valueText(v: Pick<MaterialValue, 'state' | 'text' | 'unit'>) {
  if (v.state !== 'VALUE') return VALUE_STATE_TEXT[v.state];
  return `${v.text ?? ''}${v.unit ? ` ${v.unit}` : ''}`.trim();
}

/** 자료의 기준 시점 */
export function referenceText(m: Pick<MaterialSummary, 'kind' | 'reportYear' | 'surveyRound' | 'referenceDate'>) {
  if (m.kind === 'POST_EIA') return `${m.reportYear ?? '-'}년 · ${m.surveyRound ?? '-'}차년도`;
  if (m.kind === 'DOCUMENT') return m.reportYear ? `${m.reportYear}년 발행` : '발행 연도 없음';
  return `${m.kind === 'IBAT' ? '분석일' : '내보낸 날짜'} ${m.referenceDate ?? '-'}`;
}

/** 원본 PDF 를 그 쪽으로 여는 주소 */
export const fileUrl = (fileId: number, page?: number | null) => `/api/v1/renewal/site-materials/files/${fileId}/content${page ? `#page=${page}` : ''}`;
export const fileSize = (b: number) => (b >= 1024 * 1024 * 1024 ? `${(b / 1024 / 1024 / 1024).toFixed(1)} GB` : b >= 1024 * 1024 ? `${(b / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(b / 1024))} KB`);

/**
 * 자료가 참고가 되는 공시 항목(회사 회신 기준). 판정 규칙이 정해지기 전이라 보여 주기만 하고 충족에 넣지 않는다.
 * 사후조사의 주변 농도는 배출량 지표(GRI 101-6-c, TNFD C2.1 · C2.4)에 연결하지 않는다.
 */
export const RELATED_INDICATORS: Record<MaterialKind, string[]> = {
  DOCUMENT: [],
  POST_EIA: ['GRI101-101-7-a-1', 'GRI101-101-7-a-2', 'GRI101-101-7-b-1'],
  IBAT: ['GRI101-101-5-b-1', 'TNFD-StrategyD-2'],
  WWF_BRF: [],
};
export const NEVER_LINKED_INDICATORS = ['GRI101-101-6-c-1', 'TNFD-C2.1-1', 'TNFD-C2.4-1'];

/** 이 공시 항목의 참고 자료: 그 항목이 사업장별이면 그 사업장 자료만 */
export function relatedMaterials(code: string, materials: MaterialSummary[]) {
  if (NEVER_LINKED_INDICATORS.includes(code)) return [];
  return materials.filter(m => RELATED_INDICATORS[m.kind].includes(code));
}

export interface UploadProgress { fileName: string; sent: number; total: number }
/** 파일 하나의 올리기 상태. 실패해도 남겨 두었다가 이어 올린다. 다 올린 파일은 다시 올리지 않는다 */
export interface UploadState { token?: string; done?: boolean }
interface UploadDeps {
  start: (fileName: string, sizeBytes: number) => Promise<{ token: string; chunkBytes: number; totalChunks: number }>;
  status: (token: string) => Promise<{ nextChunk: number; totalChunks: number; chunkBytes: number }>;
  chunk: (token: string, index: number, bytes: Blob) => Promise<unknown>;
  complete: (token: string) => Promise<unknown>;
  cancel: (token: string) => Promise<unknown>;
}
const serverUpload: UploadDeps = {
  start: (fileName, sizeBytes) => api.post('/site-materials/uploads', { fileName, sizeBytes }),
  status: token => api.get(`/site-materials/uploads/${token}`),
  chunk: (token, index, bytes) => api.putBytes(`/site-materials/uploads/${token}/chunks/${index}`, bytes),
  complete: token => api.post(`/site-materials/uploads/${token}/complete`),
  cancel: token => api.del(`/site-materials/uploads/${token}`),
};

const isRetryable = (e: unknown) => {
  const status = (e as { status?: number })?.status;
  return status === undefined || status === 0 || status >= 500;
};
/** 조각 전송 중 로그인이 갱신돼 파일 요청을 자동 재전송하지 않은 경우(authSession.manualReplayRequired) */
const isAuthRetry = (e: unknown) => (e as { code?: string })?.code === 'AUTH_RETRY_REQUIRED';

/**
 * 파일을 조각으로 나눠 올린다. 통신이 끊기면 같은 조각을 다시 보낸다.
 * 끝내 실패하면 state 에 표를 남겨 다음에 이어 올린다. 파일이 잘못된 경우(4xx)는 받은 조각을 치운다.
 * 로그인이 갱신되면(AUTH_RETRY_REQUIRED) 같은 계정인지 상태 조회로 확인한 뒤 받은 조각 다음부터 이어 올린다.
 */
export async function uploadFile(file: File, state: UploadState = {}, onProgress?: (p: UploadProgress) => void, deps: UploadDeps = serverUpload, retries = 3, resumes = 2): Promise<string> {
  if (state.done && state.token) return state.token;
  let token = state.token, chunkBytes: number, totalChunks: number, first = 0;
  if (token) {
    ({ nextChunk: first, chunkBytes, totalChunks } = await deps.status(token));
  } else {
    ({ token, chunkBytes, totalChunks } = await deps.start(file.name, file.size));
    state.token = token;
  }
  try {
    for (let i = first; i < totalChunks; i++) {
      const piece = file.slice(i * chunkBytes, Math.min(file.size, (i + 1) * chunkBytes));
      for (let attempt = 0; ; attempt++) {
        try {
          await deps.chunk(token, i, piece);
          break;
        } catch (e) {
          if (attempt >= retries || !isRetryable(e)) throw e;
        }
      }
      onProgress?.({ fileName: file.name, sent: Math.min(file.size, (i + 1) * chunkBytes), total: file.size });
    }
    await deps.complete(token);
    state.done = true;
    return token;
  } catch (e) {
    // 상태 조회는 토큰을 만든 계정만 통과하고(서버), 화면의 계정이 바뀌었으면 묶인 API가 먼저 막는다.
    // 이어 올리기가 거절되면 다른 계정으로 취소를 보내지 않고 이 화면의 표만 버린다.
    if (isAuthRetry(e) && resumes > 0) {
      try {
        return await uploadFile(file, state, onProgress, deps, retries, resumes - 1);
      } catch (resumeError) {
        if (!isRetryable(resumeError) && !isAuthRetry(resumeError) && state.token === token && !state.done) state.token = undefined;
        throw resumeError;
      }
    }
    // 로그인 갱신으로 멈춘 경우는 받은 조각을 치우지 않는다. 표가 남아 다음 시도에서 이어 올린다
    if (!isRetryable(e) && !isAuthRetry(e)) {
      await deps.cancel(token).catch(() => undefined);
      state.token = undefined;
    }
    throw e;
  }
}

/** 나눠진 파일(…_01.pdf, …_02.pdf)에서 빠진 번호. 번호가 없으면 빈 목록 */
export function missingParts(names: string[]) {
  const numbers = names.map(n => /(?:^|[_\-\s])(\d{1,3})\.[^.]+$/.exec(n)?.[1]).filter((x): x is string => !!x).map(Number);
  if (numbers.length < 2) return [];
  const have = new Set(numbers);
  const missing: number[] = [];
  for (let i = Math.min(...numbers); i <= Math.max(...numbers); i++) if (!have.has(i)) missing.push(i);
  return missing;
}

/** 요약표의 항목 입력 도움말(자유 입력). 원본 보고서에 나오는 일반 분류다 */
export const SURVEY_ITEMS = ['대기질', '악취', '수질', '지표수질', '지하수질', '토양', '소음 · 진동', '지반침하', '토지이용', '동 · 식물상'];

/** IBAT 멸종위기종: 합계와 중복 처리가 정해지지 않아 CR · EN · VU 를 따로 보여 준다 */
export function ibatSpeciesText(values: Pick<MaterialValue, 'key' | 'state' | 'text' | 'unit' | 'reviewState'>[]) {
  const parts = (['cr', 'en', 'vu'] as const).map(k => {
    const v = values.find(x => x.key === `species_${k}`);
    return !v || v.reviewState === 'EXCLUDED' ? null : `${k.toUpperCase()} ${v.state === 'VALUE' ? v.text : VALUE_STATE_TEXT[v.state]}`;
  }).filter(Boolean);
  return parts.length ? parts.join(' · ') : '-';
}
