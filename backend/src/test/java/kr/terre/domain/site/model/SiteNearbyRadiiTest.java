package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** app_setting의 km 문자열을 주변 조회 응답에서 쓸 m 단위 반경으로 바꾸는 규칙이다. */
class SiteNearbyRadiiTest {

    @Test
    void 설정의_km_반경을_m로_바꾸고_작은_순서로_중복을_제거한다() {
        // 준비(Given): analysis.radii_km은 순서가 섞이고 3 km가 중복된 문자열이다.
        String radiiKm = "5, 1, 3, 3";
        // 준비(Given): analysis.core_radius_km은 분석 반경에 들어 있는 3 km다.
        String coreRadiusKm = "3";
        // 준비(Given): species.min_display_radius_km은 5 km다.
        String speciesMinRadiusKm = "5";

        // 실행(When): 세 설정 문자열을 함께 해석해 모두 m 단위인 값 객체를 만든다.
        SiteNearbyRadii radii = SiteNearbyRadii.fromKm(radiiKm, coreRadiusKm, speciesMinRadiusKm);

        // 검증(Then): 1·3·5 km만 남고 각각 1000·3000·5000 m로 오름차순 정렬된다.
        assertThat(radii.radiiM()).containsExactly(1000, 3000, 5000);
        // 검증(Then): 민감지역 근접 기준 3 km는 3000 m가 된다.
        assertThat(radii.coreRadiusM()).isEqualTo(3000);
        // 검증(Then): 보호종 최소 공개 반경 5 km는 5000 m가 된다.
        assertThat(radii.speciesMinRadiusM()).isEqualTo(5000);
    }

    @Test
    void 기준_반경이_분석_반경_목록에_없으면_설정을_거절한다() {
        // 준비(Given): 분석 반경 1·3·5 km 중에는 기준 반경 2 km가 없다.
        String radiiKm = "1,3,5";
        // 준비(Given): 목록에 없는 기준 반경은 임의로 가장 가까운 값으로 바꾸면 안 된다.
        String coreRadiusKm = "2";
        // 준비(Given): 보호종 최소 공개 반경은 이 실패와 무관한 5 km다.
        String speciesMinRadiusKm = "5";

        // 실행(When): 기준 반경이 목록에 없는 세 설정을 해석한다.
        // 검증(Then): 잘못된 기준 반경을 뜻하는 예외가 나야 하며 임의 기본값으로 넘어가면 안 된다.
        assertThatThrownBy(() -> SiteNearbyRadii.fromKm(radiiKm, coreRadiusKm, speciesMinRadiusKm))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("기준 반경");
    }

    @ParameterizedTest(name = "analysis.radii_km={0}")
    @ValueSource(strings = {"0,3,5", "2147484,3,5"})
    void 비양수_또는_m_정수_범위를_넘는_km_설정은_거절한다(String radiiKm) {
        // 준비(Given): 0 km는 반경이 아니고 2147484 km는 m로 바꾸면 int 최대값을 넘는다.
        String coreRadiusKm = "3";
        // 준비(Given): 보호종 최소 공개 반경은 정상인 5 km로 두어 분석 반경 오류만 확인한다.
        String speciesMinRadiusKm = "5";

        // 실행(When): 잘못된 분석 반경 문자열을 m 단위로 해석하려 한다.
        // 검증(Then): 0이나 오버플로 값을 정상 반경으로 저장하지 않고 설정 오류로 거절한다.
        assertThatThrownBy(() -> SiteNearbyRadii.fromKm(radiiKm, coreRadiusKm, speciesMinRadiusKm))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("반경");
    }

    @Test
    void 직접_만들어도_비양수_반경은_허용하지_않는다() {
        // 준비(Given): 기준 반경 3000 m는 목록에 있지만 첫 분석 반경은 0 m다.
        List<Integer> radiiM = List.of(0, 3000);

        // 실행(When): 문자열 해석을 거치지 않고 값 객체를 직접 만든다.
        // 검증(Then): 값 객체 자체가 잘못된 0 m 반경을 거절해야 한다.
        assertThatThrownBy(() -> new SiteNearbyRadii(radiiM, 3000, 5000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("반경");
    }

    @Test
    void 직접_만들어도_기준_반경이_목록에_없으면_거절한다() {
        // 준비(Given): 분석 반경은 1000·3000 m이고 기준 반경 2000 m는 빠져 있다.
        List<Integer> radiiM = List.of(1000, 3000);

        // 실행(When): 문자열 해석을 우회해 값 객체를 직접 만든다.
        // 검증(Then): 기준 반경이 목록에 없다는 불변식 위반을 거절해야 한다.
        assertThatThrownBy(() -> new SiteNearbyRadii(radiiM, 2000, 5000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("기준 반경");
    }
}