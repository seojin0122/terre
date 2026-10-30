// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 관리자 ISIC5 연계 파일 화면 문구(#128). 화면은 이 데이터를 그리기만 한다(projects.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import type { IndustryMapping } from '../lib/api';

const n = (v: number) => v.toLocaleString();

export const ISIC5_TEXT = {
  title: 'ISIC5 연계',
  desc: 'KSIC 업종과 ISIC Rev.5 를 잇는 연계 파일을 검증하고 적용합니다. 압력 대조표 · 공시 기준과는 따로 관리합니다.',
  retry: '다시 시도',

  // ① 파일 검증
  uploadTitle: '연계 파일 검증',
  uploadGuide: '엑셀(.xlsx, 10MiB 이하)을 고르면 먼저 검증만 합니다. 적용하기 전에는 아무것도 바뀌지 않습니다.',
  file: '연계 파일',
  label: '버전 이름(선택)',
  labelPlaceholder: 'KSIC Rev.11–ISIC Rev.5 분류 연계',
  fileRequired: '연계 파일을 골라 주세요.',
  fileNotXlsx: '엑셀(.xlsx) 파일만 올릴 수 있습니다.',
  fileTooBig: '10MiB 이하의 파일만 올릴 수 있습니다.',
  validate: '검증',
  validating: '검증 중…',
  cancel: '취소',
  apply: '적용',
  applying: '적용 중…',
  validateError: '파일을 검증하지 못했습니다.',
  applyError: '적용하지 못했습니다. 현재 적용 상태는 바뀌지 않았습니다.',
  applyRejected: '다시 검증한 결과 오류가 있어 적용하지 않았습니다. 현재 적용 상태는 바뀌지 않았습니다.',
  applyNotApplied: '적용되지 않았습니다. 현재 적용 상태는 바뀌지 않았습니다.',

  // ② 미리보기
  previewBadge: '미리보기 · 아직 적용 안 됨',
  previewInvalidBadge: '검증 실패 · 적용할 수 없음',
  previewNote: '자료 버전 · 기준일 · 출처는 적용하면 버전 이력에 기록됩니다.',
  rowCount: '원본 행',
  industryCount: 'KSIC 업종',
  candidateCount: '후보 연결(중복 제외)',
  autoMappedCount: '단일 후보',
  requiresActivityDetailCount: '복수 후보',
  fileName: '파일',
  fileSha256: '파일 지문(SHA-256)',
  versionLabel: '버전 이름',
  errorsTitle: (count: number) => `오류 ${n(count)}건`,
  errorsCapped: '서버는 오류를 100건까지만 알려 줍니다. 고친 뒤 다시 검증해 주세요.',
  warningsTitle: (count: number) => `주의 ${n(count)}건`,
  filterAll: '전체',
  colCode: 'KSIC',
  colName: '업종',
  colStatus: '상태',
  colCandidates: 'ISIC5 후보',
  colMapped: '연결 코드',
  status: {
    AUTO_MAPPED: '자동 연결',
    REQUIRES_ACTIVITY_DETAIL: '사업활동 확인 필요',
    UNMAPPED: '후보 없음',
  } satisfies Record<IndustryMapping['status'], string>,
  mappedNone: '—',
  noCandidates: '후보 없음',
  multiNote: '복수 후보는 모두 유지합니다. 사업장의 사업활동을 확인하기 전에는 하나로 정하지 않습니다.',
  filteredEmpty: '이 상태의 업종이 없습니다.',
  shown: (shown: number, total: number) => `${n(total)}개 중 ${n(shown)}개`,
  more: '더 보기',

  // 적용 · 활성화 결과
  appliedNew: (id: number) => `새 버전 #${id} 을 적용했습니다.`,
  appliedSameActive: (id: number) => `이미 적용 중인 같은 파일입니다(버전 #${id}). 새 버전을 만들지 않았습니다.`,
  appliedSameRestored: (id: number) => `같은 파일의 기존 버전 #${id} 을 다시 적용했습니다. 새 버전을 만들지 않았습니다.`,
  appliedUnknown: (id: number) => `버전 #${id} 을 적용했습니다.`,
  activated: (id: number) => `버전 #${id} 을 활성화했습니다.`,
  activateError: '활성화하지 못했습니다. 현재 적용 상태는 바뀌지 않았습니다.',

  // ③ 현재 적용 · 이력
  currentTitle: '현재 적용 중',
  currentNone: '아직 적용한 연계 자료가 없습니다.',
  historyTitle: '버전 이력',
  historyLoading: '버전 이력을 불러오는 중…',
  historyError: '버전 이력을 불러오지 못했습니다.',
  historyEmpty: '아직 적용한 연계 자료가 없습니다. 파일을 검증한 뒤 적용해 주세요.',
  colVersion: '버전',
  colUploadedAt: '올린 때',
  colCounts: '단일 · 복수',
  colSha: '지문',
  colAction: '',
  uploadedAt: '올린 때',
  sources: '출처',
  sourceName: {
    ksic: 'KSIC',
    isic: 'ISIC',
    correspondence: '연계표',
    mappingMethod: '연결 방법',
    dataset: '자료',
  } as Record<string, string>,
  activeBadge: '적용 중',
  activate: '활성화',
  activating: '활성화 중…',
  activateFor: (id: number) => `버전 #${id} 활성화`,
  cannotActivate: '복원 불가',
  cannotActivateHint: '복원 자료가 없는 옛 이력이라 조회만 할 수 있습니다.',
  counts: (auto: number, multi: number) => `${n(auto)} · ${n(multi)}`,
};
