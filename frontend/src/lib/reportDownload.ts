import type { ReportExport } from './api';

/** 완료된 서버 파일만 받는다. 실패 시 호출부의 수동 다운로드 링크를 유지한다. */
export async function downloadReportSnapshot(snapshot: ReportExport, isLive: () => boolean = () => true) {
  if (snapshot.status !== 'DONE' || !snapshot.downloadUrl) throw new Error('준비된 파일이 없습니다.');
  const response = await fetch(snapshot.downloadUrl, { credentials: 'include' });
  if (!response.ok) throw new Error('파일을 내려받지 못했습니다.');
  const contentType = response.headers.get('content-type') ?? '';
  if (/text\/html|application\/json/i.test(contentType)) throw new Error('파일 응답을 확인하지 못했습니다.');
  const blob = await response.blob();
  if (!blob.size) throw new Error('빈 파일을 받았습니다.');
  if (!isLive()) return;
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = snapshot.fileName || `Terre_${snapshot.framework}.${snapshot.format.toLowerCase()}`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
