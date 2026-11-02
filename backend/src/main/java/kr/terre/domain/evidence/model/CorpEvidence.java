package kr.terre.domain.evidence.model;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * 기업이 직접 넣는 근거 한 건(글 · 숫자 · 첨부 파일). 지표의 입력 방식(input_type)에 맞는지 검사하고, 충족 여부를 정한다.
 * 새로 넣는 근거는 검증하지 않은 자기 보고라 신뢰도가 예측(Potential)이고, 파일을 붙여도 올라가지 않는다.
 *
 * @param valueText 저장할 글. 숫자 근거면 "숫자 단위" 로 함께 적는다. 비었으면 null
 * @param valueNum  숫자 근거의 값. 아니면 null
 * @param unit      숫자 근거의 단위. 없으면 null
 * @param uploadId  새로 붙일 첨부 파일 번호. 없으면 null
 * @param removeFile 붙여 둔 첨부 파일을 뗄지(새 파일을 주면 새 파일로 바뀐다)
 * @param filled    입력 방식에 맞게 채웠는지(충족). 내용을 모두 비우면 false 라 다시 미충족이 된다
 */
public record CorpEvidence(String valueText, BigDecimal valueNum, String unit, Long uploadId, boolean removeFile,
		boolean filled) {

	/** 충족한 기업 입력 근거의 분류 */
	public static final String CLASS_FILLED = "SECURED";
	/** 아직 입력 방식에 맞게 채우지 못한 기업 입력 근거의 분류 */
	public static final String CLASS_OPEN = "CORP_INPUT";
	/** 기업 입력 근거를 새로 넣을 때의 신뢰도. 검증 전(Potential)이다. 이미 있는 근거를 고칠 때는 바꾸지 않는다 */
	public static final String INITIAL_VERIFICATION = "PREDICTED";

	// 숫자 근거로 받을 수 있는 글: 천 단위 쉼표 · 소수 · 뒤에 붙인 단위를 허용한다(예: "1,200 m³", "3.5t")
	private static final Pattern NUMBER = Pattern.compile("^[-+]?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?\\s*([^\\d\\s.,].*)?$");

	/**
	 * 입력 방식에 맞게 검사해 저장할 근거를 만든다. 맞지 않으면 InvalidEvidenceInputException 이다.
	 *
	 * @param inputType       지표의 입력 방식(text · number · file, 없으면 text 로 본다)
	 * @param currentUploadId 지금 붙어 있는 첨부 파일 번호(없으면 null). 파일을 새로 주지 않아도 남아 있으면 파일이 있는 것이다
	 */
	public static CorpEvidence of(String inputType, String valueText, BigDecimal valueNum, String unit, Long uploadId,
			boolean removeFile, Long currentUploadId) {
		String type = inputType == null ? "text" : inputType;
		// 1) 빈 글 · 단위는 없는 것으로 본다
		String text = blankToNull(valueText);
		String unitText = blankToNull(unit);
		// 2) 숫자 값은 숫자 근거항목에서만 받고, "숫자 단위" 글로도 함께 남긴다(예: 1200, "m³" → "1200 m³")
		if (valueNum != null) {
			if (!"number".equals(type)) {
				throw new InvalidEvidenceInputException("숫자 근거항목에서만 숫자 값을 입력합니다.");
			}
			text = valueNum.toPlainString() + (unitText == null ? "" : " " + unitText);
		} else if (unitText != null) {
			// 2-1) 숫자 없이 단위만 주면 무엇의 단위인지 알 수 없다
			throw new InvalidEvidenceInputException("단위와 함께 숫자 값을 입력해 주세요.");
		}
		// 3) 숫자 근거항목에 숫자가 아닌 글을 주면 거절한다
		if ("number".equals(type) && text != null && !NUMBER.matcher(text).matches()) {
			throw new InvalidEvidenceInputException("숫자로 적어 주세요. 단위는 숫자 뒤에 붙여 써도 됩니다(예: 1,200 m³).");
		}
		// 4) 파일 근거항목은 글만으로는 받지 않는다(새 파일이나 남아 있는 파일이 있어야 한다)
		boolean hasFile = uploadId != null || (currentUploadId != null && !removeFile);
		if ("file".equals(type) && text != null && !hasFile) {
			throw new InvalidEvidenceInputException("이 근거항목은 근거 파일을 첨부해야 합니다.");
		}
		// 5) 입력 방식별 충족: 숫자는 숫자 글, 파일은 파일, 그 밖에는 글이나 파일 하나
		boolean filled = switch (type) {
			case "number" -> text != null;
			case "file" -> hasFile;
			default -> text != null || hasFile;
		};
		return new CorpEvidence(text, valueNum, valueNum == null ? null : unitText, uploadId, removeFile, filled);
	}

	/** 저장할 근거 분류. 충족이면 SECURED, 아니면 CORP_INPUT */
	public String evidenceClass() {
		return filled ? CLASS_FILLED : CLASS_OPEN;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
