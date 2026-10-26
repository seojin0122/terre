/**
 * #83 화면용 고정 합성 자료. #81 HTTP 계약·계산 결과가 아니다.
 * 업종/좌표/규모로 그룹을 계산하지 않으며 진단 실행 때 복사해서 스냅샷에 저장한다.
 */
export function mockDiagnosisIssues() {
  return [
    { code: 'SYNTH_WATER', name: '합성 예시 · 물 이용', group: 'FIRST', locked: false,
      pressureLevel: 'H', pressureLevelLabel: '높음', verification: 'PREDICTED', noLocation: false,
      locationNote: '합성 위치 판정 자료입니다.', evidence: ['물 이용 압력: 높음(합성 자료).', '기준 반경에 민감지역이 있는 경우를 가정했습니다.'] },
    { code: 'SYNTH_LAND', name: '합성 예시 · 토지 이용', group: 'CHECK', locked: false,
      pressureLevel: 'M', verification: 'PREDICTED', noLocation: true,
      locationNote: '위치 자료가 없어 위치 민감도를 반영하지 못했습니다.', evidence: ['토지 이용 압력: 보통(합성 자료).'] },
    { code: 'SYNTH_POLLUTION', name: '합성 예시 · 오염', group: 'REFERENCE', locked: false,
      pressureLevel: 'L', verification: 'PREDICTED', noLocation: false,
      evidence: ['오염 압력: 낮음(합성 자료).', '합성 위치 근거: 기준 반경에 민감지역이 없는 경우입니다.'] },
    { code: 'SYNTH_MISSING', name: '합성 예시 · 대조표 자료 없음', group: 'INCALCULABLE', locked: false,
      pressureLevel: 'ND', verification: 'PREDICTED', noLocation: true,
      evidence: ['합성 대조표의 압력 값이 없어 산정하지 못했습니다.'] },
  ];
}
