package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.setting.model.SettingsRepository;
import kr.terre.domain.site.model.SiteNearbyRadii;
import org.junit.jupiter.api.Test;

/** 설정 도메인의 공개 조회를 통해 주변 조회 반경 세 값을 매번 읽는 계약이다. */
class SiteNearbyRadiiLoaderTest {

    @Test
    void 세_설정을_조회마다_다시_읽어_m_단위_반경으로_전달한다() {
        // 준비(Given): DB 대신 값을 돌려주는 가짜 설정 저장소를 만든다.
        FakeSettingsRepository repository = new FakeSettingsRepository();
        // 준비(Given): 처음 분석 반경은 1·3·5 km다.
        repository.put("analysis.radii_km", "1,3,5");
        // 준비(Given): 처음 민감지역 기준 반경은 3 km다.
        repository.put("analysis.core_radius_km", "3");
        // 준비(Given): 처음 보호종 최소 공개 반경은 5 km다.
        repository.put("species.min_display_radius_km", "5");
        // 준비(Given): 실제 공개 Settings를 가짜 저장소와 연결한다.
        Settings settings = new Settings(repository);
        // 준비(Given): 주변 조회 쪽 컴포넌트에는 공개 Settings만 전달한다.
        SiteNearbyRadiiLoader loader = new SiteNearbyRadiiLoader(settings);

        // 실행(When): 첫 요청에서 세 설정을 읽는다.
        SiteNearbyRadii first = loader.load();

        // 검증(Then): 1·3·5 km가 각각 1000·3000·5000 m로 전달된다.
        assertThat(first.radiiM()).containsExactly(1000, 3000, 5000);
        // 검증(Then): 기준 반경 3 km는 3000 m다.
        assertThat(first.coreRadiusM()).isEqualTo(3000);
        // 검증(Then): 보호종 최소 공개 반경 5 km는 5000 m다.
        assertThat(first.speciesMinRadiusM()).isEqualTo(5000);
        // 검증(Then): 다른 키를 추측하지 않고 약속한 세 키를 한 번씩 읽는다.
        assertThat(repository.requestedKeys).containsExactlyInAnyOrder(
                "analysis.radii_km", "analysis.core_radius_km", "species.min_display_radius_km");

        // 준비(Given): 다음 요청 전에 설정의 분석 반경을 2·4 km로 바꾼다.
        repository.put("analysis.radii_km", "2,4");
        // 준비(Given): 기준 반경도 새 분석 반경에 포함된 4 km로 바꾼다.
        repository.put("analysis.core_radius_km", "4");
        // 준비(Given): 보호종 최소 공개 반경을 2 km로 바꾼다.
        repository.put("species.min_display_radius_km", "2");

        // 실행(When): 같은 컴포넌트로 다음 요청의 반경을 다시 읽는다.
        SiteNearbyRadii second = loader.load();

        // 검증(Then): 이전 값을 캐시에 남기지 않고 2000·4000 m를 받는다.
        assertThat(second.radiiM()).containsExactly(2000, 4000);
        // 검증(Then): 새 기준 반경 4 km는 4000 m다.
        assertThat(second.coreRadiusM()).isEqualTo(4000);
        // 검증(Then): 새 보호종 최소 공개 반경 2 km는 2000 m다.
        assertThat(second.speciesMinRadiusM()).isEqualTo(2000);
        // 검증(Then): 세 설정 키는 두 요청에서 각각 한 번씩 조회돼야 한다.
        assertThat(repository.requestedKeys).containsExactlyInAnyOrder(
                "analysis.radii_km", "analysis.core_radius_km", "species.min_display_radius_km",
                "analysis.radii_km", "analysis.core_radius_km", "species.min_display_radius_km");
    }

    @Test
    void 필수_설정이_없으면_기본값을_만들지_않고_거절한다() {
        // 준비(Given): 가짜 저장소에는 분석 반경과 기준 반경만 있고 보호종 최소 공개 반경은 없다.
        FakeSettingsRepository repository = new FakeSettingsRepository();
        // 준비(Given): 분석 반경은 정상인 1·3·5 km다.
        repository.put("analysis.radii_km", "1,3,5");
        // 준비(Given): 기준 반경도 목록에 포함된 3 km다.
        repository.put("analysis.core_radius_km", "3");
        // 준비(Given): 실제 Settings.get이 없는 키에 대해 null을 돌려주게 연결한다.
        Settings settings = new Settings(repository);
        // 준비(Given): 조회 컴포넌트는 누락 값을 임의의 숫자로 채우면 안 된다.
        SiteNearbyRadiiLoader loader = new SiteNearbyRadiiLoader(settings);

        // 실행(When): 필수 보호종 반경이 없는 설정으로 주변 조회 반경을 읽는다.
        // 검증(Then): 누락된 설정을 명시하는 예외를 던져 잘못된 공개 기준을 만들지 않는다.
        assertThatThrownBy(loader::load)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("보호종 최소 공개 반경");
        // 검증(Then): 누락된 키를 실제로 조회했어야 하며 기본값으로 건너뛰면 안 된다.
        assertThat(repository.requestedKeys).containsExactlyInAnyOrder(
                "analysis.radii_km", "analysis.core_radius_km", "species.min_display_radius_km");
    }

    /** 요청 중 읽은 키를 기록하며 설정값을 바꿀 수 있는 저장소 대역이다. */
    private static final class FakeSettingsRepository implements SettingsRepository {
        // 시험용 설정값은 첫 요청과 다음 요청 사이에 바뀔 수 있다.
        private final Map<String, String> values = new HashMap<>();
        // Settings.get이 실제로 읽은 키를 순서대로 기록한다.
        private final List<String> requestedKeys = new ArrayList<>();

        void put(String key, String value) {
            // 1) 다음 조회에서 돌려줄 문자열 설정값을 넣거나 바꾼다.
            values.put(key, value);
        }

        @Override
        public String find(String key) {
            // 1) 호출한 쪽이 어떤 키를 읽었는지 기록한다.
            requestedKeys.add(key);
            // 2) 없는 키는 null을 돌려 실제 Settings.get의 누락 동작을 재현한다.
            return values.get(key);
        }
    }
}