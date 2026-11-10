package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.domain.report.application.ReportItemQueryService.*;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import org.junit.jupiter.api.Test;

class CoverageProjectionTest {
    @Test void coverageDtoAlwaysSerializesZeroForAbsentCategories(){
        var c=new kr.terre.renewal.report.dto.Coverage("TNFD",2,Map.of("CORP_INPUT",2L),0,0,0,"TNFD");
        assertThat(c.counts()).containsExactlyInAnyOrderEntriesOf(Map.of("SECURED",0L,"OBTAINABLE",0L,"CORP_INPUT",2L));
        var json=tools.jackson.databind.json.JsonMapper.builder().build().valueToTree(c);
        assertThat(json.at("/counts/SECURED").asLong()).isZero();
        assertThat(json.at("/counts/OBTAINABLE").asLong()).isZero();
        assertThat(json.at("/counts/CORP_INPUT").asLong()).isEqualTo(2);
        assertThat(json.at("/counts").size()).isEqualTo(3);
        assertThat(new kr.terre.renewal.report.dto.Coverage("TNFD",0,Map.of(),0,0,0,null).counts().values()).containsOnly(0L);
    }
    @Test void rawAutomaticEvidenceCannotUndoNativeIssueNameMasking(){
        var visible=new EvidenceView("비공개 이슈 확인",null,null,"DIAG","비공개 이슈 근거","POTENTIAL",null,null,null);
        var item=new Item(1,"TEST","항목",null,"SECURED",null,null,null,null,"text",false,
                Status.FULFILLED,null,null,List.of(new SiteView(10,"사업장",Status.FULFILLED,visible,null)),"diag",null,null);
        var raw=new EvidenceItem(1,10L,"DIAG","숨겨야할이슈 근거","SECURED","PREDICTED","숨겨야할이슈 확인",null,null,null,null,true,null,"assessment");
        var result=CoverageService.row(item,List.of(raw),Map.of(10L,"사업장"));
        assertThat(result.evidence()).hasSize(1);
        assertThat(result.evidence().get(0).valueText()).isEqualTo("비공개 이슈 확인");
        assertThat(result.evidence().get(0).sourceLabel()).isEqualTo("비공개 이슈 근거");
        assertThat(result.toString()).doesNotContain("숨겨야할이슈");
    }
}
