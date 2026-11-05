package kr.terre.domain.site.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.site.application.SiteView;
import kr.terre.domain.site.infrastructure.entity.SiteEntity;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.presentation.SiteDetails;
import kr.terre.domain.site.presentation.SiteDetailResponse;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

class SiteSummaryResponseTest {
    @Test
    void 이미_저장된_진단요약은_목록과_상세에_옮기고_수정입력으로_덮어쓰지_않는다() {
        var entity = SiteEntity.builder().id(50L).orgId(3L).name("사업장")
                .geom(new GeometryFactory().createPoint(new Coordinate(127, 35)))
                .locationLevel("HIGH").priorityFirst(2).priorityCheck(1).build();
        var jpa = mock(SiteJpaRepository.class);
        when(jpa.findById(50L)).thenReturn(Optional.of(entity));
        when(jpa.findAllByOrgIdOrderByIdAsc(3L)).thenReturn(List.of(entity));
        when(jpa.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var repository = new SiteRepositoryAdapter(jpa);
        var site = repository.findById(50L).orElseThrow();
        assertThat(repository.findAllByOrgId(3L).get(0).priorityFirst()).isEqualTo(2);
        var view = new SiteView(site, "기업", null, null, List.of(), null);
        var list = SiteDetails.from(view);
        var detail = SiteDetailResponse.from(view);
        assertThat(list.locationLevel()).isEqualTo("HIGH");
        assertThat(list.priorityFirst()).isEqualTo(2);
        assertThat(list.priorityCheck()).isEqualTo(1);
        assertThat(detail.locationLevel()).isEqualTo(list.locationLevel());
        assertThat(detail.priorityFirst()).isEqualTo(list.priorityFirst());
        assertThat(detail.priorityCheck()).isEqualTo(list.priorityCheck());

        var changedInput = new Site(site.id(), site.orgId(), "새 이름", site.lat(), site.lng(), null,
                null, null, null, null, null, null, null, null, "LOW", 99, 99);
        var saved = repository.save(changedInput);
        assertThat(saved.locationLevel()).isEqualTo("HIGH");
        assertThat(saved.priorityFirst()).isEqualTo(2);
        assertThat(saved.priorityCheck()).isEqualTo(1);
    }

    @Test
    void 진단요약이_없는_기존_생성자는_0건을_만들지_않는다() {
        var site = new Site(50L, 3L, "사업장", 35, 127, null, null, null, null, null, null, null, null);
        var view = new SiteView(site, "기업", null, null, List.of(), null);
        assertThat(SiteDetails.from(view).locationLevel()).isNull();
        assertThat(SiteDetails.from(view).priorityFirst()).isNull();
        assertThat(SiteDetailResponse.from(view).priorityCheck()).isNull();
    }
}
