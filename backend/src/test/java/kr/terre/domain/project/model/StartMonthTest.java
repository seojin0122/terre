package kr.terre.domain.project.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class StartMonthTest {
    @ParameterizedTest
    @ValueSource(strings = {"0001-01", "2026-10", "9999-12"})
    void 실제_네자리_연월만_받는다(String value) {
        assertThat(new StartMonth(value).value()).isEqualTo(value);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "2026-1", "2026-00", "2026-13", "0000-01", "26-10", "10000-01",
            "2026-10-01", " 2026-10", "2026-10 ", "２０２６-１０", "2026/10"})
    void 잘못된_연월은_거절한다(String value) {
        assertThatThrownBy(() -> new StartMonth(value)).isInstanceOf(IllegalArgumentException.class);
    }
}
