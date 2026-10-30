// 관리자 ISIC5 연계 화면(#128)의 판단 규칙. 화면 없이 검사할 수 있게 여기에 둔다.

import { ApiError, ISIC5_MAPPING_MAX_BYTES, type IndustryMappingUpload, type IndustryMappingVersion } from './api';

export type FileProblem = 'required' | 'notXlsx' | 'tooBig';

/** 보내기 전에 화면이 막는 것만 본다. 내용 검증은 서버가 한다 */
export function fileProblem(f: { name: string; size: number } | null): FileProblem | null {
  if (!f) return 'required';
  if (!f.name.toLowerCase().endsWith('.xlsx')) return 'notXlsx';
  if (f.size > ISIC5_MAPPING_MAX_BYTES) return 'tooBig';
  return null;
}

/**
 * 적용 요청(apply=true)의 결과. 같은 파일이면 서버가 새 버전 대신 기존 versionId 를 돌려주므로 적용 전 이력과 비교해 나눈다.
 * before 가 없으면(이력을 못 받은 채 적용) 새 버전인지 알 수 없어 applied 로 둔다
 */
export type ApplyOutcome =
  | { kind: 'new' | 'sameActive' | 'sameRestored' | 'applied'; versionId: number }
  | { kind: 'rejected' }
  | { kind: 'notApplied' };

export function applyOutcome(res: IndustryMappingUpload, before: IndustryMappingVersion[] | undefined): ApplyOutcome {
  if (res.applied && res.versionId != null) {
    const versionId = res.versionId;
    if (!before) return { kind: 'applied', versionId };
    const known = before.find(v => v.id === versionId);
    if (!known) return { kind: 'new', versionId };
    return { kind: known.active ? 'sameActive' : 'sameRestored', versionId };
  }
  return res.valid ? { kind: 'notApplied' } : { kind: 'rejected' };
}

/**
 * 적용 · 활성화 요청이 실패했을 때 서버에 반영되지 않았다고 볼 수 있는지.
 * 4xx 는 서버가 쓰기 전에 거절했거나 트랜잭션을 되돌린 응답이다. 연결 끊김(0) · 5xx · 응답 모양이 틀린 경우는
 * 서버가 이미 반영한 뒤 응답만 잃었을 수 있어 결과를 모른다(이때 화면은 "바뀌지 않았다"고 말하지 않는다)
 */
export function failureIsKnown(err: unknown): boolean {
  return err instanceof ApiError && err.status >= 400 && err.status < 500;
}
