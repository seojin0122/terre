package kr.terre.domain.report.model;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/** 현재 지표 정의와 근거 출처로 충족에 쓸 수 있는 한 줄인지 판정한다. 근거 분류와 신뢰도는 별개다. */
public final class EvidenceQualification {

	private static final Pattern NUMBER = Pattern.compile("^[-+]?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?\\s*([^\\d\\s.,].*)?$");

	private EvidenceQualification() {
	}

	public static boolean qualifies(String rule, String inputType, String originKey, boolean current,
			String valueText, BigDecimal valueNum, Long uploadId) {
		// 자동 근거의 입력 버전이 달라졌다면 저장 당시 내용으로 현재 상태를 채우지 않는다.
		if (!current) {
			return false;
		}
		return switch (rule) {
			case "map", "diag", "site" -> "assessment".equals(originKey)
					&& valueText != null && !valueText.isBlank();
			case "corp" -> "manual".equals(originKey) && validManual(inputType, valueText, valueNum, uploadId);
			case "monitor" -> originKey != null && originKey.startsWith("monitoring:");
			default -> false;
		};
	}

	private static boolean validManual(String inputType, String valueText, BigDecimal valueNum, Long uploadId) {
		boolean text = valueText != null && !valueText.isBlank();
		return switch (inputType == null ? "text" : inputType) {
			case "number" -> valueNum != null || text && NUMBER.matcher(valueText.trim()).matches();
			case "file" -> uploadId != null;
			default -> text || uploadId != null;
		};
	}
}
