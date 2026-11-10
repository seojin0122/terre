package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.EvidenceInputRepository;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.renewal.material.MaterialService;
import kr.terre.renewal.report.dto.CorpInputRequest;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class EvidenceInputServiceTest {
    final kr.terre.domain.evidence.application.EvidenceInputService nativeInput=mock(kr.terre.domain.evidence.application.EvidenceInputService.class);
    final EvidenceInputRepository inputs=mock(EvidenceInputRepository.class);
    final IndicatorInputService indicators=mock(IndicatorInputService.class);
    final CoverageService coverage=mock(CoverageService.class);
    final SiteAccess sites=mock(SiteAccess.class);
    final MaterialService materials=mock(MaterialService.class);
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final EvidenceInputService service=new EvidenceInputService(nativeInput,inputs,indicators,coverage,sites,materials,db);
    final Actor actor=new Actor(10,"CORP",3L,"PRO","test@example.invalid","담당자",false);
    EvidenceInputServiceTest(){
        when(coverage.targetOrg(actor,3L)).thenReturn(3L);
        when(indicators.activeDefinition(1)).thenReturn(Optional.of(new IndicatorInputService.Definition(1,"TNFD","corp","text",false)));
        when(inputs.currentUploadId(3L,null,1L)).thenReturn(Optional.of(77L));
    }
    @Test void textEditRetainsExistingFile(){
        service.saveCorpInput(actor,1,new CorpInputRequest("수정",null,false),3L,null);
        var command=ArgumentCaptor.forClass(kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand.class);
        verify(nativeInput).saveEvidence(eq(actor.toNative()),eq(1L),command.capture(),eq(3L),isNull());
        assertThat(command.getValue().uploadId()).isEqualTo(77L);
    }
    @Test void explicitRemoveClearsFile(){
        service.saveCorpInput(actor,1,new CorpInputRequest("수정",null,true),3L,null);
        var command=ArgumentCaptor.forClass(kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand.class);
        verify(nativeInput).saveEvidence(eq(actor.toNative()),eq(1L),command.capture(),eq(3L),isNull());
        assertThat(command.getValue().uploadId()).isNull();
    }
    @Test void selectedReplacementWinsOverRemoveCheckbox(){
        service.saveCorpInput(actor,1,new CorpInputRequest("수정",88L,true),3L,null);
        var command=ArgumentCaptor.forClass(kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand.class);
        verify(nativeInput).saveEvidence(eq(actor.toNative()),eq(1L),command.capture(),eq(3L),isNull());
        assertThat(command.getValue().uploadId()).isEqualTo(88L);
    }
    @Test void otherCompanyMaterialCannotBecomeEvidence(){
        when(materials.evidenceFile(actor,9)).thenReturn(new MaterialService.EvidenceFile(9,99,4,5,"POST_EIA","report.pdf"));
        assertThatThrownBy(()->service.saveCorpInput(actor,1,new CorpInputRequest("근거",null,false,null,null,9L,"12쪽"),3L,null)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(nativeInput);
    }
    @Test void wrongSiteMaterialCannotBecomeSiteEvidence(){
        when(indicators.activeDefinition(1)).thenReturn(Optional.of(new IndicatorInputService.Definition(1,"TNFD","corp","text",true)));
        when(sites.belongsToOrg(5,3)).thenReturn(true);
        when(materials.evidenceFile(actor,9)).thenReturn(new MaterialService.EvidenceFile(9,99,3,6,"POST_EIA","report.pdf"));
        assertThatThrownBy(()->service.saveCorpInput(actor,1,new CorpInputRequest("근거",null,false,null,null,9L,"12쪽"),3L,5L)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(nativeInput);
    }
}
