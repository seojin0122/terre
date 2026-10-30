package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class HexCellTest {
    static List<List<Double>> ring() {
        return List.of(List.of(126.999,36.999),List.of(127.001,36.999),List.of(127.001,37.001),List.of(126.999,37.001));
    }
    @Test void 유효한_도심과_열린_닫힌_링을_같게_다룬다() {
        var c=HexCell.from("h3",ring());
        assertThat(c.lng()).isCloseTo(127d,within(1e-9));
        assertThat(c.lat()).isCloseTo(37d,within(1e-9));
        var closed=new ArrayList<>(ring());closed.add(ring().get(0));
        assertThat(HexCell.from("h3",closed)).isEqualTo(c);
        c.requireNear(37,127,5);
        assertThatThrownBy(()->c.requireNear(35,127,5)).isInstanceOf(HexInputException.class);
    }
    @Test void 빈값_비정상숫자_국외_중복점_퇴화_자가교차를_거절한다() {
        assertThatThrownBy(()->HexCell.from(null,ring())).isInstanceOf(HexInputException.class);
        assertThatThrownBy(()->HexCell.from("a",null)).isInstanceOf(HexInputException.class);
        for(var point:List.of(Arrays.asList(null,37d),List.of(Double.NaN,37d),List.of(127d,Double.POSITIVE_INFINITY),List.of(120d,37d))) {
            var invalid=new ArrayList<>(ring());invalid.set(0,point);
            assertThatThrownBy(()->HexCell.from("a",invalid)).isInstanceOf(HexInputException.class);
        }
        assertThatThrownBy(()->HexCell.from("a",List.of(List.of(127d,37d),List.of(127.01,37d),List.of(127.02,37d)))).isInstanceOf(HexInputException.class);
        assertThatThrownBy(()->HexCell.from("a",List.of(ring().get(0),ring().get(2),ring().get(1),ring().get(3)))).isInstanceOf(HexInputException.class);
        var duplicates=new ArrayList<>(ring());duplicates.add(ring().get(1));
        assertThatThrownBy(()->HexCell.from("a",duplicates)).isInstanceOf(HexInputException.class);
        assertThatThrownBy(()->HexCell.from("a",java.util.Collections.nCopies(21,List.of(127d,37d)))).isInstanceOf(HexInputException.class);
    }
}
