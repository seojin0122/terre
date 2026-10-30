package kr.terre.domain.assessment.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** DB 연결 없이도 CI 별칭 허용과 공유 개발 DB 차단이 퇴행하지 않게 한다. */
class HexIntegrationDatabaseTest {
    @ParameterizedTest
    @ValueSource(strings={
            "jdbc:postgresql://127.0.0.1:15437/terre_tiles_test",
            "jdbc:postgresql://localhost:5432/terre_tiles_test",
            "jdbc:postgresql://postgres:5432/terre_tiles_test",
            "jdbc:postgresql://postgres:5432/terre_tiles_test?sslmode=disable"
    })
    void 로컬과_CI의_명시된_합성_DB만_허용한다(String url) {
        assertThat(HexIntegrationDatabase.accepts(url)).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings={
            "", "jdbc:postgresql://postgres:5432/terre",
            "jdbc:postgresql://127.0.0.1:15437/terre_63_preview",
            "jdbc:postgresql://localhost:5432/terre_develop",
            "jdbc:postgresql://postgres:5432/terre_tiles_test_other",
            "jdbc:postgresql://shared.example:5432/terre_tiles_test",
            "jdbc:postgresql://postgres.example:5432/terre_tiles_test"
    })
    void 공유개발_DB명과_그밖의_호스트는_거부한다(String url) {
        assertThat(HexIntegrationDatabase.accepts(url)).isFalse();
    }
}
