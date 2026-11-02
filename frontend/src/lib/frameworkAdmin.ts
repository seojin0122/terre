// 관리자 공시 기준 화면(#17)의 판단 규칙. 화면 없이 검사할 수 있게 여기에 둔다.
// 화면 검사는 미리 알려 주는 것뿐이고 최종 판단은 서버(AdminFrameworkService · @Valid)가 한다.

import {
  FRAMEWORK_LIMITS as L,
  type AdminFramework,
  type FrameworkRegisterRequest,
  type FrameworkUpdateRequest,
} from './api';

// 서버(Framework.normalizeCode)와 같은 구분자. Java 정규식 \s 는 ASCII 공백만이라 JS \s(전각 공백 등 포함) 대신 그대로 적는다
const SEPARATORS = /[ \t\n\v\f\r_·]/g;

/** 코드 비교용 키. 공백 · 밑줄(_) · 가운뎃점(·)을 지우고 대문자로. 예: "esrs e4" → "ESRSE4", "___" → "" */
export function normalizeCode(code: string): string {
  return code.replace(SEPARATORS, '').toUpperCase();
}

/** 입력칸 값(문자열 그대로) */
export interface FrameworkForm {
  code: string;
  name: string;
  version: string;
  sort: string;
}

export const EMPTY_FORM: FrameworkForm = { code: '', name: '', version: '', sort: '' };

export type FieldProblem =
  | 'required'
  | 'tooLong'
  | 'codeInvalid'
  | 'codeExists'
  | 'codeConflict'
  | 'sortInvalid';

export type FormProblems = Partial<Record<keyof FrameworkForm, FieldProblem>>;

/** 목록의 한 줄을 수정 폼 값으로. sort 를 모르면(공용 목록으로 받은 경우) 빈칸이라 다시 입력해야 한다 */
export function formOf(f: AdminFramework): FrameworkForm {
  return { code: f.code, name: f.name, version: f.version ?? '', sort: f.sort == null ? '' : String(f.sort) };
}

/** 0 이상 정수 문자열인지(서버 Integer 상한까지). 소수 · 음수 · 지수 표기 · 빈칸은 아니다 */
function sortValue(text: string): number | null {
  const t = text.trim();
  if (!/^\d+$/.test(t)) return null;
  const n = Number(t);
  return n <= L.sortMax ? n : null;
}

/**
 * 보내기 전에 화면이 막는 것. 값은 앞뒤 공백을 자른 뒤 본다(보낼 때도 자른 값을 보낸다).
 * mode 가 'update' 면 code 는 바꿀 수 없으므로 보지 않는다. list 는 지금 화면에 있는 목록(못 받았으면 중복 검사를 건너뛴다)
 */
export function formProblems(form: FrameworkForm, mode: 'register' | 'update', list: AdminFramework[] | undefined): FormProblems {
  const p: FormProblems = {};
  if (mode === 'register') {
    const code = form.code.trim();
    const key = normalizeCode(code);
    if (!code) p.code = 'required';
    else if (code.length > L.code) p.code = 'tooLong';
    else if (!key) p.code = 'codeInvalid';
    else if (list?.some(f => f.code === code)) p.code = 'codeExists';
    else if (list?.some(f => normalizeCode(f.code) === key)) p.code = 'codeConflict';
  }
  const name = form.name.trim();
  if (!name) p.name = 'required';
  else if (name.length > L.name) p.name = 'tooLong';
  if (form.version.trim().length > L.version) p.version = 'tooLong';
  if (!form.sort.trim()) p.sort = 'required';
  else if (sortValue(form.sort) == null) p.sort = 'sortInvalid';
  return p;
}

export const hasProblems = (p: FormProblems) => Object.keys(p).length > 0;

/** 수정 요청 본문. 앞뒤 공백을 자르고, 판이 비면 null. formProblems 가 비었을 때만 부른다 */
export function updateBody(form: FrameworkForm): FrameworkUpdateRequest {
  const version = form.version.trim();
  return { name: form.name.trim(), version: version || null, sort: sortValue(form.sort) ?? 0 };
}

/** 등록 요청 본문. updateBody 와 같은 규칙에 code(앞뒤 공백만 자른 원문)를 더한다 */
export function registerBody(form: FrameworkForm): FrameworkRegisterRequest {
  return { code: form.code.trim(), ...updateBody(form) };
}

/** 등록 폼의 정렬 칸 안내값: 지금 가장 큰 sort + 1. sort 를 모르면 없다 */
export function nextSort(list: AdminFramework[] | undefined): number | null {
  if (!list) return null;
  if (!list.length) return 1;
  if (list.some(f => f.sort == null)) return null;
  return Math.min(Math.max(...list.map(f => f.sort ?? 0)) + 1, L.sortMax);
}
