package kr.terre.domain.species.model;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SpeciesDisplaySelectionTest {
    private static final String EXTRA="source.aaaaaaaaaaaaaaaaaaaa";
    private static final List<SpeciesDisplaySelection.Field> AVAILABLE=java.util.stream.Stream.concat(
            SpeciesDisplaySelection.BASE.stream(),java.util.stream.Stream.of(new SpeciesDisplaySelection.Field(EXTRA,"명명자"))).toList();
    private final RegionSpecies.Card card=new RegionSpecies.Card("101","가상종","Testus alpha","조류","I",
            null,null,null,Map.of(EXTRA,"작가", "source.bbbbbbbbbbbbbbbbbbbb","비공개 위치"));

    @Test void 중복_알수없는키_누락_필드목록을_거절한다() {
        for (List<String> fields:List.of(List.of("ktsn","ktsn"),List.of("geom"),List.of("source.bbbbbbbbbbbbbbbbbbbb")))
            assertThatThrownBy(() -> SpeciesDisplaySelection.validate(fields,AVAILABLE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpeciesDisplaySelection.validate(null,AVAILABLE)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 선택_순서를_유지하고_빈목록은_숨김으로_허용한다() {
        assertThat(SpeciesDisplaySelection.validate(List.of(EXTRA,"ktsn"),AVAILABLE)).containsExactly(EXTRA,"ktsn");
        assertThat(SpeciesDisplaySelection.validate(List.of(),AVAILABLE)).isEmpty();
    }
    @Test void 숨긴_기본값과_선택하지않은_원본값은_응답에서_제외한다() {
        var selected=new SpeciesDisplaySelection(List.of("ktsn",EXTRA),AVAILABLE,true);
        var visible=selected.project(card,SpeciesCardPolicy.read(null,null).display(card),true).fields();
        assertThat(visible).doesNotContainKeys("koreanName","scientificName","taxonGroup","sourceFields","headers","values");
        assertThat(visible.get("displayFields")).isEqualTo(List.of(Map.of("key","ktsn","label","종 번호","value","101"),
                Map.of("key",EXTRA,"label","명명자","value","작가")));
        assertThat(visible.toString()).doesNotContain("비공개 위치");
    }
    @Test void 기존카드에서_숨긴_기본정보를_새목록으로_복구하지않는다() {
        var selected=new SpeciesDisplaySelection(List.of("ktsn","koreanName"),AVAILABLE,true);
        var visible=selected.project(card,SpeciesCardPolicy.read("ktsn",null).display(card),true).fields();
        assertThat(visible).doesNotContainKey("koreanName");
        assertThat(visible.get("displayFields")).isEqualTo(List.of(Map.of("key","ktsn","label","종 번호","value","101")));
    }
    @Test void 잘못된_설정과_기존_전체숨김은_모든_정보를_숨긴다() {
        assertThat(new SpeciesDisplaySelection(List.of(),AVAILABLE,false)
                .project(card,SpeciesCardPolicy.read(null,null).display(card),true).fields()).isEmpty();
        assertThat(new SpeciesDisplaySelection(List.of(EXTRA),AVAILABLE,true)
                .project(card,SpeciesCardPolicy.read("",null).display(card),true).fields()).isEmpty();
    }
    @Test void 선택한_원본_빈값은_null로_반환한다() {
        Map<String,String> source = new java.util.LinkedHashMap<>();
        source.put(EXTRA,null);
        var noValue=new RegionSpecies.Card("101","가상종","Testus alpha","조류","I",null,null,null,source);
        var visible=new SpeciesDisplaySelection(List.of(EXTRA),AVAILABLE,true)
                .project(noValue,SpeciesCardPolicy.read(null,null).display(noValue),true).fields();
        var field=(Map<?,?>)((List<?>)visible.get("displayFields")).get(0);
        assertThat(field.get("value")).isNull();
    }
    @Test void 해당_원본에서_허용되지않은_항목은_현재목록에있어도_제외한다() {
        var oldOriginal=new RegionSpecies.Card("101","가상종","Testus alpha","조류","I",null,null,null);
        var visible=new SpeciesDisplaySelection(List.of("ktsn",EXTRA),AVAILABLE,true)
                .project(oldOriginal,SpeciesCardPolicy.read(null,null).display(oldOriginal),true).fields();
        assertThat(visible.get("displayFields")).isEqualTo(List.of(Map.of("key","ktsn","label","종 번호","value","101")));
    }
}
