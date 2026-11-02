// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 관리자 공시 기준 화면 문구(#17). 화면은 이 데이터를 그리기만 한다(isic5.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import { FRAMEWORK_LIMITS as L } from '../lib/api';
import type { FieldProblem, FrameworkForm } from '../lib/frameworkAdmin';

// 필수 · 길이 문구는 서버 검증 문구(AdminFrameworkRequest)와 같게 둔다. 판은 선택이라 필수 문구가 없다
const REQUIRED: Partial<Record<keyof FrameworkForm, string>> = {
  code: '공시 기준 코드를 입력해 주세요.',
  name: '공시 기준 이름을 입력해 주세요.',
  sort: '정렬 순서를 입력해 주세요.',
};
const TOO_LONG: Partial<Record<keyof FrameworkForm, string>> = {
  code: `공시 기준 코드는 ${L.code}자 이하여야 합니다.`,
  name: `공시 기준 이름은 ${L.name}자 이하여야 합니다.`,
  version: `판(version)은 ${L.version}자 이하여야 합니다.`,
};

export const FRAMEWORK_TEXT = {
  title: '공시 기준',
  desc: '보고서와 첫 설정에서 고를 수 있는 공시 기준을 등록하고 수정합니다. 대조표 · ISIC5 연계와는 따로 관리합니다.',
  retry: '다시 시도',

  // 등록
  registerTitle: '새 공시 기준 등록',
  registerGuide: '코드는 등록한 뒤 바꿀 수 없습니다. 대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 같은 코드로 봅니다.',
  register: '등록',
  registering: '등록 중…',
  registered: (code: string) => `${code} 공시 기준을 등록했습니다.`,
  registerError: '등록하지 못했습니다.',
  registerUnknown: '등록 결과를 확인하지 못했습니다. 목록을 다시 불러와 등록됐는지 확인해 주세요.',

  // 입력칸
  code: '코드',
  name: '이름',
  version: '판(선택)',
  sort: '정렬 순서',
  codePlaceholder: '예: TNFD',
  namePlaceholder: '예: TNFD 권고 공시',
  versionPlaceholder: '예: 2023',
  sortPlaceholder: (next: number | null) => (next == null ? '0 이상 정수' : `예: ${next}`),
  sortHint: '작은 수가 먼저 보입니다.',
  problem: (field: keyof FrameworkForm, p: FieldProblem): string => {
    switch (p) {
      case 'required': return REQUIRED[field] ?? '';
      case 'tooLong': return TOO_LONG[field] ?? '';
      case 'codeInvalid': return '공시 기준 코드에는 공백 · 밑줄(_) · 가운뎃점(·) 말고 다른 글자가 하나 이상 있어야 합니다.';
      case 'codeExists': return '이미 등록된 공시 기준 코드입니다.';
      case 'codeConflict': return '이미 등록된 공시 기준 코드와 대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 등록할 수 없습니다.';
      case 'sortInvalid': return '정렬 순서는 0 이상의 정수여야 합니다.';
    }
  },

  // 목록
  listTitle: '등록된 공시 기준',
  listLoading: '공시 기준을 불러오는 중입니다…',
  listError: '공시 기준 목록을 불러오지 못했습니다.',
  listEmpty: '등록된 공시 기준이 없습니다.',
  listNoSort: '정렬 값을 받지 못해 목록 순서만 보입니다. 수정할 때는 정렬 순서를 다시 입력해 주세요.',
  colCode: '코드',
  colName: '이름',
  colVersion: '판',
  colSort: '정렬',
  none: '—',

  // 수정
  edit: '수정',
  editFor: (code: string) => `${code} 수정`,
  save: '저장',
  saving: '저장 중…',
  cancel: '취소',
  editingCaption: '수정 중 · 코드는 바꿀 수 없습니다.',
  updated: (code: string) => `${code} 공시 기준을 수정했습니다.`,
  updateError: '수정하지 못했습니다.',
  updateUnknown: '수정 결과를 확인하지 못했습니다. 목록을 다시 불러와 수정됐는지 확인해 주세요.',
};
