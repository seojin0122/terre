package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.*;
import java.util.*;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.domain.report.application.ReportItemQueryService.*;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import org.junit.jupiter.api.Test;
import kr.terre.renewal.material.MaterialEvidenceService.Source;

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

    @Test void manualSourceUsesExactIndicatorScopeAndUploadAndSurvivesTextProjection(){
        var item=new Item(1,"TEST","항목",null,"CORP_INPUT",null,null,null,null,"text",false,
                Status.FULFILLED,null,null,List.of(),"corp",null,null);
        var manual=new EvidenceItem(1,null,"MANUAL","기업 입력","CORP_INPUT","PREDICTED","문서 근거",null,null,7L,"원본.pdf",true,null,"manual");
        var source=new Source(1,null,7,11,13,2,"12쪽");
        var result=CoverageService.row(item,List.of(manual),new HashMap<>(),Map.of(source.key(),source)).evidence().get(0);
        assertThat(result.materialId()).isEqualTo(11);
        assertThat(result.materialFileId()).isEqualTo(13);
        assertThat(result.materialRevisionNo()).isEqualTo(2);
        assertThat(result.pageRef()).isEqualTo("12쪽");
        assertThat(result.withValueText("편집").materialFileId()).isEqualTo(13);
        for(var different:List.of(new Source(2,null,7,11,13,2,"12쪽"),new Source(1,10L,7,11,13,2,"12쪽"),new Source(1,null,8,11,13,2,"12쪽"))){
            var absent=CoverageService.row(item,List.of(manual),new HashMap<>(),Map.of(different.key(),different)).evidence().get(0);
            assertThat(absent.materialId()).isNull();
            assertThat(absent.materialFileId()).isNull();
            assertThat(absent.materialRevisionNo()).isNull();
            assertThat(absent.pageRef()).isNull();
        }
    }
}
