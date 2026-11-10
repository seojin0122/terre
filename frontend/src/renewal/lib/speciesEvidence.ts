// 진단의 멸종위기 야생생물 관측 기록을 화면 상태로 나눈다. 값은 진단 요약(구조화된 값)에서만 읽고 설명문에서 뽑지 않는다.
// 0 과 데이터 없음을 구분한다: 자료가 있었다고 확인된 진단의 0 만 '기록 없음'이고, 그 밖은 '데이터 없음'이다.

import type { DiagSummary } from './api';
import { coreKm } from './format';

export type SpeciesEvidence =
  | { state: 'noData'; radiusKm: number }
  | { state: 'none'; radiusKm: number }
  /** names 가 count 보다 적으면 일부만 제공된 것이다(종명이 없는 과거 진단 · 무료 이용) */
  | { state: 'records'; radiusKm: number; count: number; names: string[]; verified: number };

export function speciesEvidence(summary: DiagSummary): SpeciesEvidence {
  const radiusKm = coreKm({ summary });
  const count = summary.endangeredWithinCore;
  if (count == null) return { state: 'noData', radiusKm };
  if (count > 0) return { state: 'records', radiusKm, count, names: summary.endangeredSpecies ?? [], verified: summary.endangeredVerified ?? 0 };
  return { state: summary.speciesLayerAvailable === true ? 'none' : 'noData', radiusKm };
}

/**
 * 패널이 대신 보여 주는 근거 문장인지. 숫자 · 종명을 문장에서 읽지 않고, 같은 진단의 값으로 만든 앞부분과 견주기만 한다.
 * 맞지 않으면(문장 형식이 다른 진단) 문장을 그대로 두므로 근거가 사라지지 않는다. 종명을 받지 못한 진단도 문장에 남은 이름이 유일한 값이라 지우지 않는다.
 */
export function isSpeciesSentence(line: string, ev: SpeciesEvidence): boolean {
  if (ev.state !== 'records' || !ev.names.length) return false;
  const text = line.startsWith('위치: ') ? line.slice(4) : line;
  return text.startsWith(`반경 ${ev.radiusKm} km 안에 멸종위기 야생생물 ${ev.count}종 기록이 `)
    || (ev.verified > 0 && text.startsWith(`그중 ${ev.verified}종은 컨설턴트가 검토`));
}
