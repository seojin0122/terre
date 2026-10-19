// 백엔드 API 호출과 응답 모양.
// 백엔드 응답 JSON 의 이름은 이 파일의 타입과 같아야 한다(백엔드 규칙). 이름을 바꿀 때는 백엔드와 같이 바꾼다.
// 로그인 토큰은 HttpOnly 쿠키라 스크립트가 만지지 않고, 브라우저 저장소에도 넣지 않는다.

import { mockSend } from './mockApi';

const BASE = '/api/v1';

/**
 * 개발 서버(npm run dev)에서 .env 의 VITE_MOCK_API=true 일 때만 개발용 가짜 API(mockApi.ts)를 쓴다.
 * 빌드(npm run build) 결과에는 .env 와 상관없이 들어가지 않는다(Docker 빌드에 .env 가 딸려 가도 안전).
 */
export const USE_MOCK = import.meta.env.DEV && import.meta.env.VITE_MOCK_API === 'true';

/** API 오류는 모두 이 모양으로 던진다. status 0 은 서버에 닿지 못한 경우 */
export class ApiError extends Error {
  readonly status: number;
  constructor(status: number, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

/** 로그인이 풀렸을 때(401) 할 일. AuthProvider 가 등록한다 → 로그인 상태를 비우면 로그인 화면으로 간다 */
let onUnauthorized: (() => void) | null = null;
export function setUnauthorizedHandler(fn: (() => void) | null) {
  onUnauthorized = fn;
}

export interface RawResponse {
  status: number;
  data: unknown;
}

async function fetchSend(method: string, path: string, body?: unknown): Promise<RawResponse> {
  let res: Response;
  try {
    res = await fetch(BASE + path, {
      method,
      credentials: 'include',
      headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, '서버에 연결하지 못했어요. 잠시 뒤에 다시 시도해 주세요.');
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
  if (status === 401) return '로그인이 필요해요.';
  if (status === 403) return '이 기능을 쓸 권한이 없어요.';
  if (status === 404) return '찾는 내용이 없어요.';
  if (status === 429) return '요청이 너무 많아요. 잠시 뒤에 다시 시도해 주세요.';
  if (status >= 500) return '서버에 문제가 생겼어요. 잠시 뒤에 다시 시도해 주세요.';
  return '요청을 처리하지 못했어요.';
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const { status, data } = USE_MOCK ? await mockSend(method, path, body) : await fetchSend(method, path, body);
  if (status >= 200 && status < 300) return data as T;
  if (status === 401) onUnauthorized?.();
  const message = (data as Partial<ApiErrorBody> | undefined)?.message;
  throw new ApiError(status, typeof message === 'string' && message ? message : defaultMessage(status));
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body),
  patch: <T>(path: string, body?: unknown) => request<T>('PATCH', path, body),
  del: <T>(path: string) => request<T>('DELETE', path),
};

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
  /** 소속 기업. CORP 는 항상 있고, CONSULTANT · ADMIN 은 null */
  org: OrgRef | null;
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
