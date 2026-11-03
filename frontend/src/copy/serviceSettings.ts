// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 관리자 서비스 설정 화면 문구(#98). 화면은 이 데이터를 그리기만 한다(frameworks.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import { FREE_ISSUE_LIMIT_MAX, type FreeIssueGroup } from '../lib/api';
import { ISSUE_GROUP_NAME } from './diagnosis';

export const SERVICE_SETTINGS_TEXT = {
  title: '서비스 설정',
  desc: '무료 이용 기업이 볼 수 있는 이슈 범위와 역할별로 종 카드에 보일 정보를 정합니다. 저장하면 다음 조회부터 바로 반영됩니다.',
  loading: '설정을 불러오는 중입니다…',
  loadError: '설정을 불러오지 못했습니다.',
  retry: '다시 시도',
  // 서버 status 는 무료 정책과 종 표시 설정 중 하나라도 틀리면 INVALID 라 어느 쪽인지 단정하지 않는다
  invalid: '저장된 설정 일부가 유효하지 않아 종 카드 표시나 무료 기업의 이슈 열람이 제한될 수 있습니다. 아래 값을 확인하고 다시 저장해 주세요.',

  // 무료 열람 범위
  freeTitle: '무료 열람 범위',
  paywall: '무료 기업 열람 제한 사용',
  paywallOff: '꺼 두면 모든 기업이 진단 · 추천 · 보고서의 이슈를 전부 봅니다(기본값).',
  paywallOn: '무료 이용 기업은 고른 그룹에서 순위가 높은 이슈를 정한 건수만큼 봅니다. 나머지 이슈는 잠금으로 보입니다.',
  paywallAlways: '유료 이용 기업과 컨설턴트 · 관리자는 제한과 상관없이 전부 봅니다. 지도의 보호종 카드는 이 설정으로 잠기지 않습니다.',
  paywallStored: '제한을 꺼 두어도 아래 그룹 · 건수는 함께 저장되고, 제한을 켜면 그대로 적용됩니다.',
  groups: '무료로 여는 이슈 그룹',
  groupsHint: '해당 없음 이슈는 무료 범위에 넣지 않습니다.',
  groupName: (g: FreeIssueGroup) => (g === 'ALL' ? '전체 그룹' : ISSUE_GROUP_NAME[g]),
  limit: '무료로 여는 이슈 수',
  limitUnit: '건',
  limitHint: `0 ~ ${FREE_ISSUE_LIMIT_MAX.toLocaleString('ko-KR')} 사이의 정수입니다. 0 이면 무료로 여는 이슈가 없습니다.`,
  problem: {
    groupsRequired: '이슈 그룹을 하나 이상 골라 주세요.',
    limitInvalid: `이슈 수는 0 ~ ${FREE_ISSUE_LIMIT_MAX.toLocaleString('ko-KR')} 사이의 정수로 입력해 주세요.`,
  },

  // 종 정보 표시 항목
  speciesTitle: '종 정보 표시 항목',
  speciesDesc: '종 카드에 보일 분류 정보를 역할마다 고릅니다. 기본은 종 번호 · 국명 · 학명 · 분류군 4개이고, 적재된 국가생물종목록에서 표시를 허용한 항목을 더할 수 있습니다.',
  speciesOrder: '카드에는 이 목록 순서대로 보입니다. 사진 · 멸종위기 등급은 이 설정과 따로 보입니다.',
  speciesLegend: (role: string) => `${role}에게 보일 항목`,
  speciesCount: (n: number) => (n ? `${n}개 선택` : '선택 없음'),
  speciesEmpty: '고른 항목이 없으면 이 역할의 종 카드에 분류 정보가 보이지 않습니다.',
  speciesDefault: '기본 4개로',
  speciesNoCatalog: '고를 수 있는 항목을 받지 못했습니다.',

  // 저장
  save: '저장',
  saving: '저장 중…',
  discard: '변경 취소',
  unchanged: '바뀐 내용이 없습니다.',
  saved: '설정을 저장했습니다. 다음 조회부터 바뀐 설정으로 보입니다.',
  saveError: '저장하지 못했습니다.',
  forbidden: '설정은 시스템 관리자만 바꿀 수 있습니다.',
  saveUnknown: '저장 결과를 확인하지 못했습니다. 설정을 다시 불러왔으니 저장됐는지 확인해 주세요.',
};
