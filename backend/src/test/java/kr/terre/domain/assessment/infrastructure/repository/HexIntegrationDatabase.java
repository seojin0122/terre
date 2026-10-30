package kr.terre.domain.assessment.infrastructure.repository;

/** 합성 테스트 DB명과 로컬·CI 전용 호스트를 함께 제한한다. 실제 자료가 있는 DB는 받지 않는다. */
final class HexIntegrationDatabase {
    private HexIntegrationDatabase() {}

    static boolean accepts(String url) {
        // postgres는 CI의 PostGIS 서비스 별칭이며 임의의 외부 호스트는 허용하지 않는다.
        return url != null && url.matches(
                "jdbc:postgresql://(?:127\\.0\\.0\\.1|localhost|postgres):[0-9]+/terre_tiles_test(?:\\?.*)?");
    }
}
