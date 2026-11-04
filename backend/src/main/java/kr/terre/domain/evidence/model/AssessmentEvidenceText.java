package kr.terre.domain.evidence.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/** 진단 시점의 사실만으로 지표별 자동 근거 문장과 가용성을 결정한다. */
public final class AssessmentEvidenceText {

	private static final String MAP_LABEL = "위치 분석: 보호지역 기본 데이터와 종 관측 기록";
	private static final String SITE_LABEL = "사업장 등록 정보(기업이 지도에서 지정)";
	private static final String DIAG_LABEL = "진단: 업종-압력 대조표 × 위치 민감도";
	private static final String METHOD_LABEL = "Terre 진단 방법 · 대조표 버전";

	private AssessmentEvidenceText() {
	}

	public record Facts(String siteName, String industryName, String locationLevel, Double nearestSensitiveAreaM,
			boolean protectedLayerAvailable, boolean speciesPresent, BigDecimal areaHa, String regionCode,
			double lat, double lng, int coreRadiusM, List<String> pressures, List<String> firstIssues,
			List<String> checkIssues, String tableLabel) {
	}

	public static GeneratedAssessmentEvidence generate(long indicatorId, String code, String name, String rule,
			String mvpScope, Facts facts) {
		// 면적을 요구하는 지표와 위치 자료가 모자란 지표는 과거 자동 근거를 남기지 않는다.
		if ("site".equals(rule) && facts.areaHa() == null || "map".equals(rule)
				&& !mapAvailable(code, name, mvpScope, facts)) {
			return null;
		}
		return switch (rule) {
			case "map" -> new GeneratedAssessmentEvidence(indicatorId,
					locationMetric(code, name) && !layerConditional(mvpScope)
							? siteText(facts) + " / " + mapText(facts) : mapText(facts),
					"MAP", MAP_LABEL, "HIGH", "PREDICTED", "SECURED");
			case "site" -> new GeneratedAssessmentEvidence(indicatorId, siteText(facts), "MAP", SITE_LABEL,
					"HIGH", "PREDICTED", "SECURED");
			case "diag" -> diagEvidence(indicatorId, name, facts);
			default -> null;
		};
	}

	private static GeneratedAssessmentEvidence diagEvidence(long id, String name, Facts facts) {
		String indicatorName = name == null ? "" : name;
		if (indicatorName.contains("방법") || indicatorName.contains("절차")) {
			return new GeneratedAssessmentEvidence(id, methodText(facts), "DIAG", METHOD_LABEL,
					"HIGH", "PREDICTED", "SECURED");
		}
		return new GeneratedAssessmentEvidence(id,
				indicatorName.contains("우선순위") ? priorityText(facts) : diagText(facts),
				"DIAG", DIAG_LABEL, "MEDIUM", "PREDICTED", "SECURED");
	}

	private static boolean mapAvailable(String code, String name, String scope, Facts facts) {
		if (layerConditional(scope)) {
			return facts.protectedLayerAvailable();
		}
		if (areaAndDistanceMetric(code, name)) {
			return facts.areaHa() != null && facts.protectedLayerAvailable();
		}
		if (locationMetric(code, name)) {
			return facts.protectedLayerAvailable() || locationKnown(facts);
		}
		return locationKnown(facts);
	}

	private static boolean locationKnown(Facts facts) {
		return "HIGH".equals(facts.locationLevel()) || "MID".equals(facts.locationLevel())
				|| "LOW".equals(facts.locationLevel());
	}

	private static boolean layerConditional(String scope) {
		return scope != null && scope.contains("레이어") && scope.contains("등록");
	}

	private static boolean areaAndDistanceMetric(String code, String name) {
		return "TNFD-MTB-1".equals(code) || name != null && name.contains("면적") && name.contains("위치 기반 지표");
	}

	private static boolean locationMetric(String code, String name) {
		return areaAndDistanceMetric(code, name) || "CDSB적용지침-REQ-04-1".equals(code)
				|| name != null && name.contains("위치 기반") && name.contains("지표");
	}

	private static String mapText(Facts facts) {
		String distance = facts.nearestSensitiveAreaM() == null ? "보호지역 거리 자료 없음"
				: facts.nearestSensitiveAreaM() == 0 ? "보호지역 안" : "가장 가까운 보호지역 약 "
						+ Math.round(facts.nearestSensitiveAreaM()) + "m";
		String species = facts.speciesPresent() ? "보호종 양성 관측 있음" : "보호종 양성 관측 확인 안 됨";
		return facts.siteName() + " 위치 민감도 " + facts.locationLevel() + ": " + distance + " · " + species
				+ " (반경 " + facts.coreRadiusM() / 1000.0 + " km 분석)";
	}

	private static String siteText(Facts facts) {
		String area = facts.areaHa() == null ? "면적 자료 없음" : "면적 "
				+ facts.areaHa().stripTrailingZeros().toPlainString() + " ha";
		return String.format(Locale.ROOT, "%s: %s · %.4f N %.4f E · %s", facts.siteName(),
				facts.regionCode() == null ? "행정구역 정보 없음" : facts.regionCode(), facts.lat(), facts.lng(), area);
	}

	private static String diagText(Facts facts) {
		return facts.siteName() + "(" + (facts.industryName() == null ? "업종 정보 없음" : facts.industryName())
				+ "): 압력 수준 " + list(facts.pressures())
				+ " / 우선 확인 이슈 " + list(facts.firstIssues()) + " · 확인 이슈 " + list(facts.checkIssues())
				+ " (업종-압력 대조표 기반 값 · Potential)";
	}

	private static String methodText(Facts facts) {
		return "업종-압력 대조표 " + facts.tableLabel() + "의 압력 수준과 사업장 위치 민감도(반경 "
				+ facts.coreRadiusM() / 1000.0 + " km)를 결합해 확인 우선 그룹을 판정합니다.";
	}

	private static String priorityText(Facts facts) {
		return facts.siteName() + ": 우선 확인 " + list(facts.firstIssues()) + " / 확인 "
				+ list(facts.checkIssues()) + " (위치 민감도 " + facts.locationLevel() + ")";
	}

	private static String list(List<String> values) {
		return values.isEmpty() ? "없음" : String.join(", ", values);
	}
}
