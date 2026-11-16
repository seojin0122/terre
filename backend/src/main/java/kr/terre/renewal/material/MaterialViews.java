package kr.terre.renewal.material;

import java.math.BigDecimal;
import java.util.List;

/** 사업장 자료 API 의 요청 · 응답 모양 */
public final class MaterialViews {

    private MaterialViews() {
    }

    /** 나눠 올린 파일의 표와 그 파일의 역할(ORIGINAL · SOURCE_XLSX · VIEW_PDF) */
    public record FileRef(String token, String role) {
    }

    /** 등록과 재업로드. 재업로드에서 빠진 기준 값은 지금 값을 이어 쓰고, keepFileIds 로 지금 파일을 남긴다 */
    public record MaterialRequest(String kind, Integer reportYear, Integer surveyRound, String surveyScope, String referenceDate,
                                  List<FileRef> files, List<Long> keepFileIds, String title) {
        public MaterialRequest(String kind, Integer reportYear, Integer surveyRound, String surveyScope, String referenceDate,
                               List<FileRef> files, List<Long> keepFileIds) {
            this(kind, reportYear, surveyRound, surveyScope, referenceDate, files, keepFileIds, null);
        }
    }

    public record ReferenceRequest(Integer reportYear, Integer surveyRound, String surveyScope, String referenceDate) {
    }

    public record ConsultantProject(long id, String regionName, String startMonth, String consultantName) {}

    public record ConsultantShare(long revisionId, Long projectId, List<ConsultantProject> projects) {}

    public record ConsultantShareRequest(long revisionId, Long projectId) {}

    public record SurveyRowRequest(String item, String period, String baselinePeriod, String baselineValue, String currentValue, String unit, String criterion,
                                   String criterionMet, String issueCause, String actionTaken, String method, Long sourceFileId, Integer sourcePage) {
    }

    /** 한 묶음의 확인 전 값을 모두 확인 */
    public record SectionConfirmRequest(String section) {
    }

    /** action: CONFIRM 확인 · CORRECT 고침 · EXCLUDE 제외 · RESET 확인 전으로 */
    public record ValueReviewRequest(String action, String state, String text) {
    }

    public record ReviewCounts(int total, int unreviewed, int confirmed, int corrected, int excluded) {
    }

    public record MaterialSummary(long id, long siteId, String siteName, long orgId, String orgName, String kind, int revisionNo,
                                  Integer reportYear, Integer surveyRound, String surveyScope, String referenceDate,
                                  String status, String extractMessage, String mappingVersion, int fileCount, long sizeBytes,
                                  ReviewCounts counts, int surveyRows, String createdAt, String title) {
    }

    public record FileRow(long id, String role, String fileName, String mime, long sizeBytes, String sha256, Long uploadId) {
    }

    /** 지금도 이 문서 파일을 근거로 쓰는 공시항목. 지난 판의 연결도 원래 파일 번호를 유지한다. */
    public record EvidenceLink(long indicatorId, String code, String name, String framework, Long siteId, String siteName,
                               long fileId, String pageRef) {
    }

    /** state · text · num 은 지금 값(고쳤으면 고친 값), extracted* 는 원본에서 읽은 그대로의 값 */
    public record ValueRow(long id, String section, String key, String label, String unit, String state, String text, BigDecimal num,
                           String extractedState, String extractedText, BigDecimal extractedNum, String reviewState,
                           Long sourceFileId, String sourceFileName, String sourceSheet, String sourceCell, Integer sourcePage,
                           String reviewedAt) {
    }

    public record SurveyRow(long id, String item, String period, String baselinePeriod, String baselineValue, String currentValue, String unit, String criterion,
                            String criterionMet, String issueCause, String actionTaken, String method, long sourceFileId, String sourceFileName, int sourcePage,
                            String updatedAt) {
    }

    public record RevisionRow(long id, int revisionNo, String status, String extractMessage, boolean current, String createdAt, int fileCount) {
    }

    public record MaterialDetail(MaterialSummary summary, boolean editable, long revisionId, int revisionNo, Integer reportYear, Integer surveyRound,
                                 String surveyScope, String referenceDate, String status, String extractMessage, String mappingVersion,
                                 List<String> extractNotes, List<FileRow> files, List<ValueRow> values, List<SurveyRow> surveyRows,
                                 List<RevisionRow> revisions, List<EvidenceLink> evidenceLinks) {
    }

    /** applied 가 false 면 새 파일을 읽지 못해 지금 값을 그대로 두었다는 뜻이다 */
    public record RegisterResult(MaterialDetail material, boolean applied, String message, List<String> warnings) {
    }

    /** 저장한 원본 Excel 의 그 칸을 다시 읽은 결과 */
    public record ValueSource(long valueId, String fileName, String sheet, String cell, String storedText, String extractedText, boolean matches) {
    }
}
