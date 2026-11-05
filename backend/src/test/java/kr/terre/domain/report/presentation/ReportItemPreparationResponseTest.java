package kr.terre.domain.report.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kr.terre.domain.report.application.ReportItemQueryService.Item;
import kr.terre.domain.report.application.ReportItemQueryService.SiteView;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ReportItemPreparationResponseTest {

	@Test
	void 기존_상태와_사업장_목록을_유지하며_준비자료_메타를_JSON에_더한다() throws Exception {
		Item item = new Item(3L, "S-D", "사업장 위치", "전략", "SECURED", "사업장 좌표와 주변 보호지역",
				"S-D", "위치", "L", "map", false, Status.OPEN, null, null,
				List.of(new SiteView(7L, "선택 사업장", Status.OPEN, null, null)), "map", "Terre 위치 분석", "MVP · 지도");

		var mapper = JsonMapper.builder().build();
		var json = mapper.readTree(mapper.writeValueAsString(ReportItemResponse.from(item)));

		assertThat(json.path("id").asLong()).isEqualTo(3L);
		assertThat(json.path("requiredData").asString()).isEqualTo("사업장 좌표와 주변 보호지역");
		assertThat(json.path("status").asString()).isEqualTo("unmet");
		assertThat(json.at("/sites/0/siteId").asLong()).isEqualTo(7L);
		assertThat(json.at("/sites/0/status").asString()).isEqualTo("unmet");
		assertThat(json.path("rule").asString()).isEqualTo("map");
		assertThat(json.path("supplyChannel").asString()).isEqualTo("Terre 위치 분석");
		assertThat(json.path("mvpScope").asString()).isEqualTo("MVP · 지도");
		assertThat(json.path("siteScoped").asBoolean()).isFalse();
	}
}
