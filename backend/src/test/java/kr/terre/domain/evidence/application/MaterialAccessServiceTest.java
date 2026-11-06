package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.evidence.model.*;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class MaterialAccessServiceTest {
    @Mock SiteMaterialRepository repository;
    @Mock SiteAccess sites;
    @Mock kr.terre.domain.disclosure.application.IndicatorInputService indicators;
    @Spy ObjectMapper json=JsonMapper.builder().build();
    @InjectMocks MaterialAccessService service;
    private final Actor corp=new Actor(1,MemberRole.CORP,3L);
    private final Actor staff=new Actor(2,MemberRole.CONSULTANT,null);

    @Test void 기존_미분류_파일은_기존_접근과_분석_계약을_유지한다() {
        when(repository.findByUpload(7)).thenReturn(Optional.empty());
        service.checkAnalysis(staff,7);
        assertThat(service.automaticAnalysisAllowed(staff,7)).isTrue();
        verifyNoInteractions(sites);
    }
    @Test void 사후조사는_명시적_분석만_허용하고_자동_분석은_하지_않는다() {
        when(repository.findByUpload(7)).thenReturn(Optional.of(material(SiteMaterial.Type.POST_SURVEY)));
        when(sites.belongsToOrg(5,3)).thenReturn(true);
        service.checkAnalysis(corp,7);
        assertThat(service.automaticAnalysisAllowed(corp,7)).isFalse();
    }
    @Test void 유료_자료는_원문_열람과_분석_권한을_구분한다() {
        when(repository.findByUpload(7)).thenReturn(Optional.of(material(SiteMaterial.Type.IBAT)));
        when(sites.belongsToOrg(5,3)).thenReturn(true);
        service.checkUploadRead(corp,7);
        assertThatThrownBy(()->service.checkAnalysis(corp,7)).isInstanceOf(CustomException.class);
        assertThatThrownBy(()->service.checkUploadRead(staff,7)).isInstanceOf(CustomException.class);
    }
    @Test void 삭제_사업장의_신규_자료는_관리자에게도_원문을_노출하지_않는다() {
        when(repository.findByUpload(7)).thenReturn(Optional.of(material(SiteMaterial.Type.POST_SURVEY)));
        assertThatThrownBy(()->service.checkUploadRead(new Actor(2,MemberRole.ADMIN,null),7))
                .isInstanceOf(CustomException.class);
    }
    @Test void 새_비공개_자료가_있어도_예전_일반_검토의_조회는_유지한다() {
        var review=mock(CompanyEvidenceReview.class);
        when(review.orgId()).thenReturn(3L);
        when(review.snapshot()).thenReturn(new CompanyEvidenceReview.Snapshot(null,List.of(),List.of(),List.of(),List.of(),"old"));
        service.checkReviewRead(staff,review);
    }
    @ParameterizedTest @ValueSource(strings={"uploadId","upload_id"})
    void 삭제_사업장의_과거_보고서에_남은_비공개_첨부도_검토에서_숨긴다(String key) {
        when(repository.findByUpload(7)).thenReturn(Optional.of(material(SiteMaterial.Type.POST_SURVEY)));
        var source=new CompanyEvidenceReview.Source("report:9","PAST_REPORT",
                "{\"data\":{\"indicators\":[{\"evidence\":[{\""+key+"\":7,\"valueText\":\"비공개 원문\"}]}]}}",
                false,"HISTORICAL_SNAPSHOT",null,null,null,false);
        assertThatThrownBy(()->service.checkReviewRead(staff,review(source)))
                .isInstanceOf(CustomException.class);
        verifyNoInteractions(sites);
    }
    @Test void 예전_일반_보고서의_첨부_참조는_조회한다() {
        when(repository.findByUpload(7)).thenReturn(Optional.empty());
        service.checkReviewRead(staff,review(new CompanyEvidenceReview.Source("report:9","PAST_REPORT",
                "{\"data\":{\"uploadId\":7}}",false,"HISTORICAL_SNAPSHOT",null,null,null,false)));
    }
    @Test void 과거_원문을_검사할_수_없는_검토는_컨설턴트에게_노출하지_않는다() {
        assertThatThrownBy(()->service.checkReviewRead(staff,review(new CompanyEvidenceReview.Source("report:9","PAST_REPORT",
                "malformed",false,"HISTORICAL_SNAPSHOT",null,null,null,false))))
                .isInstanceOf(CustomException.class);
    }
    private CompanyEvidenceReview review(CompanyEvidenceReview.Source source) {
        var review=mock(CompanyEvidenceReview.class);
        when(review.orgId()).thenReturn(3L);
        when(review.snapshot()).thenReturn(new CompanyEvidenceReview.Snapshot(null,List.of(),List.of(),List.of(),List.of(source),"old"));
        return review;
    }
    private SiteMaterial material(SiteMaterial.Type type) {
        return new SiteMaterial(1,3,5,7,type,2026,null,null,"사업지구 전체",2,0,null,null);
    }
}
