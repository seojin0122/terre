// 백엔드 API 호출과 응답 모양.
// 백엔드 응답 JSON 의 이름은 이 파일의 타입과 같아야 한다(백엔드 규칙). 이름을 바꿀 때는 백엔드와 같이 바꾼다.
// 로그인 토큰은 HttpOnly 쿠키라 스크립트가 만지지 않고, 브라우저 저장소에도 넣지 않는다.

import type { MultiPolygon, Polygon } from 'geojson';
import { mockSend } from './mockApi';
import { ApiError } from './httpError';
import { assertSessionVersion, browserCoordinator, clearConfirmedSession, confirmSession, manualReplayRequired, requireSessionBinding,
  requestLockOptions, requiresManualReplay, sessionState, type SessionLockOptions } from './authSession';
export { ApiError } from './httpError';

const BASE = '/api/v1';

/**
 * 개발 서버(npm run dev)에서 .env 의 VITE_MOCK_API=true 일 때만 개발용 가짜 API(mockApi.ts)를 쓴다.
 * 빌드(npm run build) 결과에는 .env 와 상관없이 들어가지 않는다(Docker 빌드에 .env 가 딸려 가도 안전).
 */
export const USE_MOCK = import.meta.env.DEV && import.meta.env.VITE_MOCK_API === 'true';

/**
 * API 오류는 모두 이 모양으로 던진다. status 0 은 서버에 닿지 못한 경우. code 는 서버가 준 오류 코드.
 * data 는 오류 응답 본문 그대로(종 관측 기록 업로드의 틀린 행 목록처럼 message 말고도 읽을 게 있을 때)
 */
/** 로그인이 풀렸을 때(401) 할 일. AuthProvider 가 등록한다 → 로그인 상태를 비우면 로그인 화면으로 간다 */
let onUnauthorized: (() => void) | null = null;
export function setUnauthorizedHandler(fn: (() => void) | null) {
  onUnauthorized = fn;
}

export interface RawResponse {
  status: number;
  data: unknown;
}

async function fetchSend(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<RawResponse> {
  // 파일(FormData)은 그대로 보낸다. Content-Type(multipart 경계값 포함)은 브라우저가 붙인다
  const form = body instanceof FormData;
  let res: Response;
  try {
    res = await fetch(BASE + path, {
      method,
      credentials: 'include',
      signal,
      headers: body !== undefined && !form ? { 'Content-Type': 'application/json' } : undefined,
      body: form ? body : body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, '서버에 연결하지 못했습니다. 잠시 뒤에 다시 시도해 주세요.');
  }
  const text = await res.text();
  let data: unknown;
  try {
    data = text ? JSON.parse(text) : undefined;
  } catch {
    data = undefined;
  }
  return { status: res.status, data };
}

function defaultMessage(status: number): string {
  if (status === 401) return '로그인이 필요합니다.';
  if (status === 403) return '이 기능을 쓸 권한이 없습니다.';
  if (status === 404) return '찾는 내용이 없습니다.';
  if (status === 429) return '요청이 너무 많습니다. 잠시 뒤에 다시 시도해 주세요.';
  if (status >= 500) return '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.';
  return '요청을 처리하지 못했습니다.';
}

function send(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<RawResponse> {
  return USE_MOCK ? mockSend(method, path, body) : fetchSend(method, path, body, signal);
}

/** 401 이어도 재발급하지 않는 주소. 로그인 · 로그아웃 · 재발급 자체를 다시 보내면 무한 루프가 된다 */
const NO_REFRESH = new Set(['/auth/login', '/auth/logout', '/auth/refresh', '/auth/signup']);
const AUTH_ACTIONS = new Set(['/auth/login', '/auth/logout', '/auth/signup']);
const coordinator = USE_MOCK ? undefined : browserCoordinator();
const session = sessionState(coordinator);
const revisions = new WeakMap<RawResponse, string | undefined>();
const exclusive = <T,>(work: (signal?: AbortSignal) => Promise<T>, options?: SessionLockOptions) => coordinator ? coordinator.exclusive(work, options) : work();
const sessionChanged = () => new ApiError(409, '로그인 상태가 변경되었습니다. 다시 시도하세요.', 'SESSION_CHANGED');

function errorOf({ status, data }: RawResponse): ApiError {
  const { message, code } = (data ?? {}) as Partial<ApiErrorBody>;
  return new ApiError(status, typeof message === 'string' && message ? message : defaultMessage(status),
    typeof code === 'string' ? code : undefined, data);
}

/** 접속 토큰을 다시 받는다. 성공(204)이면 true. 서버에 닿지 못하면 ApiError(0) 를 던진다(로그아웃하지 않는다) */
function refreshSession(expectedVersion: string | undefined, signal?: AbortSignal): Promise<boolean> {
  // 같은 탭의 리뉴얼 요청과도 이 Promise를 공유하고, 다른 탭과는 origin 잠금을 공유한다.
  session.refreshing ??= (async () => {
      if (coordinator) {
        await assertSessionVersion(coordinator, expectedVersion);
        const current = await send('GET', '/me', undefined, signal);
        if (current.status >= 200 && current.status < 300) { session.refreshedCount += 1; return true; }
        if (current.status !== 401) throw errorOf(current);
      }
      const res = await send('POST', '/auth/refresh', undefined, signal);
      const ok = res.status >= 200 && res.status < 300;
      if (ok) { session.refreshedCount += 1; return true; }
      if (res.status === 401 || res.status === 403) return false;
      throw errorOf(res);
    })()
    .finally(() => {
      session.refreshing = null;
    });
  return session.refreshing;
}

async function response<R extends RawResponse>(method: string, path: string, body: unknown,
                                               sendRequest: (signal?: AbortSignal) => Promise<R>): Promise<R | RawResponse> {
  const route = path.split('?')[0];
  if (AUTH_ACTIONS.has(route)) {
    const previousAllowed = session.refreshAllowed;
    const previousTrusted = session.trustedVersion;
    session.version += 1;
    session.changing += 1;
    try {
      await session.refreshing?.catch(() => undefined);
      return await exclusive(async signal => {
        let restoreTrusted = false;
        if (coordinator && previousTrusted !== undefined) {
          try { restoreTrusted = previousTrusted === await coordinator.version(); }
          catch (error) {
            // 불명확한 이전 인증 변경은 새 로그인으로 복구할 수 있지만 옛 신뢰를 복원하지 않는다.
            if (!(error instanceof ApiError && error.code === 'SESSION_CHANGED')) throw error;
          }
        }
        await coordinator?.beginChange?.();
        const res = await send(method, path, body, signal);
        if (res.status < 200 || res.status >= 300) {
          await coordinator?.cancelChange?.(previousAllowed ? 'signed-in' : 'signed-out');
          if (restoreTrusted) session.trustedVersion = await coordinator?.version();
          throw errorOf(res);
        }
        session.refreshAllowed = route !== '/auth/logout';
        await coordinator?.changed(session.refreshAllowed ? 'signed-in' : 'signed-out');
        if (!session.refreshAllowed) clearConfirmedSession(session);
        revisions.set(res, await coordinator?.version());
        return res;
      });
    } catch (error) { session.refreshAllowed = previousAllowed; throw error; }
    finally { session.changing -= 1; }
  }
  const seen = session.refreshedCount;
  const seenSession = session.version;
  const seenSharedSession = await coordinator?.version();
  requireSessionBinding(session, coordinator, method, route, seenSharedSession);
  const guardedWrite = !['GET', 'HEAD', 'OPTIONS'].includes(method);
  let res = guardedWrite ? await exclusive(async signal => {
    await assertSessionVersion(coordinator, seenSharedSession);
    requireSessionBinding(session, coordinator, method, route, seenSharedSession);
    return sendRequest(signal);
  }, requestLockOptions(method, route, body)) : await sendRequest();
  await assertSessionVersion(coordinator, seenSharedSession);
  if (res.status === 401 && !NO_REFRESH.has(route) && !session.changing && session.refreshAllowed && seenSession === session.version) {
    const restore = async (signal?: AbortSignal) => {
      await assertSessionVersion(coordinator, seenSharedSession);
      requireSessionBinding(session, coordinator, method, route, seenSharedSession);
      if (session.changing || seenSession !== session.version) throw sessionChanged();
      const ready = session.refreshedCount !== seen || await refreshSession(seenSharedSession, signal);
      await assertSessionVersion(coordinator, seenSharedSession);
      if (session.changing || seenSession !== session.version) throw sessionChanged();
      return ready;
    };
    if (['GET', 'HEAD', 'OPTIONS'].includes(method)) {
      if (await exclusive(restore)) res = await sendRequest();
    } else {
      res = await exclusive(async signal => {
        if (!await restore(signal)) return res;
        if (requiresManualReplay(method, route, body)) throw manualReplayRequired();
        return sendRequest(signal);
      });
    }
  }
  await assertSessionVersion(coordinator, seenSharedSession);
  if (res.status >= 200 && res.status < 300) { revisions.set(res, seenSharedSession); return res; }
  if (res.status === 401 && !session.changing && seenSession === session.version) {
    session.refreshAllowed = false;
    onUnauthorized?.();
  }
  throw errorOf(res);
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const res = await response(method, path, body, signal => send(method, path, body, signal));
  await confirmSession(session, coordinator, path.split('?')[0], res.data, revisions.get(res));
  return res.data as T;
}

/** 그림 응답(쪽 미리보기 JPEG). 인증 · 재발급은 request() 와 같고, 실패하면 같은 ApiError 를 던진다 */
async function requestBlob(path: string): Promise<Blob> {
  const sendBlob = async (signal?: AbortSignal): Promise<{ status: number; data: unknown; blob?: Blob }> => {
    if (USE_MOCK) {
      const res = await mockSend('GET', path);
      return res.data instanceof Blob ? { ...res, blob: res.data } : res;
    }
    let res: Response;
    try {
      res = await fetch(BASE + path, { method: 'GET', credentials: 'include', cache: 'no-store', signal });
    } catch {
      throw new ApiError(0, '서버에 연결하지 못했습니다. 잠시 뒤에 다시 시도해 주세요.');
    }
    if (res.ok) return { status: res.status, data: undefined, blob: await res.blob() };
    let data: unknown;
    try { data = JSON.parse(await res.text()); } catch { data = undefined; }
    return { status: res.status, data };
  };
  const res = await response('GET', path, undefined, sendBlob);
  if ('blob' in res && res.blob instanceof Blob) return res.blob;
  throw errorOf(res);
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body),
  patch: <T>(path: string, body?: unknown) => request<T>('PATCH', path, body),
  del: <T>(path: string) => request<T>('DELETE', path),
};

// ── 주소별 호출 ─────────────────────────────────────────────
// 화면은 주소를 직접 적지 않고 이 함수들을 쓴다. 주소 · 필드 이름 가정은 이 파일과 mockApi.ts 에만 둔다.

export const authApi = {
  /** 로그인 → 쿠키. 틀리면 401 */
  login: (body: LoginRequest) => api.post<Me>('/auth/login', body),
  // 재발급(POST /auth/refresh → 204)은 화면이 부르지 않는다. request() 가 401 을 받으면 알아서 부른다
  /** 쿠키 지움 (204) */
  logout: () => api.post<void>('/auth/logout'),
  /** 내 정보. 로그인 전이면 401 */
  me: () => api.get<Me>('/me'),
  // TODO(API 협의): POST /auth/signup → 201 Me. 가입하면 바로 로그인 쿠키를 받고 role=CORP, orgName 으로 새 기업
  signup: (body: SignupRequest) => api.post<Me>('/auth/signup', body),
  // TODO(API 협의): PUT /me/onboarding → 200 Me(onboarded=true). 저장과 건너뛰기를 같은 주소로
  saveOnboarding: (body: OnboardingRequest) => api.put<Me>('/me/onboarding', body),
};

export const diagnosisApi = {
  // TODO(API 협의): GET /sites/{id}/assessments/latest → 200 Assessment, 진단 전이면 204(본문 없음 → undefined)
  latest: (siteId: number) => api.get<Assessment | undefined>(`/sites/${siteId}/assessments/latest`),
  // TODO(API 협의): POST /sites/{id}/assessments → 201 Assessment. 지금 사업장 정보로 진단. 업종이 없으면 400
  run: (siteId: number) => api.post<Assessment>(`/sites/${siteId}/assessments`),
};

export const referenceApi = {
  /** GET /frameworks → Framework[](code · name · version, sort 순). 로그인한 사용자 누구나(FrameworkController) */
  frameworks: () => api.get<Framework[]>('/frameworks'),
};

/** 쿼리 문자열. 값이 비어 있는 키는 뺀다 */
function query(params: Record<string, string | number | null | undefined>): string {
  const q = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v != null && v !== '') q.set(k, String(v));
  });
  return q.size ? `?${q}` : '';
}

export const reportApi = {
  crosswalk: (scope: ReportScope = {}) => api.get<ReportCrosswalkRow[]>(`/report/crosswalk${query({ org: scope.org })}`),
  reuse: (id: number, targetIds: number[], scope: ReportScope = {}) =>
    api.post<ReportReuseResult[]>(`/report/items/${id}/reuse${query({ org: scope.org })}`, { targetIds }),
  // TODO(API 협의): GET /report/frameworks → Framework[]. 기업이 첫 설정에서 고른 공시 기준(org_framework), sort 순. 건너뛰었으면 []
  frameworks: (scope: ReportScope = {}) => api.get<Framework[]>(`/report/frameworks${query({ org: scope.org })}`),
  // TODO(API 협의): PUT /me/frameworks → 200 Framework[](바뀐 목록, sort 순). 기업 단위(org_framework)로 저장, 첫 설정과 같은 규칙(#101)
  //                 CORP 만 바꾼다(컨설턴트 · 관리자 403). 하나 이상 필수, 없는 코드면 400, 겹치는 코드는 한 번만 저장
  changeFrameworks: (body: FrameworksRequest) => api.put<Framework[]>('/me/frameworks', body),
  // 사업장별 대응률은 site를 명시한다. 기존 보고서의 기업 전체 호출은 site를 보내지 않는다.
  summary: (framework: string, scope: ReportScope = {}) =>
    api.get<ReportSummary>(`/report/summary${query({ framework, org: scope.org, site: scope.site })}`),
  // TODO(API 협의): GET /report/items?framework= → ReportItem[] (indicator.sort 순). 상태 거르기는 화면이 한다(서버 쿼리로 할지 미정)
  items: (framework: string, scope: ReportScope = {}) =>
    api.get<ReportItem[]>(`/report/items${query({ framework, org: scope.org })}`),
  // TODO(API 협의): PUT /report/items/{id}/evidence → 200 ReportItem(서버가 판정한 상태). {id} 는 ReportItem.id(지금은 indicator.id 로 가정)
  //                 기업 전체(site_id null)로 저장. 저장하면 그 근거항목의 못 채운 이유는 지우는지(가짜 API 는 지운다)
  saveEvidence: (id: number, body: EvidenceInput, scope: ReportScope = {}) =>
      api.put<ReportItem>(`/report/items/${id}/evidence${query({ org: scope.org, site: scope.site })}`, body),
  // TODO(API 협의): PUT /report/items/{id}/explanation → 200 ReportItem. 종류별 필수 칸이 비면 400. 저장하면 근거는 지우는지(가짜 API 는 지운다)
  saveExplanation: (id: number, body: ExplanationInput, scope: ReportScope = {}) =>
      api.put<ReportItem>(`/report/items/${id}/explanation${query({ org: scope.org, site: scope.site })}`, body),
  // TODO(API 협의): POST /report/exports → 202 ReportExport(status QUEUED). report_snapshot 한 줄을 만든다(#71 · #85)
  //                 같은 범위 · 공시 기준 · 형식이 아직 QUEUED · RUNNING 이면 409. 권한이 없으면 403, 없는 공시 기준 · 사업장이면 404
  // TODO(API 협의): 컨설턴트도 내보낼 수 있는지(명세에 없음). 지금은 기업 담당자 · 컨설턴트(?org=) 둘 다 된다고 가정
  createExport: (body: ExportInput, scope: ReportScope = {}) =>
    api.post<ReportExport>(`/report/exports${query({ org: scope.org })}`, body),
  // TODO(API 협의): GET /report/exports/{id} → ReportExport. 화면은 QUEUED · RUNNING 이면 몇 초마다 다시 묻는다. 남의 것이면 403
  exportStatus: (id: number, scope: ReportScope = {}) =>
    api.get<ReportExport>(`/report/exports/${id}${query({ org: scope.org })}`),
};

// TODO(API 협의): POST /uploads (multipart, 필드 이름 file) → 201 UploadedFile. 형식이 틀리면 400, 크기를 넘으면 413
export const uploadApi = {
  upload: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return api.post<UploadedFile>('/uploads', form);
  },
};

// ── PDF 근거 후보 분석(#135 · #136 · #146, 화면 #158) ─────────────────────
// 주소 · 필드는 backend PdfAnalysisController · PdfAnalysisResponse · RangeEvidenceResponse 와 같다(docs/pdf-evidence-screening.md).
// 분석 POST 는 최대 900초 걸리는 동기 요청이다. 끝난 실행은 200, 같은 실행이 이미 처리 중이면 202(status PROCESSING).
// 원문 · 측정값은 화면 상태에만 두고 주소 · 콘솔 · 브라우저 저장소에 남기지 않는다.
export const PDF_ANALYSIS_LIMITS = {
  /** 한 번에 고를 수 있는 활성 지표 수 */
  maxIndicators: 100,
  /** 분석 · 미리보기 쪽 수 상한 */
  maxPages: 500,
  /** 범위 등록 한 번에 고를 수 있는 범위 수 */
  maxRangeOrdinals: 50,
  /** 서버 분석 전체 기한(초). 안내 문구에만 쓰고 진행률을 만들지 않는다 */
  requestSeconds: 900,
};

export const screeningApi = {
  analyze: (uploadId: number, indicatorIds: number[], retry: boolean) =>
    api.post<PdfAnalysis>(`/uploads/${uploadId}/screenings`, { indicatorIds, retry }),
  /** 그 파일의 실행 이력. 최신순 */
  history: (uploadId: number) => api.get<PdfAnalysis[]>(`/uploads/${uploadId}/screenings`),
  read: (analysisId: number) => api.get<PdfAnalysis>(`/screenings/${analysisId}`),
  /** 분석 당시 파일 지문과 대조한 쪽 그림. 원본이 바뀌거나 사라지면 404 */
  page: (analysisId: number, page: number) => requestBlob(`/screenings/${analysisId}/pages/${page}`),
  /** 이미 등록한 범위 근거. 없으면 404 */
  rangeEvidence: (analysisId: number, ordinal: number, siteId: number | null) =>
    api.get<RangeEvidence>(`/screenings/${analysisId}/candidates/${ordinal}/range-evidence${query({ siteId })}`),
  /** 범위 등록. 수치는 다시 보내지 않고 범위 순번만 보낸다 */
  registerRanges: (analysisId: number, ordinal: number, rangeOrdinals: number[], siteId: number | null) =>
    api.post<RangeEvidence>(`/screenings/${analysisId}/candidates/${ordinal}/range-evidence`,
      siteId != null ? { siteId, rangeOrdinals } : { rangeOrdinals }),
};

// ── 고객 프로젝트(#67, 화면명세서 S-21 · 기능명세 F-25 · F-26) ───────────────
// 컨설턴트 · 관리자만 쓴다. 기업 담당자는 서버가 403 을 준다(완성본 ProjectService.staffOnly 와 같다)
// TODO(API 협의): 목록 · 고객사 · 생성 · 상세 · 관측 지점은 #103(이성훈), 종 관측 기록 업로드는 #62(백승학). 아래 주소 · 필드 · 오류 코드는 모두 가정
// 마지막 기록월은 관측일이 아니라 기록을 마지막으로 올린 달이다(완성본 ProjectRepository: max(created_at))

export const projectApi = {
  // TODO(API 협의): GET /projects → 200 Project[](최근 만든 것부터). 기업 담당자 403
  list: () => api.get<Project[]>('/projects'),
  // TODO(API 협의): GET /projects/customers → 200 ProjectCustomer[](이름 순). 실행 계약 중(organization.contract_status = ACTIVE)인 기업만
  customers: () => api.get<ProjectCustomer[]>('/projects/customers'),
  // TODO(API 협의): POST /projects → 201 Project. 거절은 400 { message, code }
  //                 code: CUSTOMER_NOT_ACTIVE(계약 중이 아닌 기업) · REGION_NOT_FOUND(없는 읍면동 · 읍면동이 아닌 코드) · INVALID_MONTH(시작월 형식)
  create: (body: ProjectCreateRequest) => api.post<Project>('/projects', body),
  // TODO(API 협의): GET /projects/{id} → 200 ProjectDetail. 기업 담당자 403, 없는 프로젝트 404(완성본 ProjectService.detail)
  detail: (projectId: number) => api.get<ProjectDetail>(`/projects/${projectId}`),
  // TODO(API 협의): GET /projects/{id}/observations/points → 200 ObservationPoints(완성본 ProjectService.points). 좌표는 컨설턴트 화면에서만
  points: (projectId: number) => api.get<ObservationPoints>(`/projects/${projectId}/observations/points`),
  uploadObservations: (projectId: number, file: File) => {
    const form = new FormData();
    form.append(OBSERVATION_UPLOAD.field, file);
    return api.post<ObservationUploadSaved>(OBSERVATION_UPLOAD.path(projectId), form);
  },
};

// ── ISIC5 연계 파일 관리(#128 화면, #107 백승학 API 반영) ───────────────
// 관리자만 쓴다(다른 역할은 403). 기준: AdminIndustryMappingController · IndustryMapping*Details
// 미리보기와 적용을 잇는 값이 없어서, 적용할 때도 같은 파일을 apply=true 로 다시 보내고 서버가 다시 검증한다.
// 검증 실패는 200 + valid=false + errors 로 오고, 읽을 수 없는 파일(.xlsx 아님 · 10MiB 초과)만 400 INDUSTRY_MAPPING_INVALID.
// 업종 목록이 바뀌었거나 복원할 수 없는 버전은 409 INDUSTRY_MAPPING_CONFLICT, 없는 버전은 404

/** 서버가 받는 연계 파일 크기 상한(AdminIndustryMappingService.MAX_BYTES) */
export const ISIC5_MAPPING_MAX_BYTES = 10 * 1024 * 1024;

export const isic5MappingApi = {
  /** POST /admin/isic5-mappings (multipart file · label · apply). apply=false 는 DB 를 바꾸지 않는 미리보기 */
  upload: (file: File, opts: { label?: string; apply: boolean }) => {
    const form = new FormData();
    form.append('file', file);
    if (opts.label?.trim()) form.append('label', opts.label.trim());
    form.append('apply', String(opts.apply));
    return api.post<IndustryMappingUpload>('/admin/isic5-mappings', form);
  },
  /** GET /admin/isic5-mappings/versions → 최근 버전부터 */
  versions: () => api.get<IndustryMappingVersion[]>('/admin/isic5-mappings/versions'),
  /** POST /admin/isic5-mappings/{id}/activate → 활성화한 버전. canActivate=false 면 409 */
  activate: (id: number) => api.post<IndustryMappingVersion>(`/admin/isic5-mappings/${id}/activate`),
};

// 관리자 공시 기준(#17, API #16). 관리자만 쓴다(다른 역할은 보안 필터가 본문 검사보다 먼저 403). 기준: AdminFrameworkController · AdminFramework*
// 입력 검증은 400 INVALID_REQUEST(첫 필드 오류 문구), 코드 규칙은 400 FRAMEWORK_CODE_INVALID · 409 FRAMEWORK_ALREADY_EXISTS ·
// 409 FRAMEWORK_CODE_CONFLICT, 없는 코드 수정은 404 FRAMEWORK_NOT_FOUND

/** 서버 입력 상한(AdminFrameworkRequest 의 @Size, DB framework 칸 길이). sort 는 Integer 라 0 ~ 2147483647 */
export const FRAMEWORK_LIMITS = { code: 20, name: 100, version: 40, sortMax: 2_147_483_647 };

export const adminFrameworkApi = {
  /**
   * TODO(API 협의): GET /admin/frameworks → AdminFramework[](sort 순). 아직 백엔드에 없어 요청할 예정이다.
   * 그 주소가 없는 동안은 공용 GET /frameworks 를 대신 받는다. 그때는 sort 가 없다.
   * 지금 서버는 같은 경로에 POST 만 있어 GET 이 405, 경로째 없으면 404 다. 둘 다 업무 오류 코드가 없을 때만 대신 받고,
   * 403 · 5xx · 업무 코드가 있는 오류는 그대로 던진다(실패를 공용 목록으로 덮지 않는다)
   */
  list: async (): Promise<AdminFramework[]> => {
    try {
      return await api.get<AdminFramework[]>('/admin/frameworks');
    } catch (e) {
      if (!(e instanceof ApiError) || ![404, 405].includes(e.status) || e.code) throw e;
      const all = await referenceApi.frameworks();
      return all.map(f => ({ code: f.code, name: f.name, version: f.version ?? null }));
    }
  },
  /** POST /admin/frameworks → 201 AdminFramework */
  register: (body: FrameworkRegisterRequest) => api.post<AdminFramework>('/admin/frameworks', body),
  /** PUT /admin/frameworks/{code} → 200 AdminFramework */
  update: (code: string, body: FrameworkUpdateRequest) =>
    api.put<AdminFramework>(`/admin/frameworks/${encodeURIComponent(code)}`, body),
};

// 관리자 서비스 설정(#98, API #97): 무료 열람 범위 · 역할별 종 정보 표시 항목. 기준: ServiceSettingsController · FreeIssuePolicy ·
// SpeciesDisplaySettings. 관리자만 쓴다(다른 역할 403, 로그인 전 401). 입력이 틀리면 400 INVALID_REQUEST(검증 문구)
// PUT 은 네 항목을 한 묶음으로 저장한다(무료 제한을 꺼도 그룹 · 건수를 함께 보내야 하고, 서버가 그 값도 검사한다)

/** 무료 열람 건수 상한(FreeIssuePolicy: 0 ~ 1,000 정수, 0 이면 무료로 여는 이슈가 없다) */
export const FREE_ISSUE_LIMIT_MAX = 1000;
/** 무료로 열 수 있는 이슈 그룹. 'ALL' 은 혼자만 고를 수 있고, 해당 없음(NOT_RELEVANT)은 고를 수 없다 */
export type FreeIssueGroup = 'ALL' | 'FIRST' | 'CHECK' | 'REFERENCE' | 'INCALCULABLE';
/** 종 정보 표시 항목을 따로 정하는 역할(SpeciesDisplaySettings.ROLES). 세 역할 모두 보내야 한다 */
export const SPECIES_FIELD_ROLES = ['CORP', 'CONSULTANT', 'ADMIN'] as const satisfies readonly Role[];
/** 기본 표시 항목(SpeciesDisplaySelection.DEFAULT): 종 번호 · 국명 · 학명 · 분류군 */
export const DEFAULT_SPECIES_FIELDS = ['ktsn', 'koreanName', 'scientificName', 'taxonGroup'];

/** PUT /admin/service-settings 의 요청 */
export interface ServiceSettingsRequest {
  /** 무료 기업 열람 제한을 쓰는지. false(기본)면 전체 무료 */
  paywallEnabled: boolean;
  freeIssueGroups: FreeIssueGroup[];
  freeIssueLimit: number;
  /** 역할 → 표시할 항목 키(보낸 순서대로 카드에 보인다). 빈 배열은 카드의 분류 정보를 숨긴다 */
  speciesFieldsByRole: Record<(typeof SPECIES_FIELD_ROLES)[number], string[]>;
}

/** GET · PUT /admin/service-settings 의 응답 */
export interface ServiceSettings extends ServiceSettingsRequest {
  /** 고를 수 있는 항목: 기본 4개 + 적재된 국가생물종목록에서 표시를 허용한 원본 열(source.<hex>) */
  availableSpeciesFields: { key: string; label: string }[];
  /** INVALID 면 저장된 값이 손상됐거나 이제 허용되지 않는 열이라, 서버가 종 카드를 숨기고 무료 기업 이슈를 닫은 상태다 */
  status: 'AVAILABLE' | 'INVALID';
}

export const adminServiceSettingsApi = {
  /** GET /admin/service-settings → ServiceSettings. 설정이 없으면 기본값(전체 무료 · 기본 4개) */
  get: () => api.get<ServiceSettings>('/admin/service-settings'),
  /** PUT /admin/service-settings → 200 ServiceSettings(저장된 값) */
  update: (body: ServiceSettingsRequest) => api.put<ServiceSettings>('/admin/service-settings', body),
};

/** 종 관측 기록 업로드에서 가정한 계약(#62). 정해지면 이 묶음과 아래 타입만 바꾼다 */
// TODO(API 협의): 경로 · 필드 이름 · 행 수 상한 · 틀린 행 응답 모양(#62 Jira 에 없음. 완성본 ProjectController 를 따름)
//   POST /projects/{projectId}/observations (multipart, 필드 이름 file)
//   → 201 ObservationUploadSaved: 모두 저장
//   → 400 ObservationUploadRejected: 틀린 행이 하나라도 있으면 아무것도 저장하지 않고 틀린 행(앞의 100개까지)과 전체 개수
//   → 400 { message, code }: CSV 가 아닌 파일 · 빈 파일 등 파일 자체가 틀린 경우. 기업 담당자 403, 없는 프로젝트 404
//   행 수가 상한을 넘으면 틀린 행 응답(INVALID_ROWS)에 한 줄로 알려 준다(완성본 ObservationCsv 와 같음)
//   행 수 · 형식은 화면이 미리 세어 막지 않는다(따옴표 안 줄바꿈 등으로 어림값이 틀릴 수 있어서). 판정은 서버만 한다
export const OBSERVATION_UPLOAD = {
  path: (projectId: number) => `/projects/${projectId}/observations`,
  field: 'file',
  /** CSV 머리줄 칸 이름. 이 순서로 안내한다 */
  headers: ['종명', '위도', '경도', '관측일'],
  /** 파일당 최대 행 수(머리줄 · 빈 줄 빼고, 따옴표 안 줄바꿈은 한 행). 안내 문구용. 판정은 서버 */
  maxRows: 50_000,
  /** 틀린 행 응답의 code */
  invalidRowsCode: 'INVALID_ROWS',
};

/** 근거 파일의 허용 형식과 기본 최대 크기. PDF는 /uploads 계약에 따라 500 MiB까지 허용한다. */
export const UPLOAD_EXTENSIONS = ['csv', 'xlsx', 'pdf', 'doc', 'docx'];
export const UPLOAD_MAX_BYTES = 30 * 1024 * 1024;
export function uploadMaxBytes(fileName: string): number {
  return fileName.toLowerCase().endsWith('.pdf') ? 500 * 1024 * 1024 : UPLOAD_MAX_BYTES;
}

// ── 응답 모양 ───────────────────────────────────────────────

/** 오류 응답 본문 (4xx · 5xx) */
export interface ApiErrorBody {
  message: string;
  code?: string;
}

/** CORP 기업 담당자 · CONSULTANT 컨설턴트 · ADMIN 시스템 관리자 */
export type Role = 'CORP' | 'CONSULTANT' | 'ADMIN';

export interface OrgRef {
  id: number;
  name: string;
}

/** GET /me, POST /auth/login 의 응답 */
export interface Me {
  id: number;
  email: string;
  name: string;
  role: Role;
  // TODO(API 협의): 소속이 없을 때 null 인지 빈 객체 {} 인지 (참고 위치 백엔드는 {})
  /** 소속 기업. CORP 는 항상 있고, CONSULTANT · ADMIN 은 null */
  org: OrgRef | null;
  // TODO(API 협의): onboarded 필드 이름과 의미(첫 설정을 저장했거나 건너뛰었으면 true. DB 의 member.onboarded_at 이 있으면 true)
  /** 첫 설정을 마쳤는지. false 인 기업 담당자는 /welcome 으로 간다 */
  onboarded: boolean;
  /** 완성본 /me의 선택 공시 기준. 이전 응답에는 없을 수 있다. */
  frameworks?: string[];
}

/** POST /auth/login 의 요청 */
export interface LoginRequest {
  email: string;
  password: string;
}

/** 행정구역 단계: 시도 · 시군구 · 읍면동 */
export type RegionLevel = 'SIDO' | 'SGG' | 'EMD';

/** 경위도 범위 [서, 남, 동, 북] */
export type BBox = [number, number, number, number];

/** GET /regions?q= 의 결과 한 줄 */
export interface RegionHit {
  code: string;
  name: string;
  fullName: string;
  level: RegionLevel;
  bbox: BBox;
}

/** 지도에 켜고 끄는 보호지역 레이어 하나(관리자 레이어 설정의 공개 레이어). dashed 는 경계선만 점선으로 그린다 */
export interface MapLayer {
  code: string;
  name: string;
  color: string;
  defaultOn: boolean;
  sensitiveArea: boolean;
  sensitiveType: string | null;
  source: string | null;
  refDate: string | null;
  dashed: boolean;
}

/** GET /layers 의 응답. revision 이 바뀌면 보호지역 타일을 새로 받는다 */
export interface MapLayers {
  revision: string;
  layers: MapLayer[];
}

/** 사업장 영역(GeoJSON 다각형). 원으로 그려도 다각형으로 보낸다 */
export type Area = Polygon | MultiPolygon;

/** 발전원 정하기: auto 업종이 정함 · select 사용자가 고름 · none 발전원 없음 */
export type EnergyMode = 'auto' | 'select' | 'none';

/** GET /sites 의 한 줄 */
export interface Site {
  id: number;
  orgId: number;
  orgName: string;
  name: string;
  /** 대표 위치. 영역을 그렸으면 서버가 영역 안의 한 점으로 정한다 */
  lat: number;
  lng: number;
  /** 좌표로 서버가 붙인 읍면동. 행정구역 밖이면 null */
  regionCode: string | null;
  regionName: string | null;
  /** KSIC 5자리 업종 */
  industryCode: string | null;
  industryName: string | null;
  /** 활성 압력 대조표의 기존 ISIC4 근거. 현재 ISIC5 후보와 구분하며 저장 요청에는 보내지 않는다. */
  isicCodes?: string | null;
  isicNames?: string | null;
  multiIsic?: boolean;
  /** 현재 ISIC5 연결과 실제 적용 이력. 공식 연결 자료를 적용하기 전에는 null이다. */
  industryMapping?: IndustryMapping | null;
  energyMode: EnergyMode | null;
  energySource: string | null;
  /** 면적(ha). 비우고 영역을 그렸으면 서버가 영역 면적으로 채운다 */
  areaHa: number | null;
  hasBoundary: boolean;
  activityNote: string | null;
  processText: string | null;
  /** 규모 원문. 진단 화면의 새 면적 값은 "숫자 ㎡" 문자열. areaHa와 별도이며 과거 자유 입력도 올 수 있다. */
  scaleText: string | null;
  materialText: string | null;
  /** 서버에 저장된 최근 진단 요약. 읽기 전용이며 저장 요청에는 포함하지 않는다. */
  locationLevel?: string | null;
  priorityFirst?: number | null;
  priorityCheck?: number | null;
}

/** GET /sites/{id} 의 응답: 목록 한 줄 + 영역 */
export interface SiteDetail extends Site {
  boundary: Area | null;
}

/** POST /sites, PUT /sites/{id} 의 요청. 컨설턴트 · 관리자는 orgId 를 꼭 넣는다 */
export interface SiteBody {
  name: string;
  lat: number;
  lng: number;
  industryCode: string | null;
  areaHa: number | null;
  boundary: Area | null;
  /** 발전원을 고르는 업종(energyMode 'select')일 때만 저장된다 */
  energySource: string | null;
  activityNote: string | null;
  processText: string | null;
  /** 기존 String|null 계약 유지. 같은 규모는 기존 문자열을 유지해 불필요한 입력 버전 증가를 막는다. */
  scaleText: string | null;
  materialText: string | null;
  orgId?: number;
}

/** 현재 ISIC5 후보. 압력 계산에 쓰는 기존 ISIC4 참고 정보와 독립된 조회 값이다. */
export interface IndustryMapping {
  edition: 'ISIC Rev.5';
  status: 'AUTO_MAPPED' | 'REQUIRES_ACTIVITY_DETAIL' | 'UNMAPPED';
  /** 후보가 정확히 하나일 때만 값이 있다. 복수 후보는 순서와 무관하게 null이다. */
  mappedCode: string | null;
  requiresActivityDetail: boolean;
  candidates: { code: string; title: string }[];
  /** 이 후보와 같은 DB 조회에서 읽은 실제 적용 이력·파일 지문·원천별 기준이다. */
  provenance: { versionId: number; label: string; fileSha256: string; sources: Record<string, string> };
}

/** 관리자 미리보기의 전체 후보. 적용 전에는 버전·출처를 만들어 붙이지 않는다. */
export type IndustryMappingPreview = Omit<IndustryMapping, 'provenance'> & { code: string; name: string };

/** POST /admin/isic5-mappings. multipart file·label, apply 기본 false. */
export interface IndustryMappingUpload {
  valid: boolean;
  /** 적용 요청의 성공 여부. 같은 활성 파일의 재적용도 true이며 미리보기·검증 실패는 false다. */
  applied: boolean;
  versionId: number | null;
  label: string;
  fileSha256: string;
  rowCount: number;
  industryCount: number;
  candidateCount: number;
  autoMappedCount: number;
  requiresActivityDetailCount: number;
  errors: string[];
  warnings: string[];
  mappings: IndustryMappingPreview[];
}

/** GET /admin/isic5-mappings/versions 및 POST /{id}/activate 응답. */
export interface IndustryMappingVersion {
  id: number;
  label: string;
  fileName: string | null;
  fileSha256: string;
  uploadedAt: string;
  active: boolean;
  sources: Record<string, string>;
  rowCount: number;
  industryCount: number;
  candidateCount: number;
  autoMappedCount: number;
  requiresActivityDetailCount: number;
  /** 복원 스냅샷이 없는 구 이력은 false이며 직접 활성화할 수 없다. */
  canActivate: boolean;
}

/** 검색·단건 업종 응답. 기존 세 ISIC 필드는 활성 압력 버전의 ISIC4 근거이며 현재 ISIC5와 구분한다. */
export interface IndustryHit {
  code: string;
  name: string;
  isicCodes: string | null;
  isicNames: string | null;
  multiIsic: boolean;
  encoreRows: number | null;
  energyMode: EnergyMode | null;
  /** 공식 연결 자료를 적용하기 전에는 null이다. */
  industryMapping?: IndustryMapping | null;
  /** 초기 조회 계약의 호환 별칭. 아래 값은 모두 현재 ISIC5 연결만 가리킨다. */
  candidates?: IndustryMapping['candidates'];
  mappingStatus?: IndustryMapping['status'];
  mappedCode?: string | null;
  requiresActivityDetail?: boolean;
  isicRevision?: number | null;
}

/** GET /reference/diagnosis 중 사업장 등록에 쓰는 부분: 발전원 목록 */
export interface DiagnosisReference {
  energySources: { code: string; name: string }[];
}

// TODO(API 협의): 가입 요청 필드(email · password · name · orgName · agreedTerms). 약관 동의를 저장할 DB 칸은 아직 없음
/** POST /auth/signup 의 요청 */
export interface SignupRequest {
  email: string;
  password: string;
  name: string;
  /** 회사 이름. 이 이름으로 새 기업을 만든다(같은 이름의 기업이 있어도 묶지 않음) */
  orgName: string;
  /** 이용약관 · 개인정보 처리방침 동의. false 면 400 */
  agreedTerms: boolean;
}

// TODO(API 협의): 비밀번호 규칙. 임시로 8자 이상만 검사
export const PASSWORD_MIN_LENGTH = 8;

/** GET /frameworks 의 항목(FrameworkResponse). 보고서 쪽 응답은 code · name 만 올 수 있어 version 은 선택으로 둔다 */
export interface Framework {
  code: string;
  name: string;
  /** 판. 서버 값이 null 일 수 있다(DB framework.version 은 비어도 됨) */
  version?: string | null;
}

/** 관리자 공시 기준 목록 · 등록 · 수정 응답(AdminFrameworkResponse). sort 는 공용 목록으로 대신 받으면 없다 */
export interface AdminFramework {
  code: string;
  name: string;
  version: string | null;
  sort?: number;
}

/** POST /admin/frameworks 의 요청(AdminFrameworkRequest) */
export interface FrameworkRegisterRequest {
  code: string;
  name: string;
  version: string | null;
  sort: number;
}

/** PUT /admin/frameworks/{code} 의 요청(AdminFrameworkUpdateRequest). code 는 경로로 보내고 바꿀 수 없다 */
export type FrameworkUpdateRequest = Omit<FrameworkRegisterRequest, 'code'>;

// TODO(API 협의): 컨설턴트가 볼 때 어느 기업 기준인지. 임시로 주소의 ?org= 값을 넘긴다(기업 담당자는 서버가 자기 기업으로)
/** 보고서를 볼 범위. 사업장별로 볼 때 site 를 더한다 */
export interface ReportScope {
  org?: number | null;
  /** 대응률을 사업장 하나로 좁혀 볼 때만 지정한다. 생략하면 기업 전체다. */
  site?: number | null;
}

/** 근거 3분류(evidence_class). 근거항목 정의에서 정해져 기업이 아무것도 넣지 않아도 나온다 */
export type EvidenceClass = 'SECURED' | 'OBTAINABLE' | 'CORP_INPUT';

// TODO(API 협의): 응답 필드 이름. 세는 단위는 지표가 아니라 근거항목(대조표 01 시트 B65 · B66)
// TODO(API 협의): 근거항목이 DB 어느 표 · 칸인지(지표 하나에 근거항목 여러 개). 3분류도 근거항목마다인지
/** GET /report/summary 의 응답. 공시 기준 하나의 근거 준비 수준(기업 전체. 사업장별로 계산해 기업 단위로 취합) */
export interface ReportSummary {
  framework: Framework;
  /** 그 기준의 전체 근거항목 수(사용 중인 지표의 근거항목) */
  totalItems: number;
  /** 근거로 충족된 근거항목 수 */
  met: number;
  /** 설명 완료(못 채운 이유를 적음) 근거항목 수. 충족과 따로 세고, 전체에는 들어간다 */
  explained: number;
  /** 아직 아무것도 없는 근거항목 수 */
  unmet: number;
  /** 대응률 = met / totalItems (0~1). 근거항목이 0개면 null (0 과 "데이터 없음"은 다르다) */
  responseRate: number | null;
  /** 근거 3분류별 근거항목 수 */
  evidenceClass: Record<EvidenceClass, number>;
  /** 마지막으로 근거가 바뀐 시각(ISO). 근거가 하나도 없으면 null */
  updatedAt: string | null;
}

/** 근거항목 상태. ReportSummary 의 met · explained · unmet 과 같은 뜻이고, 목록의 상태별 개수는 요약 숫자와 같아야 한다 */
export type ItemStatus = 'met' | 'explained' | 'unmet';

/** 못 채운 이유(indicator_explanation.kind) — 해당 없음 · 측정 불가 · 추정값 */
export type ExplanationKind = 'NOT_MATERIAL' | 'NOT_MEASURABLE' | 'ESTIMATE';

/** 근거를 어디서 얻었는지(evidence.source_kind) — 지도 · 진단 · 직접 입력 */
export type EvidenceSource = 'MAP' | 'DIAG' | 'MANUAL';

// TODO(API 협의): 응답 필드 이름. 근거항목이 indicator 한 줄인지, 지표 하나에 근거항목 여러 개인지(ReportSummary 위 TODO 와 같은 질문)
// TODO(API 협의): 공시 항목(disclosure_code)별로 묶어서 줄지. 지금은 평평한 목록을 받아 화면이 disclosureCode 로 묶는다
/** GET /report/items 의 항목. 근거항목 하나와 그 근거 · 설명 */
export interface ReportCrosswalkLink {
  indicatorId: number; framework: string; code: string; name: string; disclosureCode: string | null;
  rule: string | null; inputType: string | null; siteScoped: boolean; status: ItemStatus | null;
}
export interface ReportCrosswalkRow extends ReportCrosswalkLink {
  crosswalk: string | null; links: ReportCrosswalkLink[]; unresolved: string[]; hasInput: boolean;
}
export interface ReportReuseResult { indicatorId: number; code: string | null; ok: boolean; message: string }

export interface ReportItem {
  // TODO(API 협의): 근거항목 고유 번호와 세는 단위. 지표 하나에 근거항목이 여러 개면 indicator.id 와 따로 받아야 한다
  /**
   * 근거항목 고유 번호. 목록 안에서 겹치지 않아야 한다(화면의 key · 거르기 · #82 입력 창이 이 값을 쓴다).
   * 지금은 근거항목 = indicator 한 줄로 보고 indicator.id 로 가정한다
   */
  id: number;
  code: string;
  name: string;
  /** 영역 — 예: 전략, 거버넌스 */
  pillar: string | null;
  disclosureCode: string | null;
  disclosureName: string | null;
  /** TNFD LEAP 단계(L · E · A · P). 다른 기준은 null */
  leapStage: string | null;
  evidenceClass: EvidenceClass;
  /** 입력 방식(text · number · file · csv · map · auto). #82 입력 창이 쓴다 */
  inputType: string | null;
  /** 필요한 자료. 미충족일 때 무엇을 넣으면 되는지 보여 준다 */
  requiredData: string | null;
  /** 준비 자료 안내용 판정 기준과 공급 경로. 과거 응답에는 없을 수 있다. */
  rule?: string;
  mvpScope?: string | null;
  supplyChannel?: string | null;
  siteScoped?: boolean;
  /** 사업장별 항목의 개별 상태. 기업 전체 요약과 구분해 입력 대상을 고른다. */
  sites?: {
    siteId: number;
    siteName: string;
    status: ItemStatus;
    evidence?: ItemEvidence | null;
    explanation?: ItemExplanation | null;
  }[];
  status: ItemStatus;
  /** 충족이면 근거. 아니면 null */
  evidence: ItemEvidence | null;
  /** 설명 완료면 못 채운 이유. 아니면 null */
  explanation: ItemExplanation | null;
}

/** 근거 신뢰도(evidence.verification) — POTENTIAL 검증 전 · VERIFIED 검증 완료 */
export type EvidenceVerification = 'POTENTIAL' | 'VERIFIED';

/** evidence 한 줄 */
export interface ItemEvidence {
  valueText: string | null;
  valueNum: number | null;
  unit: string | null;
  sourceKind: EvidenceSource;
  /** 출처 이름 — 예: 사업장 이름, 올린 파일 이름 */
  sourceLabel: string | null;
  // TODO(API 협의): 저장 직후 POTENTIAL 인지, VERIFIED 로 바뀌는 조건(컨설턴트 검토 #61?)
  /** 신뢰도. 서버가 정한 값 그대로 보여 준다 */
  verification: EvidenceVerification;
  // TODO(API 협의): 첨부 파일을 번호(evidence.upload_id)와 이름으로 같이 줄지. 근거 입력 창이 지금 첨부를 보여 주는 데 쓴다
  /** 첨부 파일. 없으면 null */
  uploadId: number | null;
  fileName: string | null;
  updatedAt: string;
}

/** indicator_explanation 한 줄 */
export interface ItemExplanation {
  kind: ExplanationKind;
  // TODO(API 협의): DB reason 은 NOT NULL 인데 추정값은 사유 칸이 없다(화면명세 S-18). 추정값이면 null 로 둘지
  /** 사유. 해당 없음 · 측정 불가에서 쓴다 */
  reason: string | null;
  /** 개선 계획. 측정 불가에서 쓴다 */
  plan: string | null;
  // TODO(API 협의): 산출 방법(method) · 가정(assumption) 칸은 DB 에 아직 없다(#60 에서 V13 이상으로 추가)
  /** 추정값에서 쓰는 추정값 · 산출 방법 · 가정 */
  estimateValue: string | null;
  method: string | null;
  assumption: string | null;
}

/** PUT /report/items/{id}/evidence 의 요청. 글이나 숫자 하나, 또는 첨부 파일 */
export interface EvidenceInput {
  valueText: string | null;
  valueNum: number | null;
  unit: string | null;
  /** POST /uploads 로 받은 번호. 첨부를 빼면 null */
  uploadId: number | null;
}

/** PUT /report/items/{id}/explanation 의 요청. 고른 종류의 칸만 채우고 나머지는 null */
export interface ExplanationInput {
  kind: ExplanationKind;
  reason: string | null;
  plan: string | null;
  estimateValue: string | null;
  method: string | null;
  assumption: string | null;
}

/** 내보내기 파일 형식(report_snapshot.format) — PDF 보고서 · Excel 근거표 */
export type ReportFormat = 'PDF' | 'XLSX';

/** 내보내기 상태(report_snapshot.status) — 대기 · 만드는 중 · 완료 · 실패 */
export type ReportExportStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';

// 보고서 집계는 완성본처럼 기업 전체다. 사업장별 대응률은 별도 coverage 계약에서 다룬다.
/** POST /report/exports 의 요청 */
export interface ExportInput {
  format: ReportFormat;
  /** 공시 기준 코드(report_snapshot.framework_code). 보고서 탭에서 고른 기준 */
  framework: string;
  /** 첨부 지도에서 표시할 사업장 번호. 집계 필터가 아니며 현재 보고서 화면은 null을 보낸다. */
  siteId: number | null;
}

// TODO(API 협의): 응답 필드 이름. 내보낸 시점의 값(report_snapshot.data)으로 고정한 파일이라 다시 내려받아도 같은 내용
/** POST /report/exports · GET /report/exports/{id} 의 응답. report_snapshot 한 줄 */
export interface ReportExport {
  id: number;
  format: ReportFormat;
  framework: string;
  siteId: number | null;
  status: ReportExportStatus;
  /** 실패 이유(report_snapshot.message). 실패가 아니면 null */
  message: string | null;
  createdAt: string;
  /** 끝난 시각(DONE · FAILED). 아직이면 null */
  finishedAt: string | null;
  // TODO(API 협의): 내려받기 주소를 서버가 줄지(예: /api/v1/report/exports/{id}/file, 로그인 쿠키로 받는다). 화면은 받은 값을 링크로 그대로 쓴다
  /** 내려받기 주소. DONE 일 때만 */
  downloadUrl: string | null;
  /** 내려받을 파일 이름. DONE 일 때만 */
  fileName: string | null;
}

// TODO(API 협의): 목록 한 줄(완성본 ProjectRow). 화면명세 S-21 의 기록 수(records)까지
/** 고객 프로젝트 한 줄 */
export interface Project {
  id: number;
  orgId: number;
  /** 고객사 이름 */
  orgName: string;
  /** 대상지 읍면동 코드 */
  regionCode: string;
  /** 대상지 전체 이름(예: 전라남도 순천시 해룡면) */
  regionName: string;
  /** 시작월 yyyy-MM */
  startMonth: string;
  /** 마지막 기록월 yyyy-MM. 그 프로젝트에 종 관측 기록을 마지막으로 올린 달(완성본: max(created_at)). 기록이 없으면 null */
  lastRecordMonth: string | null;
  /** 올린 종 관측 기록 수(전체) */
  records: number;
}

/** 멸종위기 등급. 종명이 멸종위기종 목록의 국명과 정확히 같을 때만 붙는다 */
export type ObservationGrade = 'I' | 'II';

/** 올린 관측 기록 한 줄(컨설턴트 화면용). lat · lng 가 null 이면 좌표 없는 행(표에만 남음) */
export interface ObservationRow {
  /** 몇 번째로 올린 파일인지 */
  uploadNo: number;
  /** 그 파일의 행 번호 */
  rowNo: number;
  speciesName: string;
  grade: ObservationGrade | null;
  /** 정밀도대로: 2024-05-17 · 2024-05 · 2024 */
  observedOn: string;
  lat: number | null;
  lng: number | null;
  /** 국가생물종목록의 국명과 맞았는지(안 맞으면 저장은 하지만 지도 · 진단에는 쓰지 않음) */
  matched: boolean;
}

/** 고객 프로젝트 상세(S-22): 관측 기록 수(전체 · 좌표 있음 · 보호등급 있음)와 최근에 올린 기록(앞의 200줄) */
export interface ProjectDetail {
  project: Project;
  records: number;
  withCoordinates: number;
  graded: number;
  recent: ObservationRow[];
}

/** 관측 지점 지도에 찍을 점. 좌표 있는 기록만, 보호등급 있는 것 먼저 limit 개까지. 기업 담당자에게는 주지 않는다 */
export interface ObservationPoints {
  /** 좌표 있는 기록 전체 수(찍은 점보다 많을 수 있다) */
  withCoordinates: number;
  limit: number;
  points: ObservationPoint[];
}

export interface ObservationPoint {
  lat: number;
  lng: number;
  speciesName: string;
  grade: ObservationGrade | null;
  observedOn: string;
}

/** 새 프로젝트를 만들 수 있는 고객사(실행 계약 중인 기업) */
export interface ProjectCustomer {
  id: number;
  name: string;
}

/** POST /projects 의 요청. startMonth 는 yyyy-MM */
export interface ProjectCreateRequest {
  orgId: number;
  regionCode: string;
  startMonth: string;
}

/** 종 관측 기록 업로드 성공(201, 완성본 ObservationUpload). rows 는 저장한 행 수 */
export interface ObservationUploadSaved {
  saved: true;
  /** 이 프로젝트에 몇 번째로 올린 파일인지 */
  uploadNo: number;
  rows: number;
  withCoordinates: number;
  withoutCoordinates: number;
  /** 보호등급을 붙인 행 수 */
  graded: number;
  /** 국가생물종목록에서 찾지 못한 종명 수 */
  unmatched: number;
}

/** 틀린 행 하나. row 는 엑셀에서 보이는 행 번호(머리줄이 1행) */
export interface ObservationRowError {
  row: number;
  reason: string;
}

/** 종 관측 기록 업로드 거절(400, 아무것도 저장하지 않음). errors 는 앞의 일부, errorCount 는 전체 틀린 행 수 */
export interface ObservationUploadRejected extends Partial<ApiErrorBody> {
  saved: false;
  errors: ObservationRowError[];
  errorCount: number;
}

/** POST /uploads 의 응답 */
export interface UploadedFile {
  id: number;
  fileName: string;
  sizeBytes: number;
}

/** PDF 분석 실행 상태 */
export type PdfAnalysisStatus =
  | 'PROCESSING' | 'SUCCEEDED' | 'PARTIAL' | 'NO_EVIDENCE' | 'NO_TEXT' | 'UNSUPPORTED' | 'INVALID_FILE' | 'FAILED';
/** 처리 단위 상태 */
export type PdfUnitStatus = 'SUCCEEDED' | 'NO_EVIDENCE' | 'FAILED';
export type PdfStatementKind = 'DOCUMENTED' | 'NEGATIVE' | 'PLANNED' | 'NOT_MEASURED' | 'UNCLEAR';
export type PdfMeasurementKind = 'ACTUAL' | 'BASELINE' | 'TARGET' | 'PLANNED' | 'NOT_MEASURED' | 'UNKNOWN';
export type PdfEvidenceType = 'TEXT' | 'OCR' | 'IMAGE' | 'MIXED';
export type PdfRangeStatus = 'OCR_MATCHED' | 'REVIEW_REQUIRED';

/** 분석 당시 지표 정의 */
export interface PdfAnalysisDefinition {
  id: number; framework: string; code: string; name: string; requirements: string | null;
  inputType: string | null; siteScoped: boolean;
}
/** 측정값. value 는 원문 문자열 그대로(숫자로 바꾸지 않는다) */
export interface PdfMeasurement {
  sourceQuote: string | null; metric: string | null; value: string | null; unit: string | null;
  period: string | null; scope: string | null; kind: PdfMeasurementKind; aggregation: string | null;
}
export interface PdfVisualEvidence {
  page: number; observation: string | null; transcribedText: string | null; previewUrl: string; verification: string;
}
/** 범위값. JSON 숫자는 정밀도를 잃을 수 있어 화면은 원문 quote 를 함께 보여 주고, 등록은 순번만 보낸다 */
export interface PdfVisualRange {
  metric: string | null; lowerBound: number | string | null; upperBound: number | string | null; unit: string | null;
  period: string | null; page: number; region: number[] | null; status: PdfRangeStatus;
}
export interface PdfCandidate {
  ordinal: number; indicatorId: number; page: number; quote: string; valueText: string | null;
  statementKind: PdfStatementKind; period: string | null; scope: string | null; measurements: PdfMeasurement[];
  verification: string; requiresInputReview: boolean; evidenceType: PdfEvidenceType;
  visualEvidence: PdfVisualEvidence[]; visualRanges: PdfVisualRange[]; ocrRegions: number[][];
}
export interface PdfAnalysisUnit {
  firstPage: number; lastPage: number; indicatorIds: number[]; status: PdfUnitStatus; errorCode: string | null; attempts: number;
}
/** POST · GET 분석 응답 */
export interface PdfAnalysis {
  id: number; uploadId: number; status: PdfAnalysisStatus; extractor: string; pageCount: number;
  errorCode: string | null; warnings: string[]; candidates: PdfCandidate[]; indicators: PdfAnalysisDefinition[];
  fileSha256: string; attempts: number; createdAt: string; updatedAt: string; units: PdfAnalysisUnit[];
}
/** 범위 등록 · 조회 응답 */
export interface RangeEvidence {
  id: number; uploadId: number; indicatorId: number; siteId: number | null; valueText: string | null; reviewedAt: string;
  details: {
    analysisId: number; ordinal: number; reviewedBy: number; ranges: PdfVisualRange[];
    statementKind: PdfStatementKind; quote: string | null; period: string | null; scope: string | null;
  } | null;
}

// TODO(API 협의): 사용자 유형 선택지. 임시값을 화면 상수로 둠(서버가 목록을 줄지 정해야 함). value 가 member.user_type 에 저장
export const USER_TYPE_OPTIONS: { value: string; label: string; desc: string }[] = [
  { value: 'ESG', label: 'ESG · 지속가능경영 담당', desc: '공시 보고서를 준비합니다.' },
  { value: 'ENV', label: '환경 · 안전 담당', desc: '사업장의 환경 영향을 관리합니다.' },
  { value: 'PLANNING', label: '경영기획 · 재무 담당', desc: '위험과 기회를 경영 판단에 반영합니다.' },
  { value: 'OTHER', label: '기타', desc: '그 밖의 일을 합니다.' },
];

// TODO(API 협의): 첫 설정 요청 필드. 건너뛰면 skipped=true 에 userType=null, frameworkCodes=[]. 저장하면 공시 기준 하나 이상(기업 단위로 저장)
/** PUT /me/onboarding 의 요청 */
export interface OnboardingRequest {
  userType: string | null;
  frameworkCodes: string[];
  skipped: boolean;
}

// TODO(API 협의): 보고서에서 공시 기준 바꾸기 요청 필드(#101). 첫 설정의 frameworkCodes 와 같은 이름 · 같은 검증
/** PUT /me/frameworks 의 요청 */
export interface FrameworksRequest {
  frameworkCodes: string[];
}

/** 지역과 겹치는 보호지역 한 건(지정 한 건씩. 이름이 같아도 제도가 다르면 따로) */
export interface ProtectedOverlap {
  id: number;
  kind: string;
  kindName: string;
  name: string;
  /** 겹친 면적(km², 소수 둘째 자리 표시값이라 아주 작게 겹치면 0) */
  overlapKm2: number;
  /** 겹친 면적 ÷ 지역 면적 (0~1) */
  shareOfRegion: number;
  source: string;
  asOf: string | null;
}

/**
 * GET /regions/{code} · GET /regions/summary?codes=a,b 의 응답: 지역 자연 현황 요약.
 * 여러 읍면동을 함께 고르면 codes 에 모두 들어가고, 면적 · 고도 · 겹침 · 보호종 수는 합친 구역으로 계산한다
 */
export interface RegionDetail {
  code: string;
  /** 여러 곳이면 "해룡면 · 별량면"(4곳부터 "해룡면 외 3곳") */
  name: string;
  fullName: string;
  level: RegionLevel;
  parentCode: string | null;
  codes: string[];
  bbox: BBox;
  /** 경계 안의 한 점 [경도, 위도] */
  center: [number, number];
  areaKm2: number;
  boundarySource: string;
  /** 고도(m). 자료가 없으면 null */
  elevation: { minM: number | null; maxM: number | null; meanM: number | null; source: string } | null;
  /** 보호지역 자료가 있는지. 없으면 겹치는 보호지역은 0건이 아니라 '데이터 없음' */
  protectedLayer: boolean;
  protectedAreas: ProtectedOverlap[];
  /** 국립공원 주변 3km 를 뺀 합계. overlapKm2 는 겹친 곳을 한 번만 센 면적이라 목록 면적의 합보다 작을 수 있다 */
  protectedTotal: { designations: number; overlapKm2: number; shareOfRegion: number };
  /** 종 관측 기록에 있는 멸종위기종 수. 0종이어도 '없음'이 아니라 '기록 없음' */
  species: { endangeredCount: number; grade1: number; grade2: number; lastObservedYear: number | null; source: string | null; note: string };
}

/**
 * GET /regions/species?codes= 의 결과 한 줄: 보호종 사진 카드(멸종위기 등급 순 5종). 좌표는 오지 않는다.
 * 관리자 표시 설정(#97)에서 뺀 항목은 서버가 키째 빼고 보낸다. 설정이 손상되면(INVALID) 카드가 빈 객체 {} 로 온다.
 * 화면은 받은 키만 그리고, 숨긴 값을 화면에서 따로 가리지 않는다
 */
export interface SpeciesCard {
  ktsn?: string;
  koreanName?: string;
  scientificName?: string;
  taxonGroup?: string;
  /** 관리자가 고른 표시 항목(고른 순서). 원본에 값이 비어 있으면 value 가 null */
  displayFields?: { key: string; label: string; value: string | null }[];
  /** 멸종위기 야생생물 등급: I · II. 카드 정책(species.card_fields)이 숨기면 키가 없다 */
  grade?: string | null;
  photoUrl?: string | null;
  /** 사진 저작자 · 라이선스 */
  photoCredit?: string | null;
  /** 사진 원본 페이지 */
  photoPage?: string | null;
}

/** 사업장 주변 보호지역 한 건(지정 한 건씩) */
export interface NearbyArea {
  id: number;
  kind: string;
  kindName: string;
  name: string;
  /** 사업장(영역이 있으면 영역 경계)까지 거리(m). 안이면 0 */
  distanceM: number;
  inside: boolean;
  /** 반경(m) → 그 원과 겹친 면적(m²) */
  overlapM2: Record<string, number>;
  source: string;
}

/**
 * GET /sites/{id}/nearby 의 응답: 진단 없이 지금 위치로 계산한 반경 안 집계와 민감지역 내 · 근접 판정.
 * 자료가 없으면(…Layer=false) 0 이 아니라 '데이터 없음'으로 보인다
 */
export interface SiteNearby {
  siteId: number;
  /** 집계 반경(m), 작은 것부터 */
  radiiM: number[];
  /** 민감지역 근접 판정에 쓰는 반경(m) */
  coreRadiusM: number;
  /** 반경 안 보호지역(가장 큰 반경 안, 가까운 순) */
  protectedAreas: NearbyArea[];
  /** 민감지역 판정에 쓰도록 설정한 자료만. 일반 보호지역 집계와 따로 */
  sensitiveAreas: NearbyArea[];
  /** 반경(m) → 그 원과 겹친 보호지역 면적(m², 겹친 곳은 한 번만 센 합집합) */
  protectedUnionM2: Record<string, number>;
  /** 반경별 보호종 관측 기록 종 수. speciesMinRadiusM 보다 작은 반경은 빠진다(위치를 짐작할 수 있어서) */
  species: { radiusM: number; total: number; grade1: number; grade2: number }[];
  speciesMinRadiusM: number;
  sources: string[];
  /** 보호지역 자료 · 민감지역 판정용 자료 · 종 관측 기록이 있는지 */
  protectedLayer: boolean;
  sensitiveLayer: boolean;
  speciesLayer: boolean;
}

/** 저장된 사업장 값으로 수정 요청을 만든다(patch 에 적은 것만 바꾼다). 영역은 그대로 다시 보낸다(null 이면 지워진다) */
export function siteBody(s: SiteDetail, patch: Partial<SiteBody> = {}): SiteBody {
  return {
    name: s.name, lat: s.lat, lng: s.lng, industryCode: s.industryCode, areaHa: s.areaHa, boundary: s.boundary,
    energySource: s.energySource, activityNote: s.activityNote, processText: s.processText, scaleText: s.scaleText,
    materialText: s.materialText, ...patch,
  };
}

/** 사업장 응답의 업종과 국제 업종 참고 정보를 재검색 없이 업종 선택 값으로 옮긴다. */
export function industryOf(s: Pick<Site, 'industryCode' | 'industryName' | 'energyMode' | 'isicCodes' | 'isicNames' | 'multiIsic' | 'industryMapping'> | null | undefined): IndustryHit | null {
  return s?.industryCode
    ? { code: s.industryCode, name: s.industryName ?? s.industryCode, isicCodes: s.isicCodes ?? null, isicNames: s.isicNames ?? null, multiIsic: s.multiIsic ?? false, encoreRows: null, energyMode: s.energyMode, industryMapping: s.industryMapping ?? null }
    : null;
}

/**
 * 압력 수준 코드: 대조표의 5단계(VH 매우 높음 · H 높음 · M 보통 · L 낮음 · VL 매우 낮음)와
 * NA 연관 없음(이 업종과 관계없음, 낮음과 다름) · ND 데이터 없음(대조표에 값이 없음, 낮음이나 0 으로 보지 않음)
 */
export type PressureLevel = 'VH' | 'H' | 'M' | 'L' | 'VL' | 'NA' | 'ND';

/** 잠재 압력 하나(업종 기준, 대조표 값 그대로). driver 는 IPBES 동인 이름 */
export interface Pressure {
  code: string;
  name: string;
  driver: string | null;
  level: PressureLevel;
  /** 서버가 정한 수준 이름. 없으면 화면의 기본 이름 */
  levelLabel: string | null;
  source: string;
}

/**
 * 진단 결과(GET /sites/{id}/assessments/latest · POST /sites/{id}/assessments) 중 압력까지의 부분.
 * 이슈 표시는 완성본 91e082f의 AssessmentView/IssueGroups를 기준으로 #83 어댑터에서 검증한다.
 * 실제 팀 HTTP 연결 검증은 QA120에서 수행한다.
 */
export interface Assessment {
  id: number;
  /** 완성본 AssessmentView. 누락된 예전 응답은 액션 전달 대상으로 쓰지 않는다. */
  actionSnapshotAvailable?: boolean;
  site?: { id: number; orgId: number; name: string };
  createdAt: string;
  /** 진단한 뒤 사업장 정보(업종 · 발전원 · 위치 · 영역 등)가 바뀌었으면 true. 결과는 볼 수 있지만 지금 사업장 결과는 아니다 */
  stale: boolean;
  staleReason: string | null;
  /** 진단할 때 쓴 사업 활동 정보 */
  input: { industryCode: string; industryName: string; processText: string | null; scaleText: string | null; materialText: string | null };
  summary: {
    industry: {
      code: string;
      name: string;
      isicCodes: string | null;
      /** 한국 업종 하나가 국제 업종(ISIC) 여러 개에 걸림 */
      multiIsic: boolean;
      /** 압력이 ENCORE 활동 여러 개의 최댓값 */
      multiActivity: boolean;
      energySource: string | null;
      /** 진단 당시 저장된 ISIC5 연결. 누락된 과거 기록을 현재 업종 조회로 채우지 않는다. */
      industryMapping?: IndustryMapping | null;
    };
  };
  /** 압력 13개(대조표 순서). 서로 다른 압력끼리 순위를 매기지 않는다 */
  pressures: Pressure[];
  /** 완성본 기준 이슈 입력. 이전 압력 전용 응답과 호환하며 누락을 빈 배열로 바꾸지 않는다. */
  issues?: unknown;
  /** 완성본의 이슈 상세 열람 제한. 전체 무료/이전 응답은 null 또는 누락이다. */
  issueLimit?: number | null;
  tableVersions: { label: string }[];
}
