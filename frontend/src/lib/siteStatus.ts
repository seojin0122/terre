import type { Site } from './api';
const LEVEL: Record<string, string> = { HIGH: '높음', MID: '보통', LOW: '낮음', ND: '데이터 없음' };
/** 응답에 실제 저장된 요약이 있을 때만 판정을 표시한다. 시각이 없는 응답으로 미진단과 과거 진단을 추정하지 않는다. */
export function siteStatusText(s: Pick<Site, 'locationLevel' | 'priorityFirst' | 'priorityCheck'>) {
  if (s.priorityFirst == null || s.priorityCheck == null) return '진단 상태 확인 필요';
  return `위치 ${LEVEL[s.locationLevel ?? 'ND'] ?? '데이터 없음'} · 우선 확인 ${s.priorityFirst} · 확인 ${s.priorityCheck}`;
}
