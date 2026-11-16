import type { Brief } from './docai';

/** AI가 끝나도 글자 읽기·원문 대조가 남으면 아직 진행 중인 작업이다. */
export const notificationBusy = (job: Brief) =>
  job.status === 'QUEUED' || job.status === 'RUNNING' || job.ocrPending > 0 || job.imageOnly > 0;

/** 지켜보던 번호도 현재 목록 안에서만 기억한다. 문서별 분석 이력은 서버에 그대로 남는다. */
export const watchedJobs = (previous: Set<number>, jobs: Brief[]) =>
  new Set(jobs.filter(job => previous.has(job.id) || notificationBusy(job)).map(job => job.id));
