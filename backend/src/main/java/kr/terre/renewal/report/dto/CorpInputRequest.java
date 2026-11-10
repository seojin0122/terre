package kr.terre.renewal.report.dto;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;

/**
 * 기업 입력 근거 저장 요청.
 *
 * @param valueText      입력 내용(글 · 숫자). 비우면 그 내용을 지운다
 * @param uploadId       새로 붙일 근거 파일(선택). 비우면 전에 붙인 파일을 그대로 둔다
 * @param removeFile     true 면 붙여 둔 근거 파일을 뗀다(새 파일을 함께 주면 새 파일로 바꾼다)
 * @param materialFileId 근거가 나온 사업장 문서(AI 문서 분석 후보를 초안으로 가져와 저장할 때). 비우면 그대로 둔다
 * @param pageRef        그 문서의 쪽(예: "11쪽")
 */
public record CorpInputRequest(@Size(max = 5000) String valueText, Long uploadId, Boolean removeFile,
                               @Digits(integer = 14, fraction = 4) BigDecimal valueNum, @Size(max = 30) String unit,
                               Long materialFileId, @Size(max = 60) String pageRef) {

    public CorpInputRequest(String valueText, Long uploadId, Boolean removeFile) {
        this(valueText, uploadId, removeFile, null, null, null, null);
    }

    public CorpInputRequest(String valueText, Long uploadId, Boolean removeFile, BigDecimal valueNum, String unit) {
        this(valueText, uploadId, removeFile, valueNum, unit, null, null);
    }

    public boolean removing() {
        return Boolean.TRUE.equals(removeFile);
    }
}
