// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 진단 화면 문구. 화면은 이 데이터를 그리기만 한다(report.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import type { PressureLevel } from '../lib/api';

export const DIAGNOSIS_TEXT = {
  title: '진단',
  desc: '업종으로 사업장이 자연에 줄 수 있는 잠재 압력을 봅니다.',
  loadError: '불러오지 못했습니다.',
  retry: '다시 시도',

  consultantLater: '컨설턴트 계정에서는 현재 고객사 진단을 이용할 수 없습니다.',
  pickSite: '진단할 사업장을 골라 주세요.',
  noSites: '아직 등록한 사업장이 없습니다. 지도에서 사업장을 먼저 등록해 주세요.',
  toMap: '지도에서 사업장 등록',
  sitesLoading: '사업장 목록을 받는 중…',

  staleTitle: '예전 진단입니다.',
  staleDefault: '진단한 뒤 사업장 정보가 바뀌었습니다.',
  staleAction: '아래에서 "저장하고 다시 진단"을 누르면 지금 정보로 다시 진단합니다.',

  activityTitle: '사업 활동 정보',
  activityHint: '업종을 확인하고 진단해 주세요.',
  activityHintDone: '업종 · 공정 · 규모 · 원료',
  location: '위치',
  outside: '행정구역 밖(바다 등)',
  process: '주요 공정',
  processPh: '예: 나프타 분해',
  scale: '사업 활동 규모',
  scalePh: '예: 1200.5',
  scaleUnit: '사업 활동 규모 입력 단위',
  scaleHint: '1평 = 3.3058㎡. ㎡ 소수 넷째 자리까지 반올림합니다. 지도 도형 면적(ha)과는 별도입니다.',
  scaleConverted: (value: string) => `사업 활동 규모: ${value} ㎡`,
  scaleLegacy: '기존 규모 기록',
  scaleLegacyHint: '단위 또는 소수 정밀도를 현재 면적 입력 형식으로 옮길 수 없어 원문을 유지합니다. 값을 확인한 경우에만 변경해 주세요.',
  scaleReplace: '면적 규모로 변경',
  scaleKeep: '기존 기록 유지',
  scaleDelete: '기존 기록 지우기',
  scaleDeleteCancel: '삭제 취소',
  scaleDeletePending: '삭제 예정입니다. “저장하고 진단”을 누르면 규모 기록만 지워집니다. 저장 전에는 취소할 수 있습니다.',
  scaleErrors: {
    number: '규모는 0 이상의 숫자로 입력해 주세요. 소수점은 사용할 수 있습니다.',
    tooSmall: '반올림하면 0㎡가 되는 값입니다. 0.0001㎡ 이상의 규모를 입력해 주세요.',
    tooLong: '규모가 저장 가능한 200자를 초과합니다. 값을 확인해 주세요.',
    replacementRequired: '기존 기록을 바꾸려면 면적을 입력해 주세요. 변경하지 않으려면 “기존 기록 유지”를 눌러 주세요.',
  },
  material: '주요 원료',
  materialPh: '예: 나프타 · LPG',
  needIndustry: '업종을 골라 주세요.',
  needEnergy: '발전원을 골라 주세요.',
  saveFailed: '사업장 정보를 저장하지 못했습니다.',
  runFailed: '정보는 저장했지만 진단하지 못했습니다.',
  run: '저장하고 진단',
  rerun: '저장하고 다시 진단',
  running: '진단하는 중…',

  notYet: '아직 진단 전입니다. 사업 활동 정보를 확인하고 "저장하고 진단"을 눌러 주세요.',
  assessLoading: '진단 결과를 받는 중…',
  siteLoading: '사업장 정보를 받는 중…',
  /** 받은 압력 수로(대조표는 13개) */
  pressuresTitle: (n: number) => `잠재 압력 ${n}개`,
  assessedAt: '진단',
  industry: '업종',
  multiIsic: '복수 업종 대응',
  multiIsicHelp: '한국 업종 하나가 국제 업종(ISIC) 여러 개에 걸려 있어, 실제로 하는 일에 따라 압력이 달라질 수 있습니다.',
  multiActivity: '복수 활동 최댓값',
  multiActivityHelp: '업종에 연결된 활동이 여럿이라, 압력마다 가장 높은 값을 썼습니다.',
  energy: '발전원',
  noRank: '압력 수준은 업종으로 정한 잠재 값입니다. 서로 다른 압력끼리 순위를 매기지 않습니다.',
  legendNa: '연관 없음: 이 업종과 관계가 없는 압력입니다. 낮음과 다릅니다.',
  legendNd: '데이터 없음: 대조표에 이 업종의 값이 아직 없는 압력입니다. 낮음이나 0 으로 보지 않습니다.',
  source: '출처',
  issuesTitle: '확인 우선 그룹 · 이슈',
  issuesHint: '그룹별로 확인할 이슈와 근거를 살펴보세요. 같은 그룹 안의 표시 순서는 위험도 순위가 아닙니다.',
  issuesUnavailable: '이 진단의 이슈 결과를 확인할 수 없습니다. 잠재 압력 결과는 위에서 확인할 수 있습니다.',
  issuesEmpty: '이 진단에서 확인할 이슈가 없습니다.',
  issuesIncomplete: '일부 이슈 정보를 표시하지 못했습니다. 표시된 내용만으로 전체 결과를 판단하지 마세요.',
  issuesCount: (n: number) => `${n}건`,
  issuePressure: '압력 수준',
  issueEvidence: '연결 압력 · 위치 근거',
  issueEvidenceMissing: '제공된 근거가 없습니다.',
  issueNoLocation: '위치 미반영',
  issueLocationUnknown: '위치 반영 여부 정보 없음',
  issueConfidenceUnknown: '신뢰도 정보 없음',
  issuePressureUnknown: '수준 정보 없음',
  issueLocked: '세부 내용 잠김',
  issueRestricted: '이 이슈의 상세 내용은 무료 열람 범위에 포함되지 않습니다.',
  issueDetailsRestricted: '이슈의 근거와 신뢰도 세부는 무료 열람 범위에 포함되지 않습니다.',
  issueInquiry: '상담 문의',
  issueInquiryUnavailable: '상담 문의 기능을 준비하고 있습니다. 현재 이 화면에서는 문의를 접수할 수 없습니다.',
  issueInquiryClose: '닫기',
  issueConfidenceHint: 'Potential은 잠재 가능성, Verified는 검증된 근거를 뜻합니다. 잠재 가능성은 사업장의 실제 영향을 확인한 결과와 다릅니다.',
};

export const ISSUE_GROUP_NAME = {
  FIRST: '우선 확인', CHECK: '확인', REFERENCE: '참고', INCALCULABLE: '산정 불가',
};

/** 압력 수준 이름(서버가 이름을 주면 그 이름) */
export const PRESSURE_LEVEL_NAME: Record<PressureLevel, string> = {
  VH: '매우 높음', H: '높음', M: '보통', L: '낮음', VL: '매우 낮음', NA: '연관 없음', ND: '데이터 없음',
};
