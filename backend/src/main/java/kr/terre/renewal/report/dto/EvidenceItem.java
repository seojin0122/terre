package kr.terre.renewal.report.dto;

/**
 * 근거항목에 붙은 근거 한 건 (보고서 화면·보고서 파일에 그대로 나간다).
 *
 * @param origin       어디서 만든 근거인지: assessment(진단), manual(기업 입력 · 첨부)
 * @param verification PREDICTED(Potential: 업종 · 위치 기반 값, 미검증 자기 보고) · VERIFIED(Verified: 현장조사 · 공식 문서 · 제3자 검증)
 * @param uploadId     첨부한 근거 파일(없으면 null). /api/v1/uploads/{id}/file 로 내려받는다
 * @param updatedAt    마지막으로 바뀐 때. 화면이 날짜 부분만 잘라 쓰는 문자열이다
 */
public record EvidenceItem(long id, Long siteId, String siteName, String valueText, String sourceKind, String sourceLabel,
                           String confidence, String verification, String fileName, Long uploadId, String origin, String updatedAt,
                           java.math.BigDecimal valueNum, String unit, Long materialId, Long materialFileId,
                           Integer materialRevisionNo, String pageRef) {

    public EvidenceItem(long id, Long siteId, String siteName, String valueText, String sourceKind, String sourceLabel,
                        String confidence, String verification, String fileName, Long uploadId, String origin, String updatedAt,
                        java.math.BigDecimal valueNum, String unit) {
        this(id, siteId, siteName, valueText, sourceKind, sourceLabel, confidence, verification, fileName, uploadId,
                origin, updatedAt, valueNum, unit, null, null, null, null);
    }

    public EvidenceItem(long id, Long siteId, String siteName, String valueText, String sourceKind, String sourceLabel,
                        String confidence, String verification, String fileName, Long uploadId, String origin, String updatedAt) {
        this(id, siteId, siteName, valueText, sourceKind, sourceLabel, confidence, verification, fileName, uploadId, origin, updatedAt, null, null);
    }

    public EvidenceItem withValueText(String text) {
        return new EvidenceItem(id, siteId, siteName, text, sourceKind, sourceLabel, confidence, verification, fileName, uploadId,
                origin, updatedAt, valueNum, unit, materialId, materialFileId, materialRevisionNo, pageRef);
    }
}
