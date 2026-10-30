import type { IndustryMapping } from './api';

const record = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null && !Array.isArray(value);
const text = (value: unknown): value is string => typeof value === 'string' && value.trim().length > 0;

/** 잘못된 응답을 자동 연결로 해석하거나 후보 일부만 버리지 않는다. 조회 값은 수정하지 않는다. */
export function mappingState(value: unknown): 'missing' | 'invalid' | 'ready' {
  if (value == null) return 'missing';
  if (!record(value) || value.edition !== 'ISIC Rev.5' || !Array.isArray(value.candidates)
    || !value.candidates.every(c => record(c) && text(c.code) && text(c.title))) return 'invalid';
  const codes = value.candidates.map(c => c.code);
  if (new Set(codes).size !== codes.length) return 'invalid';
  const validStatus = value.status === 'AUTO_MAPPED'
    ? codes.length === 1 && value.mappedCode === codes[0] && value.requiresActivityDetail === false
    : value.status === 'REQUIRES_ACTIVITY_DETAIL'
      ? codes.length >= 2 && value.mappedCode === null && value.requiresActivityDetail === true
      : value.status === 'UNMAPPED' && codes.length === 0 && value.mappedCode === null && value.requiresActivityDetail === false;
  const p = value.provenance;
  return validStatus && record(p) && Number.isSafeInteger(p.versionId) && Number(p.versionId) > 0 && text(p.label)
    && text(p.fileSha256) && record(p.sources) && Object.values(p.sources).every(text) ? 'ready' : 'invalid';
}

export const MAPPING_STATUS: Record<IndustryMapping['status'], string> = {
  AUTO_MAPPED: '자동 연결',
  REQUIRES_ACTIVITY_DETAIL: '사업활동 확인 필요',
  UNMAPPED: '연결 자료 없음',
};
