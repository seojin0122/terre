// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 보고서 화면 문구. 화면은 이 데이터를 그리기만 한다(legal.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import type { EvidenceClass } from '../lib/api';

export const REPORT_TEXT = {
  title: '보고서',
  desc: '공시 기준별로 근거가 얼마나 준비되었는지 보고, 공시 보고서를 만듭니다.',
  tabsLabel: '공시 기준',
  loadError: '불러오지 못했습니다.',
  retry: '다시 시도',
  frameworksLoading: '공시 기준을 불러오는 중…',
  noFrameworks: '공시 기준을 먼저 선택해 주세요.',
  noFrameworksCorp: '설정에서 따를 공시 기준을 고르면 기준별 준비 수준이 보입니다.',
  noFrameworksConsultant: '이 고객사는 아직 공시 기준을 고르지 않았습니다.',
  toSettings: '공시 기준 설정',

  summaryLoading: '준비 수준을 불러오는 중…',
  readinessTitle: '근거 준비 수준',
  // #54 완료 조건: 이 문구는 늘 보인다
  readinessNote: '이 값은 공시 통과 확률이 아니라, 공시 항목별 근거가 얼마나 준비되었는지를 나타냅니다.',
  rateLabel: '대응률',
  rateNone: '—',
  rateNoneLabel: '대응률 없음(지표 없음)',
  met: '충족',
  explained: '설명 완료',
  unmet: '미대응',
  total: '전체',
  explainedNote: '설명 완료는 근거 대신 못 채운 이유(해당 없음 · 측정 불가 · 추정값)를 적은 지표입니다. 대응률에는 넣지 않고 따로 셉니다.',
  noIndicators: '이 공시 기준에는 아직 등록된 지표가 없습니다.',
  updatedAt: '마지막 근거 변경',
  noUpdate: '아직 바뀐 근거가 없습니다.',

  classTitle: '근거 분류',
  classNote: '지표마다 근거를 어디서 얻는지에 따라 나눈 비율입니다. 기업이 아무것도 입력하지 않아도 보입니다.',
  classUnavailable: '근거 분류를 보여 줄 수 없습니다.',
  count: (n: number) => `${n}개`,
};

/** 근거 3분류(indicator.evidence_class). 이 순서대로 막대 · 범례를 그린다 */
export const EVIDENCE_CLASSES: { key: EvidenceClass; name: string; desc: string }[] = [
  { key: 'SECURED', name: '확보 완료', desc: '지도 · 진단에서 이미 나온 근거' },
  { key: 'OBTAINABLE', name: '확보 가능', desc: '공개 자료나 추가 분석으로 채울 수 있는 근거' },
  { key: 'CORP_INPUT', name: '기업 입력', desc: '기업이 직접 자료를 넣어야 하는 근거' },
];
