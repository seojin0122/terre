package kr.terre.domain.assessment.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.model.*;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;

class HexMapServiceTest {
    private final SiteAccess access=mock(SiteAccess.class);
    private final HexMapRepository repo=mock(HexMapRepository.class);
    private final HexMapService service=new HexMapService(access,repo);
    private final Actor actor=new Actor(1,MemberRole.CORP,1L);
    private static HexCell cell(String id) {return HexCell.from(id,List.of(List.of(126.999,36.999),List.of(127.001,36.999),List.of(127d,37.002)));}
    private void setup() {
        when(access.readPoint(actor,1)).thenReturn(new SiteAccess.Point(1,37,127));
        when(repo.settings()).thenReturn(Map.of("hex.resolution","9","hex.species_grid_km","6","hex.near_km","1","hex.radius_km","5",
                "hex.distance_bands_km","1,3,5","priority.first_min","10","priority.check_min","5",
                "priority.no_location.first_min","4","priority.no_location.check_min","3"));
        when(repo.context(1)).thenReturn(HexMapRepository.Context.empty());
    }
    @Test void 진단없이도_거리와_고정격자를_제공하며_종원점이나_개수는_사용하지_않는다() {
        setup();
        var c=cell("a"); var square=new HexMapRepository.Square(160,320);
        when(repo.layers()).thenReturn(new HexMapRepository.Layers(true,true));
        when(repo.cells(List.of(c),5000)).thenReturn(Map.of("a",new HexMapRepository.Geo(960001,1920001,1d)));
        var boundary=List.of(List.of(127d,37d),List.of(127.06,37d),List.of(127.06,37.06),List.of(127d,37d));
        when(repo.speciesSquares(java.util.Set.of(square),6000)).thenReturn(Map.of(square,boundary));
        var result=service.evaluate(actor,1,List.of(c));
        assertThat(result.pressures()).isEmpty();assertThat(result.groups()).isEmpty();
        assertThat(result.cells().get(0).nearM()).isEqualTo(10);
        assertThat(result.cells().get(0).species()).isTrue();
        assertThat(result.speciesAreas()).containsExactly(boundary);
        assertThat(service.params(actor,1).assessmentId()).isNull();
    }
    @Test void 빈목록_초과목록_중복번호는_공간질의전_거절한다() {
        setup();var c=cell("a");
        assertThatThrownBy(()->service.evaluate(actor,1,List.of())).isInstanceOf(HexInputException.class);
        assertThatThrownBy(()->service.evaluate(actor,1,java.util.Collections.nCopies(3001,c))).isInstanceOf(HexInputException.class);
        assertThatThrownBy(()->service.evaluate(actor,1,List.of(c,c))).isInstanceOf(HexInputException.class);
        verify(repo,never()).layers();
    }
    @Test void 자료가_없으면_종조회도_하지_않고_거리null을_보존한다() {
        setup();var c=cell("a");
        when(repo.layers()).thenReturn(new HexMapRepository.Layers(false,false));
        when(repo.cells(List.of(c),5000)).thenReturn(Map.of("a",new HexMapRepository.Geo(960001,1920001,null)));
        var result=service.evaluate(actor,1,List.of(c));
        assertThat(result.cells().get(0).distance()).isEqualTo(HexMapRules.Distance.NO_DATA);
        assertThat(result.cells().get(0).nearM()).isNull();
        verify(repo,never()).speciesSquares(any(),anyDouble());
    }
}
