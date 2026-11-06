package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PdfAnalysisServiceTest {
    @Mock UploadService uploads;
    @Mock AttachmentStore files;
    @Mock UploadRepository uploadRepository;
    @Mock IndicatorInputService indicators;
    @Mock PdfAnalysisRepository analyses;
    @Mock PdfScreener screener;
    @Mock SiteAccess sites;
    @Mock MaterialAccessService materials;
    @InjectMocks PdfAnalysisService service;

    private final Actor consultant=new Actor(5,MemberRole.CONSULTANT,null);
    private final PdfAnalysis.VisualRange range=new PdfAnalysis.VisualRange("BOD",BigDecimal.ONE,
            new BigDecimal("3"),"mg/L","2025 Q1",1,List.of(.1,.2,.3,.4),PdfAnalysis.RangeStatus.OCR_MATCHED);
    private final PdfAnalysis.Candidate candidate=new PdfAnalysis.Candidate(7,1,"BOD 1~3 mg/L","BOD 1~3 mg/L",
            PdfAnalysis.StatementKind.DOCUMENTED,"2025 Q1",null,List.of(),PdfAnalysis.EvidenceType.OCR,
            List.of(),List.of(range),List.of(List.of(.1,.2,.3,.4)));

    @ParameterizedTest
    @EnumSource(value=MemberRole.class,names={"CONSULTANT","ADMIN","CORP"})
    void 재분석_중에도_권한이_있는_사용자는_기존_승인_범위를_조회한다(MemberRole role) {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        var evidence=evidence(null);
        when(analyses.findRangeEvidence(3,1,0,null)).thenReturn(Optional.of(evidence));

        assertThat(service.readRangeEvidence(new Actor(5,role,role==MemberRole.CORP?3L:null),1,0,null))
                .isSameAs(evidence);
        verifyNoInteractions(uploads,files,indicators,screener,sites);
    }

    @Test void 재분석_중에도_기존_승인_범위는_같은_기업의_사업장으로만_조회한다() {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        when(sites.belongsToOrg(12,3)).thenReturn(true);
        var evidence=evidence(12L);
        when(analyses.findRangeEvidence(3,1,0,12L)).thenReturn(Optional.of(evidence));

        assertThat(service.readRangeEvidence(consultant,1,0,12L)).isSameAs(evidence);
    }

    @ParameterizedTest
    @ValueSource(longs={4,0})
    void 다른_기업이나_소속이_없는_기업_사용자에게_승인_자료를_노출하지_않는다(long org) {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        assertThatThrownBy(() -> service.readRangeEvidence(new Actor(6,MemberRole.CORP,org==0?null:org),1,0,null))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        verify(analyses,never()).findRangeEvidence(anyLong(),anyLong(),anyInt(),any());
    }

    @Test void 다른_기업의_사업장은_기존_승인_조회에서도_거절한다() {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        assertThatThrownBy(() -> service.readRangeEvidence(consultant,1,0,99L))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.SITE_NOT_FOUND);
        verify(analyses,never()).findRangeEvidence(anyLong(),anyLong(),anyInt(),any());
    }

    @Test void 같은_기업이라도_요청한_사업장의_승인_자료가_없으면_404다() {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        when(sites.belongsToOrg(13,3)).thenReturn(true);
        when(analyses.findRangeEvidence(3,1,0,13L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.readRangeEvidence(consultant,1,0,13L))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        verify(analyses).findRangeEvidence(3,1,0,13L);
    }

    @ParameterizedTest
    @ValueSource(ints={-1,1})
    void 없는_후보의_승인_범위는_404다(int ordinal) {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        assertThatThrownBy(() -> service.readRangeEvidence(consultant,1,ordinal,null))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        verify(analyses,never()).findRangeEvidence(anyLong(),anyLong(),anyInt(),any());
    }

    @Test void 승인되지_않은_후보는_재분석_중에도_404다() {
        givenAnalysis(PdfAnalysis.Status.PROCESSING);
        when(analyses.findRangeEvidence(3,1,0,null)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.readRangeEvidence(consultant,1,0,null))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
    }

    @Test void 분석이_없으면_승인_자료를_조회하지_않는다() {
        assertThatThrownBy(() -> service.readRangeEvidence(consultant,1,0,null))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        verify(analyses,never()).findRangeEvidence(anyLong(),anyLong(),anyInt(),any());
    }

    @ParameterizedTest
    @EnumSource(value=PdfAnalysis.Status.class,names={"PROCESSING","FAILED"})
    void 미완료_분석의_후보로는_새_범위를_등록할_수_없다(PdfAnalysis.Status status) {
        givenAnalysis(status);
        assertThatThrownBy(() -> service.registerRanges(consultant,1,0,null,List.of(0)))
                .isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode",ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        verify(analyses,never()).findRangeEvidence(anyLong(),anyLong(),anyInt(),any());
        verifyNoInteractions(uploads,files,indicators,screener,sites);
    }

    private void givenAnalysis(PdfAnalysis.Status status) {
        var now=OffsetDateTime.now();
        var definition=new PdfAnalysis.Definition(7,"TNFD","TEST","BOD","BOD concentration","number",false);
        when(analyses.find(1)).thenReturn(Optional.of(new PdfAnalysis(1,2,3,status,"v7",2,"ANALYSIS_TIMEOUT",
                List.of(),List.of(candidate),List.of(definition),"fixed",2,now,now,List.of(
                new PdfAnalysis.AnalysisUnit(1,1,List.of(7L),PdfAnalysis.UnitStatus.SUCCEEDED,null),
                new PdfAnalysis.AnalysisUnit(2,2,List.of(7L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT")))));
    }

    private PdfAnalysis.RangeEvidence evidence(Long site) {
        return new PdfAnalysis.RangeEvidence(91,2,7,site,"BOD 1~3 mg/L",OffsetDateTime.now(),
                new PdfAnalysis.RangeDetails(1,0,5,List.of(range)));
    }
}
