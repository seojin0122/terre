package kr.terre.domain.assessment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.assessment.model.SpeciesEvidence;
import kr.terre.domain.assessment.model.SpeciesEvidence.Finding;
import kr.terre.domain.assessment.model.SpeciesEvidence.Verification;
import kr.terre.domain.assessment.model.SpeciesEvidenceRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.species.application.CandidateApprovalService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 내보내기는 저장된 종 스냅샷에서만 읽고, 현재 관측·종 기준표·승인 상태로 과거 결과를 바꾸지 않는다. */
class AssessmentExportSpeciesTest {
    private static final Actor CORP = new Actor(1, MemberRole.CORP, 10L);
    private final SpeciesEvidenceRepository repository = mock(SpeciesEvidenceRepository.class);
    private final CandidateApprovalService approvals = mock(CandidateApprovalService.class);
    private final SiteAccess sites = mock(SiteAccess.class);
    private final AssessmentSpeciesEvidenceService service = new AssessmentSpeciesEvidenceService(repository, approvals, sites);

    @Test
    void 당시_종명_등급_출처와_신뢰도만_읽고_현재_기준표나_승인을_다시_조회하지_않는다() {
        var frozen = finding("101", "당시 국명", "II", 3000, Verification.VERIFIED);
        stored(true, List.of(frozen));

        var result = service.exportView(CORP, 7, 5000);

        assertThat(result.snapshotStatus()).isEqualTo("RECORDED");
        assertThat(result.species()).hasSize(1);
        var species = result.species().get(0);
        assertThat(species.ktsn()).isEqualTo("101");
        assertThat(species.name()).isEqualTo("당시 국명");
        assertThat(species.scientificName()).isEqualTo("Synthetic frozen species");
        assertThat(species.taxonGroup()).isEqualTo("조류");
        assertThat(species.grade()).isEqualTo("II");
        assertThat(species.source()).isEqualTo("진단 당시 관측 출처");
        assertThat(species.confidence()).isEqualTo("MEDIUM");
        assertThat(species.verification()).isEqualTo("VERIFIED");
        verify(repository).siteId(7);
        verify(repository).find(7);
        verify(sites).readPoint(CORP, 20);
        verifyNoMoreInteractions(repository, sites);
        verifyNoInteractions(approvals);
    }

    @Test
    void 일반종과_기준반경밖_및_범위미보존_종은_제외하고_경계에있는_보호종은_포함한다() {
        stored(true, List.of(
                finding("101", "안쪽 보호종", "I", 1000, Verification.PREDICTED),
                finding("102", "경계 보호종", "II", 5000, Verification.VERIFIED),
                finding("103", "일반종", null, 1000, Verification.PREDICTED),
                finding("104", "반경 밖 보호종", "I", 10000, Verification.PREDICTED),
                finding("105", "범위 없는 보호종", "I", null, Verification.PREDICTED)));

        var result = service.exportView(CORP, 7, 5000);

        assertThat(result.species()).extracting(AssessmentSpeciesEvidenceService.ExportSpecies::ktsn)
                .containsExactly("101", "102");
        // 원거리 종도 nearestM은 같은 합성 값이다. 지금 거리로 범위를 다시 계산하지 않고 저장된 withinRadiusM으로 거른다.
        verifyNoInteractions(approvals);
    }

    @Test
    void 거리와_반경_좌표는_기업뿐아니라_직원_내보내기에도_노출하지_않는다() {
        stored(true, List.of(finding("101", "합성 보호종", "I", 3000, Verification.PREDICTED)));
        for (Actor actor : List.of(CORP, new Actor(2, MemberRole.CONSULTANT, null), new Actor(3, MemberRole.ADMIN, null))) {
            String serialized = JsonMapper.builder().build().writeValueAsString(service.exportView(actor, 7, 5000));
            assertThat(serialized).contains("합성 보호종")
                    .doesNotContain("nearestM", "withinRadiusM", "coordinates", "\"lat\"", "\"lng\"", "98765.4321");
        }
    }

    @Test
    void 기록하지않은_과거진단은_현재자료로_채우지않고_종목록을_null로_준다() {
        stored(false, List.of(finding("101", "미보존 값", "I", 1000, Verification.PREDICTED)));
        var result = service.exportView(CORP, 7, 5000);
        assertThat(result.snapshotStatus()).isEqualTo("UNRECORDED");
        assertThat(result.species()).isNull();
        verifyNoInteractions(approvals);
    }

    @Test
    void 저장당시_기준반경이_없거나_유효하지않으면_보호종_영건으로_추정하지_않는다() {
        stored(true, List.of(finding("101", "합성 보호종", "I", 1000, Verification.PREDICTED)));
        for (Integer core : new Integer[]{null, 0, -1}) {
            var result = service.exportView(CORP, 7, core);
            assertThat(result.snapshotStatus()).isEqualTo("UNRECORDED");
            assertThat(result.species()).isNull();
        }
    }

    @Test
    void 종이_없는_진단을_정상기록한_것은_미보존과_구분한다() {
        stored(true, List.of());
        var result = service.exportView(CORP, 7, 5000);
        assertThat(result.snapshotStatus()).isEqualTo("RECORDED");
        assertThat(result.species()).isEmpty();
    }

    @Test
    void 다른기업_사업장_권한예외를_그대로_전달하고_종_스냅샷은_읽지_않는다() {
        when(repository.siteId(7)).thenReturn(Optional.of(20L));
        var denied = new CustomException(ErrorCode.SITE_NOT_FOUND);
        when(sites.readPoint(CORP, 20)).thenThrow(denied);
        assertThatThrownBy(() -> service.exportView(CORP, 7, 5000)).isSameAs(denied);
        verify(repository).siteId(7);
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(approvals);
    }

    @Test
    void 없는진단과_종_저장행이_없는_진단은_404로_처리한다() {
        when(repository.siteId(7)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.exportView(CORP, 7, 5000)).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ASSESSMENT_NOT_FOUND));
        verifyNoInteractions(sites, approvals);
        when(repository.siteId(7)).thenReturn(Optional.of(20L));
        when(repository.find(7)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.exportView(CORP, 7, 5000)).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ASSESSMENT_NOT_FOUND));
    }

    private void stored(boolean recorded, List<Finding> species) {
        when(repository.siteId(7)).thenReturn(Optional.of(20L));
        when(repository.find(7)).thenReturn(Optional.of(new SpeciesEvidenceRepository.Stored(20, recorded,
                new SpeciesEvidence.Summary(0, 0, 0), species)));
    }

    private static Finding finding(String ktsn, String name, String grade, Integer radius, Verification verification) {
        return new Finding(ktsn, name, "Synthetic frozen species", "조류", grade, new BigDecimal("98765.4321"), radius,
                "진단 당시 관측 출처", "MEDIUM", verification);
    }
}
