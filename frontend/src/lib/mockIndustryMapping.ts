import type { IndustryMapping } from './api';

/** 개발용 합성 후보. 회사 원본·공식 매핑을 복제하거나 실제 업종 연결이라고 주장하지 않는다. */
export function mockIndustryMapping(code: string): IndustryMapping {
  const count = code === '99999' ? 0 : code === '99998' ? 19 : code === '01110' ? 3 : 1;
  const candidates = Array.from({ length: count }, (_, i) => ({ code: String(9001 + i), title: `합성 국제 업종 ${i + 1}` }));
  return {
    edition: 'ISIC Rev.5', status: count === 0 ? 'UNMAPPED' : count === 1 ? 'AUTO_MAPPED' : 'REQUIRES_ACTIVITY_DETAIL',
    mappedCode: count === 1 ? candidates[0].code : null, requiresActivityDetail: count > 1, candidates,
    provenance: { versionId: 1, label: '합성 연결 자료 v1', fileSha256: 'a'.repeat(64), sources: {
      ksic: '합성 KSIC Rev.11 기준 / 시행일 2024-07-01',
      isic: '합성 ISIC Rev.5 기준',
      correspondence: '합성 Rev.4 → Rev.5 대응표 / 2025-01-17 업데이트',
      method: '합성 KSIC Rev.11 → ISIC Rev.4 → ISIC Rev.5 / Terre 2.0 파생 연계 자료',
    } },
  };
}
