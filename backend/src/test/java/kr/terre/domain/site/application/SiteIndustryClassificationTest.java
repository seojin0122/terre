package kr.terre.domain.site.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.region.application.RegionReferenceService;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.EnergySourceCatalog;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.IndustryClassification;
import kr.terre.domain.site.model.IndustryIsic;
import kr.terre.domain.site.model.IndustryMapping;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.domain.site.presentation.SiteDetailResponse;
import kr.terre.domain.site.presentation.SiteDetails;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SiteIndustryClassificationTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 저장_수정_목록_상세는_기존_압력_근거와_현재_후보_출처를_각각_반환한다(boolean multiplePressure) {
        var repository = mock(SiteRepository.class);
        var industries = mock(IndustryCatalog.class);
        var organizations = mock(OrganizationService.class);
        var service = new SiteService(mock(SiteGeometryCalculator.class), repository, industries,
                mock(EnergySourceCatalog.class), organizations, mock(RegionReferenceService.class));
        var actor = new Actor(7L, MemberRole.CORP, 3L);
        var site = new Site(50L, 3L, "합성 사업장", 37.5, 127, "01110", null, null,
                null, "기존 활동", "기존 공정", "기존 규모", "기존 원료");
        var command = new SiteCommand(site.name(), site.lat(), site.lng(), site.industryCode(), site.areaHa(),
                null, null, site.activityNote(), site.processText(), site.scaleText(), site.materialText());
        var pressure = multiplePressure
                ? List.of(new IndustryIsic("0111", "기존 근거 하나"), new IndustryIsic("0112", "기존 근거 둘"))
                : List.of(new IndustryIsic("0111", "기존 근거 하나"));
        var candidates = multiplePressure
                ? List.of(new IndustryMapping.Candidate("9001", "현재 단일 후보"))
                : List.of(new IndustryMapping.Candidate("9001", "현재 후보 하나"),
                        new IndustryMapping.Candidate("9002", "현재 후보 둘"));
        var current = new IndustryMapping("ISIC Rev.5", multiplePressure ? "AUTO_MAPPED" : "REQUIRES_ACTIVITY_DETAIL",
                multiplePressure ? "9001" : null, !multiplePressure, candidates,
                new IndustryMapping.Provenance(4, "합성 연계 자료", "a".repeat(64), Map.of("isic", "ISIC Rev.5")));
        when(repository.save(any())).thenReturn(site);
        when(repository.findById(50L)).thenReturn(Optional.of(site));
        when(repository.findAllByOrgId(3L)).thenReturn(List.of(site));
        when(industries.nameOf("01110")).thenReturn(Optional.of("합성 업종"));
        when(industries.energyModeOf("01110")).thenReturn(EnergyMode.NONE);
        when(industries.classificationOf("01110")).thenReturn(Optional.of(new IndustryClassification(pressure, current)));
        when(organizations.nameOf(3L)).thenReturn(Optional.of("합성 기업"));

        var views = List.of(service.register(actor, command), service.update(actor, 50L, command),
                service.list(actor).get(0), service.get(actor, 50L));

        for (var view : views) {
            assertThat(view.site()).isSameAs(site);
            assertThat(view.isics()).isEqualTo(pressure);
            assertThat(view.industryMapping()).isEqualTo(current);
            var response = SiteDetails.from(view);
            assertThat(response.isicCodes()).isEqualTo(multiplePressure ? "0111, 0112" : "0111");
            assertThat(response.multiIsic()).isEqualTo(multiplePressure);
            assertThat(response.industryMapping().candidates()).extracting(candidate -> candidate.code())
                    .containsExactlyElementsOf(candidates.stream().map(IndustryMapping.Candidate::code).toList());
            assertThat(response.industryMapping().mappedCode()).isEqualTo(multiplePressure ? "9001" : null);
            assertThat(response.industryMapping().provenance().versionId()).isEqualTo(4);
            assertThat(response.industryMapping().provenance().fileSha256()).isEqualTo("a".repeat(64));
            var detail = SiteDetailResponse.from(view);
            assertThat(detail.isicCodes()).isEqualTo(response.isicCodes());
            assertThat(detail.isicNames()).isEqualTo(response.isicNames());
            assertThat(detail.multiIsic()).isEqualTo(response.multiIsic());
            assertThat(detail.industryMapping()).isEqualTo(response.industryMapping());
        }
    }
}
