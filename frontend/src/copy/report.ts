// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 보고서 화면 문구. 화면은 이 데이터를 그리기만 한다(legal.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import type { EvidenceClass, EvidenceSource, ExplanationKind, ItemStatus } from '../lib/api';

const REPORT_TEXT_UNMET = '미충족';

export const REPORT_TEXT = {
  title: '보고서',
  desc: '공시 기준별로 근거가 얼마나 준비되었는지 보고, 공시 보고서를 만듭니다.',
  tabsLabel: '공시 기준',
  loadError: '불러오지 못했습니다.',
  retry: '다시 시도',
  frameworksLoading: '공시 기준을 불러오는 중…',
  allFrameworks: '첫 설정에서 고른 공시 기준이 없어 전체 공시 기준을 보여 줍니다.',
  noFrameworks: '보여 줄 공시 기준이 없습니다.',

  summaryLoading: '준비 수준을 불러오는 중…',
  readinessTitle: '근거 준비 수준',
  // #54 완료 조건: 이 문구는 늘 보인다
  readinessNote: '이 값은 공시 통과 확률이 아니라, 공시 항목별 근거가 얼마나 준비되었는지를 나타냅니다.',
  rateLabel: '대응률',
  rateNone: '—',
  rateNoneLabel: '대응률 없음(근거항목 없음)',
  met: '충족',
  explained: '설명 완료',
  unmet: REPORT_TEXT_UNMET,
  total: '전체',
  explainedNote: '설명 완료는 근거 대신 못 채운 이유(해당 없음 · 측정 불가 · 추정값)를 적은 근거항목입니다. 충족으로 세지 않고 따로 세며, 전체에는 들어갑니다.',
  noItems: '이 공시 기준에는 아직 등록된 근거항목이 없습니다.',
  updatedAt: '마지막 근거 변경',
  noUpdate: '아직 바뀐 근거가 없습니다.',

  classTitle: '근거 분류',
  classNote: '근거항목마다 근거를 어디서 얻는지에 따라 나눈 비율입니다. 기업이 아무것도 입력하지 않아도 보입니다.',
  classUnavailable: '근거 분류를 보여 줄 수 없습니다.',
  count: (n: number) => `${n}개`,
  // 요약에서 아래 목록의 미충족만 걸러 보기(화면명세서 S-16 ③)
  unmetJump: (n: number) => `${REPORT_TEXT_UNMET} ${n}개 바로 보기`,

  itemsTitle: '공시 항목별 근거',
  itemsNote: '공시 항목마다 근거가 채워졌는지 보여 줍니다. 항목을 펼쳐 근거와 필요한 자료를 확인합니다.',
  itemsLoading: '공시 항목을 불러오는 중…',
  filterLabel: '상태로 거르기',
  filterAll: '전체',
  classFilter: '근거 분류로 좁히기',
  classFilterLabel: '근거 분류로 거르기',
  anyStatus: '모든 상태',
  anyClass: '모든 근거 분류',
  shown: (n: number) => `${n}개 표시`,
  noFilteredItems: '고른 조건에 맞는 근거항목이 없습니다.',
  groupMet: (met: number, total: number) => `${met}/${total} 충족`,
  noDisclosure: '공시 항목 미지정',
  requiredData: '필요한 자료',
  evidence: '근거',
  source: '출처',
  plan: '개선 계획',
  stateLine: { met: '근거 입력 완료', explained: '못 채운 이유 적음', unmet: '근거 필요' } as Record<ItemStatus, string>,
};

/** 근거항목 상태. 이 순서대로 거르기 버튼을 그린다. 이름은 위쪽 요약(충족 · 설명 완료 · 미충족)과 같다 */
export const ITEM_STATUSES: { key: ItemStatus; name: string }[] = [
  { key: 'met', name: REPORT_TEXT.met },
  { key: 'explained', name: REPORT_TEXT.explained },
  { key: 'unmet', name: REPORT_TEXT.unmet },
];

/** 못 채운 이유(indicator_explanation.kind) */
export const EXPLANATION_KIND_NAME: Record<ExplanationKind, string> = {
  NOT_MATERIAL: '해당 없음',
  NOT_MEASURABLE: '측정 불가',
  ESTIMATE: '추정값',
};

/** 입력 방식(indicator.input_type). 항목 배지에 쓴다. 모르는 값이면 배지를 그리지 않는다 */
export const INPUT_TYPE_NAME: Record<string, string> = {
  text: '글 입력',
  number: '숫자 입력',
  file: '파일 첨부',
  csv: 'CSV 올리기',
  map: '지도에서 확보',
  auto: '자동 계산',
};

/** 근거 출처(evidence.source_kind) */
export const EVIDENCE_SOURCE_NAME: Record<EvidenceSource, string> = {
  MAP: '지도',
  DIAG: '자연 진단',
  MANUAL: '직접 입력',
};

/** 근거 3분류(indicator.evidence_class). 이 순서대로 막대 · 범례를 그린다 */
export const EVIDENCE_CLASSES: { key: EvidenceClass; name: string; desc: string }[] = [
  { key: 'SECURED', name: '확보 완료', desc: '지도 · 진단에서 이미 나온 근거' },
  { key: 'OBTAINABLE', name: '확보 가능', desc: '실행 프로젝트 · 모니터링으로 확보할 수 있는 근거' },
  { key: 'CORP_INPUT', name: '기업 입력', desc: '기업이 직접 자료를 넣어야 하는 근거' },
];
