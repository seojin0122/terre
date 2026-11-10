// 문서 근거 분석(PDF에서 공시 근거 후보 찾기) 연결. 서버 기능은 팀 저장소의 계약(docs/pdf-evidence-screening.md)을 그대로 쓴다.
// 이 저장소의 서버에는 이 API 가 없으므로, VITE_DOCUMENT_ANALYSIS 로 연결 방식을 고른다.
//   server  : /api/v1/renewal/uploads/{id}/screenings 계약을 구현한 서버에 연결(팀 서버와 통합한 뒤)
//   fixture : 개발 · 시연용 합성 자료(dev/documentFixture). 화면에 합성 자료라고 표시한다
//   그 외    : 메뉴를 보여 주지 않는다

import { api } from './api';

export type DocumentAnalysisMode = 'server' | 'fixture' | 'off';

export function documentAnalysisMode(): DocumentAnalysisMode {
  const value = import.meta.env.VITE_DOCUMENT_ANALYSIS;
  return value === 'server' || value === 'fixture' ? value : 'off';
}

export type AnalysisStatus = 'PROCESSING' | 'SUCCEEDED' | 'PARTIAL' | 'NO_EVIDENCE' | 'NO_TEXT' | 'UNSUPPORTED' | 'INVALID_FILE' | 'FAILED';
export type UnitStatus = 'SUCCEEDED' | 'NO_EVIDENCE' | 'FAILED';
export type StatementKind = 'DOCUMENTED' | 'NEGATIVE' | 'PLANNED' | 'NOT_MEASURED' | 'UNCLEAR';
export type MeasurementKind = 'ACTUAL' | 'BASELINE' | 'TARGET' | 'PLANNED' | 'NOT_MEASURED' | 'UNKNOWN';
export type EvidenceType = 'TEXT' | 'OCR' | 'IMAGE' | 'MIXED';
export type RangeStatus = 'OCR_MATCHED' | 'REVIEW_REQUIRED';

export interface AnalysisIndicator { id: number; framework: string; code: string; name: string; requirements: string | null; inputType: string | null; siteScoped: boolean }
export interface AnalysisMeasurement { sourceQuote: string; metric: string; value: string; unit: string | null; period: string | null; scope: string | null; kind: MeasurementKind; aggregation: string | null }
export interface VisualEvidence { page: number; observation: string; transcribedText: string | null; previewUrl: string; verification: 'VISUAL_UNVERIFIED' }
export interface VisualRange { metric: string; lowerBound: number; upperBound: number; unit: string; period: string | null; page: number; region: number[] | null; status: RangeStatus }
export interface AnalysisCandidate {
  ordinal: number; indicatorId: number; page: number; quote: string; valueText: string | null; statementKind: StatementKind;
  period: string | null; scope: string | null; measurements: AnalysisMeasurement[];
  /** 분석 후보는 언제나 PREDICTED 이고 사용자 검토가 필요하다 */
  verification: 'PREDICTED'; requiresInputReview: true;
  evidenceType: EvidenceType; visualEvidence: VisualEvidence[]; visualRanges: VisualRange[];
  /** 좌상단 기준 0~1 좌표 [왼쪽, 위, 오른쪽, 아래] */
  ocrRegions: number[][];
}
export interface AnalysisUnit { firstPage: number; lastPage: number; indicatorIds: number[]; status: UnitStatus; errorCode: string | null; attempts: number }
export interface DocumentAnalysis {
  id: number; uploadId: number; status: AnalysisStatus; extractor: string; pageCount: number; errorCode: string | null; warnings: string[];
  candidates: AnalysisCandidate[]; indicators: AnalysisIndicator[]; fileSha256: string; attempts: number;
  createdAt: string; updatedAt: string; units: AnalysisUnit[];
}
export interface RangeEvidence {
  id: number; uploadId: number; indicatorId: number; siteId: number | null; valueText: string | null; reviewedAt: string;
  details: { analysisId: number; ordinal: number; reviewedBy: number; ranges: VisualRange[]; statementKind: StatementKind; quote: string | null; period: string | null; scope: string | null } | null;
}

/** 화면이 쓰는 분석 연결. 서버 연결과 합성 자료가 같은 모양을 구현한다 */
export interface DocumentAnalysisClient {
  /** 이 파일의 분석 실행(최신순) */
  list(uploadId: number): Promise<DocumentAnalysis[]>;
  /** 분석 시작 · 저장된 결과 재조회. retry 이면 실패 · 미처리 단위만 다시 분석한다 */
  analyze(uploadId: number, indicatorIds: number[], retry: boolean, definitions: AnalysisIndicator[]): Promise<DocumentAnalysis>;
  get(id: number): Promise<DocumentAnalysis>;
  /** 분석 당시 파일의 원문 쪽 이미지 주소 */
  pageUrl(id: number, page: number): string;
  /** 이 파일을 분석할 수 없는 이유. 합성 자료는 합성 PDF 만 분석한다. 서버 연결은 쓰지 않는다 */
  rejectReason?(uploadId: number): Promise<string | null>;
  /** 파일을 새로 올렸을 때 그 번호에 남은 결과를 지운다. 합성 자료는 브라우저에 결과를 두어, 시연을 복원한 뒤 번호를 다시 쓰면 앞 결과가 붙는다 */
  forgetUpload?(uploadId: number): void;
  /** 원문을 확인한 OCR 대조 범위를 근거로 등록(컨설턴트 · 관리자) */
  registerRanges(id: number, ordinal: number, rangeOrdinals: number[], siteId: number | null): Promise<RangeEvidence>;
}

export const serverDocumentAnalysis: DocumentAnalysisClient = {
  list: uploadId => api.get<DocumentAnalysis[]>(`/uploads/${uploadId}/screenings`),
  analyze: (uploadId, indicatorIds, retry) => api.post<DocumentAnalysis>(`/uploads/${uploadId}/screenings`, { indicatorIds, retry }),
  get: id => api.get<DocumentAnalysis>(`/screenings/${id}`),
  pageUrl: (id, page) => `/api/v1/renewal/screenings/${id}/pages/${page}`,
  registerRanges: (id, ordinal, rangeOrdinals, siteId) =>
    api.post<RangeEvidence>(`/screenings/${id}/candidates/${ordinal}/range-evidence`, { rangeOrdinals, ...(siteId != null ? { siteId } : {}) }),
};

/** 모드에 맞는 연결. 합성 자료는 fixture 모드에서만 불러와 배포 묶음에 넣지 않는다 */
export async function documentAnalysisClient(): Promise<DocumentAnalysisClient> {
  if (import.meta.env.VITE_DOCUMENT_ANALYSIS === 'fixture') return (await import('../dev/documentFixture')).fixtureDocumentAnalysis;
  return serverDocumentAnalysis;
}
