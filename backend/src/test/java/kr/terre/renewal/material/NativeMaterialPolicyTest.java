package kr.terre.renewal.material;

import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.domain.evidence.model.SiteMaterialRepository;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.MemberRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Existing native download/AI endpoints may not bypass renewal's document policy. */
@ExtendWith(MockitoExtension.class)
class NativeMaterialPolicyTest {
    @Mock SiteMaterialRepository materials;
    @Mock SiteAccess sites;
    @Mock IndicatorInputService indicators;
    @Mock ObjectMapper json;
    @Mock ObjectProvider<RenewalMaterialPolicy> provider;
    @Mock RenewalMaterialPolicy policy;
    @InjectMocks MaterialAccessService service;
    final Actor corp=new Actor(1,MemberRole.CORP,3L);
    @BeforeEach void setup(){when(provider.getIfAvailable()).thenReturn(policy);}
    void material(String kind,boolean allowed){
        var info=new RenewalMaterialPolicy.Info(3,5,kind,false,false);
        when(policy.of(7)).thenReturn(List.of(info));
        when(policy.canRead(any(),eq(info))).thenReturn(allowed);
    }
    @Test void consultantCannotReadRenewalUploadThroughNativeDownload(){
        material("DOCUMENT",false);
        assertThatThrownBy(()->service.checkUploadRead(new Actor(2,MemberRole.CONSULTANT,null),7)).isInstanceOf(CustomException.class);
    }
    @Test void postSurveyIsExplicitOnly(){
        material("POST_EIA",true);when(materials.findByUpload(7)).thenReturn(Optional.empty());
        service.checkAnalysis(corp,7);
        assertThat(service.automaticAnalysisAllowed(corp,7)).isFalse();
    }
    @ParameterizedTest @ValueSource(strings={"IBAT","WWF_BRF"})
    void licensedSourcesNeverEnterNativeAnalyzer(String kind){
        material(kind,true);when(materials.findByUpload(7)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.checkAnalysis(corp,7)).isInstanceOf(CustomException.class);
        assertThat(service.automaticAnalysisAllowed(corp,7)).isFalse();
    }
    @Test void genericDocumentKeepsNativeAnalysisAvailable(){
        material("DOCUMENT",true);when(materials.findByUpload(7)).thenReturn(Optional.empty());
        service.checkAnalysis(corp,7);assertThat(service.automaticAnalysisAllowed(corp,7)).isTrue();
    }
    @Test void surveyCannotBecomeEmissionQuantityEvidence(){
        material("POST_EIA",true);when(materials.findByUpload(7)).thenReturn(Optional.empty());
        when(indicators.screeningDefinitions(List.of(8L))).thenReturn(List.of(new IndicatorInputService.ScreeningDefinition(8,"TNFD","TNFD-C2.1-1","오염물질 배출량","오염물질 배출량 kg","number",true)));
        assertThatThrownBy(()->service.checkEvidenceLink(corp,7,5L,8)).isInstanceOf(CustomException.class);
    }
    @Test void surveyCannotBeAttachedToAnotherSite(){
        material("POST_EIA",true);when(materials.findByUpload(7)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.checkEvidenceLink(corp,7,6L,8)).isInstanceOf(CustomException.class);
    }
}
