package kr.terre.domain.report.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.disclosure.application.IndicatorCrosswalkService;
import kr.terre.domain.disclosure.application.IndicatorCrosswalkService.Definition;
import kr.terre.domain.evidence.application.EvidenceInputService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.report.model.CrosswalkLinks;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReportCrosswalkServiceTest {
    final IndicatorCrosswalkService catalog = mock(IndicatorCrosswalkService.class);
    final ReportItemQueryService reports = mock(ReportItemQueryService.class);
    final EvidenceReportQueryService evidence = mock(EvidenceReportQueryService.class);
    final EvidenceInputService inputs = mock(EvidenceInputService.class);
    final OrganizationService organizations = mock(OrganizationService.class);
    final ReportCrosswalkService service = new ReportCrosswalkService(catalog, reports, evidence, inputs, organizations);
    final Actor corp = new Actor(11, MemberRole.CORP, 3L);
    final Definition source = new Definition(1, "TNFD", "T1", "원본", "Strategy A", "corp", "number", false, null, "E4-1");
    final Definition target = new Definition(2, "ESRS_E4", "E1", "대상", "E4-1", "corp", "number", false, null, null);
    @BeforeEach void setup() {
        when(organizations.nameOf(3)).thenReturn(Optional.of("A기업"));
        when(catalog.definitions()).thenReturn(List.of(source, target));
        when(evidence.evidenceOf(3, "TNFD")).thenReturn(List.of(manual(null)));
    }
    EvidenceItem manual(Long site) {
        return new EvidenceItem(1, site, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "0.125 ha",
                new BigDecimal("0.125"), "ha", 50L, "근거.pdf", true, null, "manual");
    }
    @Test void officialLinksAreBidirectionalAndKeepUnresolvedText() {
        var a = new CrosswalkLinks.Definition(1, "TNFD", "Strategy A", null, "E4-1; ESRS 2 GOV-1");
        var b = new CrosswalkLinks.Definition(2, "ESRS_E4", "E4-1", "Strategy A; A3.0", null);
        assertThat(CrosswalkLinks.links(List.of(a,b))).containsEntry(1L, Set.of(2L)).containsEntry(2L, Set.of(1L));
        assertThat(CrosswalkLinks.unresolved(b, Set.of("Strategy A"), Set.of("E4-1"))).containsExactly("A3.0");
        assertThat(CrosswalkLinks.tnfdCodes("Metrics and targets B; Risk and impact management A (i); Governance C"))
                .containsExactly("M&T B", "RIM A(i)", "Governance C");
    }
    @Test void reuseUsesOwnCompanyAndExistingSaveValidationWithoutCopyingVerification() {
        var result = service.reuse(corp, 1, List.of(2L,2L), 999L);
        assertThat(result).hasSize(1); assertThat(result.get(0).ok()).isTrue();
        verify(evidence).evidenceOf(3, "TNFD"); verify(evidence, never()).evidenceOf(999, "TNFD");
        verify(inputs).saveEvidence(eq(corp), eq(2L), eq(new EvidenceInputService.EvidenceCommand("0.125 ha", new BigDecimal("0.125"), "ha", 50L)), eq(3L), isNull());
    }
    @Test void consultantCannotReuseAndUnrelatedTargetDoesNotWrite() {
        assertThatThrownBy(() -> service.reuse(new Actor(12, MemberRole.CONSULTANT, null),1,List.of(2L),3L)).isInstanceOf(CustomException.class);
        assertThat(service.reuse(corp,1,List.of(99L),null).get(0).ok()).isFalse();
        verifyNoInteractions(inputs);
    }
    @Test void siteScopedAndAutomaticTargetsAreRejected() {
        var site = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp","number",true,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,site));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isFalse();
        var auto = new Definition(2,"ESRS_E4","E1","대상","E4-1","diag","auto",false,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,auto));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isFalse();
        verifyNoInteractions(inputs);
    }
    @Test void siteEvidenceCannotBeUsedAsCompanyWideSource() {
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(manual(22L)));
        assertThatThrownBy(() -> service.reuse(corp,1,List.of(2L),null)).isInstanceOf(CustomException.class);
        verifyNoInteractions(inputs);
    }
    @Test void inputFailureIsReportedAndNeverMarkedSuccessful() {
        when(inputs.saveEvidence(any(),anyLong(),any(),any(),any())).thenThrow(new CustomException(kr.terre.global.exception.ErrorCode.INVALID_REQUEST,"파일 소유 불일치"));
        var result=service.reuse(corp,1,List.of(2L),null);
        assertThat(result.get(0).ok()).isFalse(); assertThat(result.get(0).message()).contains("파일 소유 불일치");
    }
    @Test void sourceWithoutFileKeepsExistingTargetAttachmentForNumberAndText() {
        for (String inputType : List.of("number", "text")) {
            reset(inputs);
            var noFile = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "0.125 ha",
                    new BigDecimal("0.125"), "ha", null, null, true, null, "manual");
            var existing = new EvidenceItem(2, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "옛 근거",
                    null, null, 80L, "대상기존.pdf", true, null, "manual");
            var definition = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp",inputType,false,null,null);
            when(catalog.definitions()).thenReturn(List.of(source, definition));
            when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(noFile));
            when(evidence.evidenceOf(3,"ESRS_E4")).thenReturn(List.of(existing));
            assertThat(service.reuse(corp,1,List.of(2L),999L).get(0).ok()).isTrue();
            boolean number = "number".equals(inputType);
            verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("0.125 ha",
                    number ? new BigDecimal("0.125") : null, number ? "ha" : null,80L)),eq(3L),isNull());
            verify(evidence,never()).evidenceOf(999,"ESRS_E4");
        }
    }
    @Test void sourceWithFileReplacesTargetAttachment() {
        var existing = new EvidenceItem(2, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "옛 근거",
                null, null, 80L, "대상기존.pdf", true, null, "manual");
        when(evidence.evidenceOf(3,"ESRS_E4")).thenReturn(List.of(existing));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
        verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("0.125 ha",new BigDecimal("0.125"),"ha",50L)),eq(3L),isNull());
    }
    @Test void fileTargetUsesExistingAttachmentAndRejectsWhenNeitherSourceNorTargetHasFile() {
        var noFile = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "새 설명",
                null, null, null, null, true, null, "manual");
        var existing = new EvidenceItem(2, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", null,
                null, null, 80L, "대상기존.pdf", true, null, "manual");
        var fileTarget = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp","file",false,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,fileTarget));
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(noFile));
        when(evidence.evidenceOf(3,"ESRS_E4")).thenReturn(List.of(existing));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
        verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("새 설명",null,null,80L)),eq(3L),isNull());
        reset(inputs);
        when(evidence.evidenceOf(3,"ESRS_E4")).thenReturn(List.of());
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isFalse();
        verifyNoInteractions(inputs);
    }
    @Test void numberTargetRejectsTextWithoutStructuredNumberIncludingLegacyNumericText() {
        for (String text : List.of("총 사용량은 대략 123입니다", "123", "123 ㎥", "0")) {
            reset(inputs);
            var textOnly = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", text,
                    null, null, 50L, "원본.pdf", true, null, "manual");
            when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(textOnly));
            var result = service.reuse(corp,1,List.of(2L),999L);
            assertThat(result).hasSize(1);
            assertThat(result.get(0).ok()).isFalse();
            assertThat(result.get(0).message()).contains("저장된 숫자 값이 없어").contains("직접 입력");
            verifyNoInteractions(inputs);
            verify(evidence,never()).evidenceOf(999,"TNFD");
        }
    }
    @Test void numericOnlySourceKeepsExactValueAndStoredUnitWhenReusedAsText() {
        var textTarget = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp","text",false,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,textTarget));
        for (String number : List.of("0", "0.0004", "12345678901234.1234", "-12.3400")) {
            reset(inputs);
            var numericOnly = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", null,
                    new BigDecimal(number), "㎥", null, null, true, null, "manual");
            var existing = new EvidenceItem(2, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "대상 기존 내용",
                    null, null, 80L, "대상기존.pdf", true, null, "manual");
            when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(numericOnly));
            when(evidence.evidenceOf(3,"ESRS_E4")).thenReturn(List.of(existing));
            assertThat(service.reuse(corp,1,List.of(2L),999L).get(0).ok()).isTrue();
            verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand(number + " ㎥",null,null,80L)),eq(3L),isNull());
        }
    }
    @Test void structuredZeroAndPreciseNumbersStillReuseAsNumbersWithoutParsingText() {
        for (String number : List.of("0", "-12.3400", "0.0004", "12345678901234.1234")) {
            reset(inputs);
            var numericOnly = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", null,
                    new BigDecimal(number), "㎥", 50L, "원본.pdf", true, null, "manual");
            when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(numericOnly));
            assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
            verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand(null,new BigDecimal(number),"㎥",50L)),eq(3L),isNull());
        }
    }
    @Test void numericOnlySourceDoesNotGuessUnitAndKeepsExistingTextWhenPresent() {
        var textTarget = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp","text",false,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,textTarget));
        var noUnit = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "  ",
                new BigDecimal("12.3400"), null, 50L, "원본.pdf", true, null, "manual");
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(noUnit));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
        verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("12.3400",null,null,50L)),eq(3L),isNull());
        reset(inputs);
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(manual(null)));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
        verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("0.125 ha",null,null,50L)),eq(3L),isNull());
    }
    @Test void numericOnlySourceAlsoKeepsValueWhenReusedAsFileDescription() {
        var fileTarget = new Definition(2,"ESRS_E4","E1","대상","E4-1","corp","file",false,null,null);
        when(catalog.definitions()).thenReturn(List.of(source,fileTarget));
        var numericOnly = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", null,
                BigDecimal.ZERO, "ha", 50L, "원본.pdf", true, null, "manual");
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(numericOnly));
        assertThat(service.reuse(corp,1,List.of(2L),null).get(0).ok()).isTrue();
        verify(inputs).saveEvidence(eq(corp),eq(2L),eq(new EvidenceInputService.EvidenceCommand("0 ha",null,null,50L)),eq(3L),isNull());
    }
    @Test void incompatibleNumericTargetFailsIndividuallyWhileCompatibleTextTargetSucceeds() {
        var textTarget = new Definition(3,"ESRS_E4","E2","다른 대상","E4-1","corp","text",false,null,null);
        var textSource = new Definition(1,"TNFD","T1","원본","Strategy A","corp","text",false,null,"E4-1");
        when(catalog.definitions()).thenReturn(List.of(textSource,target,textTarget));
        var textOnly = new EvidenceItem(1, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "123 ㎥",
                null, null, 50L, "원본.pdf", true, null, "manual");
        when(evidence.evidenceOf(3,"TNFD")).thenReturn(List.of(textOnly));
        var result = service.reuse(corp,1,List.of(2L,3L),999L);
        assertThat(result).extracting(ReportCrosswalkService.Reuse::ok).containsExactly(false,true);
        verify(inputs,never()).saveEvidence(any(),eq(2L),any(),any(),any());
        verify(inputs).saveEvidence(eq(corp),eq(3L),eq(new EvidenceInputService.EvidenceCommand("123 ㎥",null,null,50L)),eq(3L),isNull());
    }
}
