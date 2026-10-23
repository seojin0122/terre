package kr.terre.domain.disclosure.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DisclosureIndicatorTest {
    @ParameterizedTest
    @CsvSource({
            "auto,위치 분석,map", "auto,보호지역 레이어,map", "auto,진단과 위치 분석,diag",
            "auto,,diag", "map,,site", "csv,,monitor", "text,,corp", "number,,corp", "file,,corp"
    })
    void 입력방식과_공급경로로_근거_작성_방식을_정한다(String inputType, String channel, String expected) {
        assertThat(input("TNFD", "Strategy A", inputType, channel, "항목", null).evidenceRule()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "TNFD,Governance A,GOV-A", "TNFD,Strategy D,STR-D", "TNFD,RIM A(i),RIM-A(i)",
            "TNFD,M&T B,MT-B", "TNFD,C1.0,C1.0", "GRI101,101-5-a,101-5",
            "GRI101,101-1,101-1", "ESRS_E4,E4-5,E4-5", "CDSB,REQ-01,REQ-01"
    })
    void 공시_항목_번호를_기존_파일분석_코드로_바꾼다(String framework, String disclosure, String expected) {
        assertThat(input(framework, disclosure, "text", null, "항목", null).screenCode()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "TNFD,Governance A,거버넌스", "TNFD,Strategy A,전략", "TNFD,RIM A,위험·영향 관리",
            "TNFD,M&T B,지표·목표", "TNFD,C1.0,핵심 지표", "GRI101,101-2,정책·관리",
            "GRI101,101-5-a,영향", "ESRS_E4,E4-1,전략", "ESRS_E4,E4-3,영향·위험 관리",
            "ESRS_E4,E4-5,지표·목표", "CDSB,REQ-01,거버넌스·정책", "CDSB,REQ-03,영향·성과"
    })
    void 공시항목_그룹을_레퍼런스와_같이_정한다(String framework, String disclosure, String expected) {
        assertThat(input(framework, disclosure, "text", null, "항목", null).pillar()).isEqualTo(expected);
    }

    @Test
    void 사업장별_문구가_있는_기업입력만_사업장_단위로_받는다() {
        assertThat(input("TNFD", "Strategy A", "text", null, "사업장별 항목", null).siteScoped()).isTrue();
        assertThat(input("TNFD", "Strategy A", "file", null, "항목", "사업장별 자료").siteScoped()).isTrue();
        assertThat(input("TNFD", "Strategy A", "auto", null, "사업장별 항목", null).siteScoped()).isFalse();
        assertThat(input("TNFD", "Strategy A", "text", null, "기업 전체 항목", null).siteScoped()).isFalse();
    }

    private DisclosureIndicator input(String framework, String disclosure, String inputType, String channel,
                                           String name, String summary) {
        return new DisclosureIndicator(framework, "TEST-1", name, disclosure, null, null, summary,
                null, "CORP_INPUT", channel, inputType, null, null, null, 1);
    }
}
