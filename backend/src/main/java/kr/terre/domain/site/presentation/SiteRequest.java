package kr.terre.domain.site.presentation;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import kr.terre.domain.site.application.SiteCommand;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import tools.jackson.databind.JsonNode;

/**
 * POST /sites, PUT /sites/{id} 요청 본문. frontend/src/lib/api.ts 의 SiteBody 와 JSON 이름이 같다.
 * lat · lng 를 double 이 아닌 Double 로 받는 이유: 칸이 빠졌을 때 0.0 으로 채워지지 않고 null 로 남아 "비어 있음"을 알 수 있다.
 * 위치 규칙: 영역(boundary)이 있으면 위치는 서버가 영역 안의 점으로 계산하므로 lat · lng 를 비워도 된다.
 * 영역이 없으면 lat · lng 가 꼭 있어야 한다(toCommand 에서 확인). 범위 검사(@DecimalMin · @DecimalMax)는 값이 있을 때만 적용된다.
 */
public record SiteRequest(
		@NotBlank(message = "사업장 이름을 입력해 주세요.")
		@Size(max = 200, message = "사업장 이름은 200자 이하여야 합니다.")
		String name,
		@DecimalMin(value = "-90", message = "위도는 -90~90 범위여야 합니다.")
		@DecimalMax(value = "90", message = "위도는 -90~90 범위여야 합니다.")
		Double lat,
		@DecimalMin(value = "-180", message = "경도는 -180~180 범위여야 합니다.")
		@DecimalMax(value = "180", message = "경도는 -180~180 범위여야 합니다.")
		Double lng,
		@Size(max = 40, message = "업종 코드는 40자 이하여야 합니다.")
		String industryCode,
		@PositiveOrZero(message = "면적은 0 이상이어야 합니다.")
		BigDecimal areaHa,
		// GeoJSON geometry(Polygon · MultiPolygon) 그대로. 없으면 null
		JsonNode boundary,
		@Size(max = 10, message = "발전원 코드는 10자 이하여야 합니다.")
		String energySource,
		@Size(max = 1000, message = "활동 설명은 1000자 이하여야 합니다.")
		String activityNote,
		@Size(max = 500, message = "공정 설명은 500자 이하여야 합니다.")
		String processText,
		@Size(max = 200, message = "규모 설명은 200자 이하여야 합니다.")
		String scaleText,
		@Size(max = 500, message = "원료 설명은 500자 이하여야 합니다.")
		String materialText,
		// 받기만 하고 쓰지 않는다. 이번 범위는 기업 담당자(CORP)만이라 기업은 요청이 아니라 로그인한 사람의 소속 기업으로 정한다.
		// (컨설턴트 · 관리자가 orgId 로 기업을 고르는 기능은 별도 작업에서 붙인다)
		Long orgId,
		@Pattern(regexp = "[0-9]{2,20}", message = "시도 코드는 2~20자리 숫자 문자열이어야 합니다.")
		String sidoCode,
		@Pattern(regexp = "[0-9]{2,20}", message = "시군구 코드는 2~20자리 숫자 문자열이어야 합니다.")
		String sggCode) {

	public SiteRequest(String name, Double lat, Double lng, String industryCode, BigDecimal areaHa,
			JsonNode boundary, String energySource, String activityNote, String processText, String scaleText,
			String materialText, Long orgId) {
		this(name, lat, lng, industryCode, areaHa, boundary, energySource, activityNote, processText,
				scaleText, materialText, orgId, null, null);
	}

	/**
	 * 요청을 서비스가 받는 SiteCommand 로 바꾼다. 영역 모양이 틀리거나, 영역도 위치도 없으면
	 * 400(INVALID_REQUEST)이 되도록 CustomException 을 던진다.
	 */
	public SiteCommand toCommand() {
		// 1) 영역(GeoJSON)을 도메인 값으로 바꾼다. 영역이 없으면(null) 결과도 null 이다
		SiteBoundary siteBoundary;
		try {
			siteBoundary = GeoJsonBoundaryMapper.toBoundary(boundary);
		} catch (IllegalArgumentException e) {
			// 2) 모양이 틀린 영역(좌표 없음, 고리가 안 닫힘, 범위 밖 등)은 사용자의 잘못이므로 400 + 쉬운 설명으로 바꾼다
			//    (모든 IllegalArgumentException 을 400 으로 바꾸지 않으려고 이 변환 지점에서만 잡는다)
			throw new CustomException(ErrorCode.INVALID_REQUEST, e.getMessage());
		}
		// 3) 영역이 없으면 위치를 계산할 수 없으므로 위도 · 경도가 둘 다 있어야 한다 (하나라도 비면 400)
		//    예: 영역 없음 + lat 37.5 + lng 비어 있음 → 거절. 영역이 있으면 lat · lng 가 비어 있어도 서비스가 영역에서 계산한다
		if (siteBoundary == null && (lat == null || lng == null)) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "지도에서 위치를 찍거나 영역을 그려 주세요.");
		}
		// 4) 명령을 만든다. lat · lng 는 Double 그대로 넘겨 비어 있음(null)을 서비스가 알 수 있게 한다
		return new SiteCommand(name, lat, lng, industryCode, areaHa, siteBoundary, energySource, activityNote,
				processText, scaleText, materialText, sidoCode, sggCode);
	}
}
