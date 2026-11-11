/** 출처 파일의 판을 유지해서 문서와 공시 항목 사이를 이동한다. */
export function documentRevision(value: string | null) {
  if (!value || !/^[1-9]\d*$/.test(value)) return null;
  const n = Number(value);
  return Number.isSafeInteger(n) ? n : null;
}

export function evidenceDocumentUrl(source: { materialId?: number | null; materialFileId?: number | null; materialRevisionNo?: number | null; pageRef?: string | null }) {
  if (!source.materialId || !source.materialFileId || !source.materialRevisionNo) return null;
  const q = new URLSearchParams({ revision: String(source.materialRevisionNo), file: String(source.materialFileId) });
  const page = documentRevision(source.pageRef?.trim().replace(/쪽$/, '') ?? null);
  if (page != null) q.set('page', String(page));
  return `/materials/${source.materialId}?${q}#file-${source.materialFileId}`;
}

export function documentReportUrl(link: { framework: string; indicatorId: number; siteId: number | null }) {
  const q = new URLSearchParams({ fw: link.framework, evidence: String(link.indicatorId) });
  if (link.siteId != null) {
    q.set('site', String(link.siteId));
    q.set('scopeSite', String(link.siteId));
  }
  return `/report?${q}`;
}
