package kr.terre.domain.site.presentation;

import java.math.BigDecimal;
import kr.terre.domain.site.application.SiteView;
import kr.terre.domain.site.model.Site;
import tools.jackson.databind.JsonNode;

/**
 * 사업장 상세 응답. frontend/src/lib/api.ts 의 SiteDetail(= Site + boundary)과 JSON 이름이 같다.
 * SiteDetails 의 모든 칸에 영역(boundary, GeoJSON)을 더했다. 영역이 없으면 boundary 는 null 로 내려간다.
 * 지역은 저장된 대표 위치의 읍면동과 실제 상위 관계다.
 */
public record SiteDetailResponse(long id, long orgId, String orgName, String name, double lat, double lng,
		String regionCode, String regionName, String industryCode, String industryName, String isicCodes, String isicNames,
		boolean multiIsic, String energyMode,
		String energySource, BigDecimal areaHa, boolean hasBoundary, String activityNote, String processText,
		String scaleText, String materialText, JsonNode boundary, IndustryMappingDetails industryMapping,
		String sidoCode, String sidoName, String sggCode, String sggName,
		String locationLevel, Integer priorityFirst, Integer priorityCheck) {

	/** 서비스 결과(사업장 + 기업 이름 + 업종 이름)를 상세 응답으로 바꾼다. 도메인 객체를 그대로 내보내지 않는다. */
	public static SiteDetailResponse from(SiteView view) {
		// 1) 사업장 본체를 꺼낸다
		Site site = view.site();
		var region = view.region();
		// 2) 값을 JSON 이름에 맞춰 옮긴다. 영역은 GeoJSON 으로 바꿔 boundary 에 담는다 (영역이 없으면 toGeoJson 이 null 을 돌려준다)
		//    업종의 처리 방식은 수정 화면의 발전원 선택을 유지하는 데 쓴다.
		return new SiteDetailResponse(site.id(), site.orgId(), view.orgName(), site.name(), site.lat(), site.lng(),
				region == null ? null : region.regionCode(), region == null ? null : region.regionName(),
				site.industryCode(), view.industryName(),
				IsicText.codes(view.isics()), IsicText.names(view.isics()), IsicText.multi(view.isics()),
				view.energyMode() == null ? null : view.energyMode().code(),
				site.energySource(), site.areaHa(), site.boundary() != null, site.activityNote(),
				site.processText(), site.scaleText(), site.materialText(),
				GeoJsonBoundaryMapper.toGeoJson(site.boundary()), IndustryMappingDetails.from(view.industryMapping()),
				region == null ? null : region.sidoCode(), region == null ? null : region.sidoName(),
				region == null ? null : region.sggCode(), region == null ? null : region.sggName(),
				site.locationLevel(), site.priorityFirst(), site.priorityCheck());
	}
}
