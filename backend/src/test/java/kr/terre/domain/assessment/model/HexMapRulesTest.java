package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HexMapRulesTest {
    static HexSettings settings() { return new HexSettings(9,6,1,5,List.of(1d,3d,5d),10,5,4,3); }

    @Test void 반올림전_거리로_경계를_판단하고_1m를_내부로_오인하지_않는다() {
        var s=settings();
        assertThat(HexMapRules.cell("a",0d,false,true,s).distance()).isEqualTo(HexMapRules.Distance.INSIDE);
        var one=HexMapRules.cell("b",1d,false,true,s);
        assertThat(one.distance()).isEqualTo(HexMapRules.Distance.WITHIN);
        assertThat(one.nearM()).isEqualTo(10);
        assertThat(HexMapRules.cell("c",1000d,false,true,s).band()).isEqualTo(1);
        var outside=HexMapRules.cell("d",1000.001,false,true,s);
        assertThat(outside.band()).isEqualTo(2);
        assertThat(outside.nearM()).isEqualTo(1010);
        assertThat(HexMapRules.cell("e",5000d,false,true,s).band()).isEqualTo(3);
        assertThat(HexMapRules.cell("f",5000.001,false,true,s).band()).isEqualTo(4);
    }

    @Test void 자료없음과_등록자료범위밖을_구분하고_종격자는_독립적이다() {
        var s=settings();
        var none=HexMapRules.cell("a",null,false,false,s);
        assertThat(none.distance()).isEqualTo(HexMapRules.Distance.NO_DATA);
        assertThat(none.band()).isNull(); assertThat(none.nearM()).isNull();
        var far=HexMapRules.cell("b",null,false,true,s);
        assertThat(far.distance()).isEqualTo(HexMapRules.Distance.BEYOND);
        assertThat(far.band()).isEqualTo(4); assertThat(far.nearM()).isNull();
        var species=HexMapRules.cell("c",null,true,false,s);
        assertThat(species.location()).isEqualTo(HexMapRules.Location.HIGH);
        assertThat(species.reason()).isEqualTo(HexMapRules.Reason.SPECIES);
        assertThat(species.distance()).isEqualTo(HexMapRules.Distance.NO_DATA);
    }

    @Test void 기존매트릭스가_우선하며_압력원본점수와_그룹점수를_구분한다() {
        var context=new HexMapRepository.Context(1L,List.of(
                new HexMapRepository.Pressure("P","고정 이름","H","고정 수준",2),
                new HexMapRepository.Pressure("N","해당없음","NA","해당없음",0),
                new HexMapRepository.Pressure("D","자료없음","ND","자료없음",0)),
                Map.of("H",4),Map.of("HIGH",3,"MID",2),Map.of("H",Map.of("HIGH","REFERENCE")));
        var rules=HexMapRules.pressures(context,settings());
        var p=rules.get(0);
        assertThat(p.score()).isEqualTo(2);
        assertThat(p.name()).isEqualTo("고정 이름");
        assertThat(p.byLocation().get(HexMapRules.Location.HIGH).group()).isEqualTo(HexMapRules.Group.REFERENCE);
        assertThat(p.byLocation().get(HexMapRules.Location.HIGH).product()).isEqualTo(12);
        assertThat(p.byLocation().get(HexMapRules.Location.ND).noLocation()).isTrue();
        assertThat(p.byLocation().get(HexMapRules.Location.ND).product()).isNull();
        var cells=List.of(HexMapRules.cell("a",0d,false,true,settings()),HexMapRules.cell("b",null,false,true,settings()));
        assertThat(HexMapRules.groups(rules,cells).get("P")).containsEntry(HexMapRules.Group.REFERENCE,1).containsEntry(HexMapRules.Group.FIRST,1);
        assertThat(HexMapRules.groups(rules,cells).get("N")).containsEntry(HexMapRules.Group.NOT_RELEVANT,2);
        assertThat(HexMapRules.groups(rules,cells).get("D")).containsEntry(HexMapRules.Group.INCALCULABLE,2);
    }

    @Test void 위치민감도는_거리0이거나_종기록이있으면_HIGH_근접이면_MID_나머지는_ND다() {
        double nearM=1000; // settings() 의 hex.near_km(1km) 와 같은 임계값을 m 단위로 직접 넘긴다
        // 보호지역 안(거리 0)이면 종 기록과 무관하게 HIGH
        assertThat(HexMapRules.location(0d,false,true,nearM)).isEqualTo(HexMapRules.Location.HIGH);
        // 종 기록이 있으면 거리가 없어도(null) HIGH
        assertThat(HexMapRules.location(null,true,true,nearM)).isEqualTo(HexMapRules.Location.HIGH);
        // 임계값(1km) 이내면 MID
        assertThat(HexMapRules.location(900d,false,true,nearM)).isEqualTo(HexMapRules.Location.MID);
        // 임계값 밖이면 ND
        assertThat(HexMapRules.location(1000.001,false,true,nearM)).isEqualTo(HexMapRules.Location.ND);
        // 보호지역 레이어 자체가 없으면(protectedLayer=false) 거리값이 있어도 ND
        assertThat(HexMapRules.location(0d,false,false,nearM)).isEqualTo(HexMapRules.Location.ND);
    }

    @Test void 격자는_음수도_floor를_쓰며_경계는_다음격자에_속한다() {
        assertThat(HexMapRepository.Square.of(5999.999,12000,6000)).isEqualTo(new HexMapRepository.Square(0,2));
        assertThat(HexMapRepository.Square.of(6000,12000,6000)).isEqualTo(new HexMapRepository.Square(1,2));
        assertThat(HexMapRepository.Square.of(-0.001,-6000,6000)).isEqualTo(new HexMapRepository.Square(-1,-1));
    }
}
