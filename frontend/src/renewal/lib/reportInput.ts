/** 숫자 근거는 단위와 분리한다. 기존 숫자·단위 문자열은 읽을 때만 분리하고 서버 기록은 저장 전까지 유지한다. */
export function numberDraft(valueNum: number | null | undefined, unit: string | null | undefined, legacy: string | null | undefined) {
  if (valueNum != null) return { number: String(valueNum), unit: unit ?? '' };
  const match = /^([-+]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)\s*([^\d\s.,].*)?$/.exec((legacy ?? '').trim());
  return match ? { number: match[1].replaceAll(',', ''), unit: match[2] ?? '' } : { number: '', unit: '' };
}

export function numericValue(text: string): number | null {
  const value = text.trim();
  if (!/^[-+]?\d{1,14}(?:\.\d{1,4})?$/.test(value)) return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

export const UPLOAD_EXTENSIONS = ['csv', 'xlsx', 'pdf', 'doc', 'docx'];
export const MAX_UPLOAD_BYTES = 30 * 1024 * 1024;
export function uploadProblem(file: Pick<File, 'name' | 'size'>): string | null {
  if (!UPLOAD_EXTENSIONS.includes(file.name.split('.').at(-1)?.toLowerCase() ?? '')) return 'CSV, XLSX, PDF 또는 Word(DOC, DOCX) 파일을 선택하세요.';
  if (file.size <= 0) return '빈 파일은 첨부할 수 없습니다.';
  if (file.size > MAX_UPLOAD_BYTES) return '30MB 이하의 파일을 첨부하세요.';
  return null;
}
