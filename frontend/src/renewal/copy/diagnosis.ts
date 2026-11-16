// 진단 화면 안내 문구: 확인 우선 그룹 규칙, 예전 기준 진단, 업종 다시 고르기, 사업장 영역 그리기

import type { PriorityRuleNums } from '../lib/api';

/** 그룹을 정하는 방법(짧게). 진단 결과 · 매트릭스 · 홈에 같이 쓴다 */
export const RULE_NOTE = '압력 수준 × 위치 민감도로 그룹을 정합니다. 서로 다른 압력끼리 순위를 매기지 않습니다.';

/** 그룹 기준 숫자까지 넣은 설명 */
export const ruleDetail = (r: PriorityRuleNums) =>
  `압력 점수(매우 높음 5~매우 낮음 1)와 위치 점수(높음 3, 보통 2, 낮음 1)를 곱합니다. 결과가 ${r.firstMin} 이상이면 우선 확인, ${r.checkMin} 이상이면 확인, 그보다 작으면 참고입니다. `
  + `위치 민감도가 데이터 없음이면 압력 점수만으로 정합니다. ${r.noLocationFirstMin} 이상이면 우선 확인, ${r.noLocationCheckMin} 이상이면 확인이며, "위치 미반영"으로 표시합니다.`;

export const LEGACY_DIAG = '이전 기준으로 저장된 진단입니다. 현재 기준의 결과를 확인하려면 다시 진단하세요.';
export const SPECIES_GRADE_CHANGED = '저장된 진단의 보호등급이 현재 기준표와 다릅니다. 다시 진단하면 현재 기준이 반영됩니다.';
export const LEGACY_INDUSTRY = '한국표준산업분류(KSIC)에서 업종을 다시 선택하세요';
export const LEGACY_INDUSTRY_DESC = '이전 업종 목록으로 등록된 사업장입니다. 현재 기준으로 진단하려면 업종을 다시 선택해야 합니다.';

export const NO_ISSUE = '이 업종에 해당하는 이슈가 없습니다. 이슈와 연결된 압력이 모두 "연관 없음"입니다.';

/** 사업장 위치·영역 */
export const AREA_HINT = '영역을 그린 뒤 면적을 비워 두면 그린 영역의 면적으로 저장합니다.';
export const DRAW_HINT = '지도에서 꼭짓점을 3개 이상 지정한 뒤 "완료"를 누르세요. 경계선이 서로 교차하지 않도록 지정하세요.';
export const POINT_HINT = '지역을 검색한 뒤 지도에서 사업장 위치를 선택하세요.';
export const CIRCLE_HINT = '원의 중심을 선택한 뒤 둘레에 해당하는 위치를 한 번 더 선택하세요.';
export const POINT_OVER_AREA = '점으로 지정하면 그린 영역은 지워집니다.';

/** 업종 고르기 */
// 입력칸 안내문이라 칸 폭(등록 창 오른쪽 열)에 한 줄로 들어가는 길이로 둔다. 영문 · ISIC 검색 안내는 결과 없음 문구에 있다
export const IND_SEARCH_HINT = '업종명이나 KSIC 코드로 검색 (예: 시멘트, 10110)';
export const IND_NONE = '검색 결과가 없습니다. 다른 업종명이나 5자리 KSIC 코드로 다시 검색하세요. 영문 검색은 ISIC와 ENCORE 활동명을 기준으로 합니다.';
export const ENERGY_SELECT_HINT = '발전원을 고르면 그 발전원의 압력 수준으로 진단합니다.';
export const ENERGY_AUTO_NOTE = '이 업종은 발전원이 정해져 있어 그 발전원의 압력 수준으로 진단합니다.';
