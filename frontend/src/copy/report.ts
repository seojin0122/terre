// TODO(문구 검토): 초안. 팀 확인 전에는 확정 아님
// 보고서 화면 문구. 화면은 이 데이터를 그리기만 한다(legal.ts 와 같은 방식).
// 말투: 문장은 ~합니다, 요청은 ~해 주세요. 버튼 · 이름표는 짧은 명사형

import type { EvidenceClass, EvidenceSource, EvidenceVerification, ExplanationKind, ItemStatus, ReportFormat } from '../lib/api';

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

  // 공시 기준 바꾸기(기능명세 F-19 · 화면명세서 S-16 ②). 기업 담당자에게만 보인다
  changeFrameworks: '공시 기준 바꾸기',
  changeTitle: '공시 기준 바꾸기',
  changeNote: '보고서에서 볼 공시 기준을 하나 이상 골라 주세요. 기업 전체에 함께 적용됩니다.',
  changeLegend: '따를 공시 기준',
  changeMany: '여러 개 고를 수 있습니다',
  changeListLoading: '공시 기준 목록을 불러오는 중…',
  changeListError: '공시 기준 목록을 받지 못했습니다.',
  changeRequired: '하나 이상 골라 주세요.',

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
  verification: '신뢰도',
  attachedFile: '첨부 파일',

  // 펼친 항목 아래 버튼(#82)
  actionEvidence: '근거 입력',
  cancel: '취소',
  save: '저장',
  saving: '저장 중…',
  saveError: '저장하지 못했습니다.',
  optional: '선택',

  // 근거 입력 창(화면명세서 S-17)
  evidenceTitle: '근거 입력',
  evidenceGuide: '입력 안내',
  noGuide: '이 근거항목에는 아직 입력 안내가 없습니다.',
  evidenceText: '근거 내용',
  evidenceTextPlaceholder: '근거가 되는 사실이나 값을 적어 주세요.',
  evidenceNumber: '값',
  evidenceNumberRequired: '숫자 값을 적어 주세요. 첨부 파일만으로는 숫자 값을 대신할 수 없습니다.',
  evidenceUnit: '단위',
  evidenceUnitPlaceholder: '예: ㎥, ha, 톤',
  evidenceFile: '근거 파일',
  evidenceFileDescription: '파일 설명 (선택)',
  evidenceFileRequiredLabel: '파일로 제출',
  evidenceFileRequired: '이 항목은 근거 파일을 첨부해 주세요.',
  evidenceClear: '기존 근거 지우기',
  evidenceClearCancel: '삭제 취소',
  evidenceClearPending: '저장하면 기존 근거 내용과 첨부 연결을 지웁니다. 파일 원본은 삭제하지 않습니다.',
  evidenceClearRequired: '기존 근거를 지우려면 ‘기존 근거 지우기’를 선택해 주세요.',
  fileHint: 'PDF 500 MiB 이하 · CSV · XLSX · Word 30 MiB 이하',
  fileCurrent: '지금 첨부',
  fileRemove: '첨부 빼기',
  fileRemovePending: '저장하면 기존 첨부 연결을 뗍니다.',
  fileRemoveCancel: '첨부 빼기 취소',
  fileSelected: '새로 선택',
  fileSelectionCancel: '새 파일 선택 취소',
  fileNotice: '첨부 파일 내용은 자동으로 읽지 않습니다. 파일을 첨부해도 근거의 검증 상태가 자동으로 바뀌지는 않습니다.',
  evidenceEmpty: '근거 내용을 적거나 파일을 첨부해 주세요.',
  numberInvalid: '숫자로 적어 주세요.',
  numberRange: '숫자는 정수 14자리·소수 4자리까지 적어 주세요.',
  numberPrecision: '입력한 숫자의 자릿수를 정확히 저장할 수 없습니다. 자릿수를 줄여 주세요.',
  fileType: 'CSV · XLSX · PDF · Word 파일만 첨부할 수 있습니다.',
  fileSize: 'PDF는 500 MiB 이하, 그 밖의 파일은 30 MiB 이하만 첨부할 수 있습니다.',
  fileEmpty: '빈 파일은 첨부할 수 없습니다.',

  // 못 채운 이유 적기 창(화면명세서 S-18)
  actionExplain: '채우지 못한 이유 적기',
  explainTitle: '채우지 못한 이유 적기',
  explainKind: '못 채운 이유 종류',
  explainNotice: '저장하면 설명 완료로 따로 표시합니다. 대응률의 충족에는 들어가지 않고 전체에는 들어갑니다.',
  estimateNotice: '추정값은 검증 전이므로 Potential로 표시합니다.',
  kindRequired: '못 채운 이유의 종류를 골라 주세요.',
  emptyFields: (names: string[]) => `빈 칸이 있습니다: ${names.join(', ')}. 채운 뒤 저장해 주세요.`,

  // TNFD LEAP 요약(기능명세 F-20 · 화면명세서 S-20). 제목은 늘 보인다(다른 기준과 1:1 대응으로 오해하지 않게)
  leapTitle: 'TNFD 권고안 기준 요약',
  leapNote: 'TNFD의 4단계로 묶어 본 요약이라 다른 공시 기준의 항목과 딱 맞지는 않습니다.',
  leapLoading: 'LEAP 요약을 불러오는 중…',
  leapDisclosures: 'TNFD 공시 항목',
  leapReadiness: '준비 상태',
  leapValues: '확인된 값',
  leapNoDisclosure: '관련 공시 항목이 없습니다.',
  leapNoValue: '데이터 없음',
  leapMet: (met: number, total: number) => `${met} / ${total}개 충족`,
  leapExplained: (n: number) => `설명 완료 ${n}개는 따로 셉니다`,
  leapMore: (n: number) => `외 ${n}개`,

  // 보고서 내보내기(기능명세 F-24 · 화면명세서 S-16 ①). 전체 무료라 결제 · 잠금 문구는 없다
  exportTitle: '내보내기',
  exportScope: '내보낼 범위',
  exportAll: '기업 전체',
  exportFramework: (name: string) => `${name} 기준으로 만듭니다.`,
  exportSitesLoading: '사업장 목록을 불러오는 중…',
  exportSitesError: '사업장 목록을 불러오지 못했습니다.',
  exportSitesFallback: '지금은 기업 전체로만 내보낼 수 있습니다.',
  exportNoSites: '등록된 사업장이 없어 기업 전체로 만듭니다.',
  exportBusyButton: (f: string) => `${f} 만드는 중…`,
  exportRecheckButton: (f: string) => `${f} 상태 다시 확인`,
  exportRequesting: (f: string) => `${f} 만들기를 요청하는 중입니다.`,
  exportQueued: (f: string) => `${f} · 차례를 기다리는 중입니다.`,
  exportRunning: (f: string) => `${f} · 만드는 중입니다.`,
  exportDone: (f: string) => `${f}가 준비되었습니다.`,
  exportDownload: '내려받기',
  // F-24: 내보내는 시점의 값을 고정한다. 그림에는 없지만 다시 받아도 같은 내용인 이유를 알려 준다
  exportFixed: (time: string) => `${time} 기준 값으로 고정한 파일입니다. 다시 내려받아도 같은 내용입니다.`,
  exportFailed: (f: string) => `${f}를 만들지 못했습니다.`,
  exportFailedDefault: '알 수 없는 이유로 만들지 못했습니다.',
  exportRequestError: '내보내기를 요청하지 못했습니다.',
  exportCheckError: '만드는 상태를 확인하지 못했습니다.',
  exportNoLink: '파일 주소를 받지 못했습니다. 다시 만들어 주세요.',
  exportRetry: '다시 만들기',
  exportRecheck: '다시 확인',
};

/** 내보내기 파일 형식(report_snapshot.format). 이 순서대로 버튼을 그린다 */
export const EXPORT_FORMAT_NAME: Record<ReportFormat, string> = {
  PDF: 'PDF 보고서',
  XLSX: 'Excel 근거표',
};

/** TNFD LEAP 단계(indicator.leap_stage). 이 순서대로 그린다 */
export const LEAP_STAGES: { key: string; en: string; name: string }[] = [
  { key: 'L', en: 'Locate', name: '위치 파악' },
  { key: 'E', en: 'Evaluate', name: '의존 · 영향 진단' },
  { key: 'A', en: 'Assess', name: '리스크 · 기회 평가' },
  { key: 'P', en: 'Prepare', name: '대응 · 공시 준비' },
];

/** 못 채운 이유 종류별 설명. 종류 고르기에 같이 보여 준다 */
export const EXPLANATION_KIND_DESC: Record<ExplanationKind, string> = {
  NOT_MATERIAL: '이 기업에는 해당하지 않는 근거항목입니다.',
  NOT_MEASURABLE: '지금은 잴 수 없어, 앞으로 채울 계획을 적습니다.',
  ESTIMATE: '실측값 대신 추정한 값을 적습니다. Potential로 표시합니다.',
};

/** 못 채운 이유 칸. label 은 칸 이름, required 는 비었을 때 문구 */
export const EXPLANATION_FIELDS: Record<'reason' | 'plan' | 'estimateValue' | 'method' | 'assumption', { label: string; placeholder: string; required: string }> = {
  reason: { label: '사유', placeholder: '예: 사업장이 하천과 떨어져 있어 해당하지 않습니다.', required: '사유를 적어 주세요.' },
  plan: { label: REPORT_TEXT.plan, placeholder: '예: 2027년 상반기에 측정 장비를 들일 계획입니다.', required: '개선 계획을 적어 주세요.' },
  estimateValue: { label: '추정값', placeholder: '예: 연 9,800㎥', required: '추정값을 적어 주세요.' },
  method: { label: '산출 방법', placeholder: '예: 같은 업종 평균 취수 원단위 × 연간 생산량', required: '산출 방법을 적어 주세요.' },
  assumption: { label: '가정', placeholder: '예: 올해 생산량이 지난해와 같다고 가정', required: '가정을 적어 주세요.' },
};

/** 근거 신뢰도(evidence.verification). 서버가 정한 값을 그대로 보여 준다 */
export const VERIFICATION_NAME: Record<EvidenceVerification, string> = {
  POTENTIAL: 'Potential · 검증 전',
  VERIFIED: 'Verified · 검증 완료',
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
