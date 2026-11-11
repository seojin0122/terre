package kr.terre.renewal.docai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 사후환경영향조사 분석의 대상 항목은 근거 저장 규칙(등록 사업장의 사업장별 항목 · 배출량 제외)과 같은 기준으로 고른다 */
class DocAnalysisPostEiaTargetTest {

    @Test
    void 기업공통_항목은_사후조사_근거로_저장할_수_없다() {
        assertThat(DocAnalysisService.postEiaSaveBlock("TNFD", "TNFD-GovernanceA-1", "이사회 감독", "", false))
                .contains("사업장별 항목");
    }

    @Test
    void 배출량_항목은_사업장별이어도_저장할_수_없다() {
        assertThat(DocAnalysisService.postEiaSaveBlock("TNFD", "TNFD-C2.1-1", "폐수 배출", "", true)).contains("배출량");
        assertThat(DocAnalysisService.postEiaSaveBlock("GRI101", "GRI101-101-6-c-1", "오염물질 배출", "", true)).contains("배출량");
    }

    @Test
    void 고객사가_정한_환경상태_항목은_저장할_수_있다() {
        assertThat(DocAnalysisService.postEiaSaveBlock("GRI101", "GRI-101-7-a-1", "생태계 상태 변화", "배출량 지표로 사용하지 않음", true)).isNull();
        assertThat(DocAnalysisService.postEiaSaveBlock("TNFD", "TNFD-C5.1-1", "생태계 상태 변화", "", true)).isNull();
    }

    @Test
    void 지난_분석의_항목에는_막힌_이유만_붙이고_다른_값은_바꾸지_않는다() throws Exception {
        ObjectMapper json = new ObjectMapper();
        JsonNode defs = json.readTree("""
                [{"id":1,"framework":"TNFD","code":"TNFD-GovernanceA-1","name":"이사회 감독","requirements":"","siteScoped":false},
                 {"id":2,"framework":"TNFD","code":"TNFD-C5.1-1","name":"생태계 상태 변화","requirements":"","siteScoped":true},
                 {"id":3,"framework":"TNFD","code":"TNFD-C2.4-1","name":"대기오염물질","requirements":"","siteScoped":true}]
                """);
        DocAnalysisService.markSaveBlocks(defs, "TNFD");
        assertThat(defs.get(0).get("saveBlocked").asString()).contains("사업장별 항목");
        assertThat(defs.get(1).has("saveBlocked")).isFalse();
        assertThat(defs.get(2).get("saveBlocked").asString()).contains("배출량");
        assertThat(defs.get(0).get("code").asString()).isEqualTo("TNFD-GovernanceA-1");
        assertThat(defs.get(1).get("siteScoped").asBoolean()).isTrue();
    }
}
