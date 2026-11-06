package kr.terre.domain.species.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.util.Arrays;
import java.util.List;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.species.model.RegionSpecies;
import kr.terre.domain.species.model.RegionSpeciesRepository;
import kr.terre.domain.species.model.SpeciesDisplayRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class RegionSpeciesServiceTest {
    private final RegionSpeciesRepository observations = mock(RegionSpeciesRepository.class);
    private final Settings settings = mock(Settings.class);
    private final SpeciesDisplayRepository fields = mock(SpeciesDisplayRepository.class);
    private final RegionSpeciesService service = new RegionSpeciesService(observations, settings,
            new SpeciesDisplaySettings(fields, settings, new ObjectMapper()));

    @BeforeEach void setup() { when(fields.availableFields()).thenReturn(List.of()); }

    @Test void 집계_자료는_공통으로_읽고_역할별_표시설정은_각자_적용한다() {
        when(observations.find(List.of("112001"))).thenReturn(new RegionSpecies.Observations(true,true,1,1,0,
                2025,"합성 종 목록",List.of(new RegionSpecies.Card("T1","가상종","Testus one","가상","I",null,null,null))));
        when(settings.get("species.card_fields.CORP")).thenReturn("ktsn");
        for (Actor actor : List.of(new Actor(1,MemberRole.CORP,100L),new Actor(2,MemberRole.CORP,200L),
                new Actor(3,MemberRole.CONSULTANT,null),new Actor(4,MemberRole.ADMIN,null))) {
            var result = service.get(actor,List.of("112001"));
            assertThat(result.summary().endangeredCount()).isOne();
            assertThat(result.summary().note()).isEqualTo("등록된 관측 기록 기준입니다. 서식 부재나 안전함을 뜻하지 않습니다.");
            if (actor.role() == MemberRole.CORP) assertThat(result.cards().get(0)).containsOnlyKeys("ktsn");
            else assertThat(result.cards().get(0)).containsEntry("koreanName","가상종");
        }
        verify(observations,times(4)).find(List.of("112001"));
    }

    @Test void 익명과_소속없는_기업은_공통집계에서도_거절한다() {
        for (Actor actor : Arrays.asList(null,new Actor(1,null,null),new Actor(1,MemberRole.CORP,null),
                new Actor(1,MemberRole.CORP,0L),new Actor(1,MemberRole.CORP,-1L))) {
            assertThatThrownBy(() -> service.get(actor,List.of("112001")))
                    .isInstanceOfSatisfying(CustomException.class,ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        }
        verifyNoInteractions(observations);
    }

    @Test void 잘못된_지역은_조회하지_않고_저장소_장애를_빈자료로_바꾸지_않는다() {
        Actor actor = new Actor(1,MemberRole.CORP,100L);
        for (List<String> codes : Arrays.asList(null,List.<String>of(),List.of("12x"),Arrays.asList((String)null))) {
            assertThatThrownBy(() -> service.get(actor,codes)).isInstanceOf(CustomException.class);
        }
        verifyNoInteractions(observations);
        when(observations.find(List.of("112001"))).thenThrow(new IllegalStateException("합성 조회 장애"));
        assertThatThrownBy(() -> service.get(actor,List.of("112001"))).isInstanceOf(IllegalStateException.class);
    }
}
