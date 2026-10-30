package kr.terre.global.spatial;

/** 지도와 지역 요약이 함께 사용하는 읽기 전용 표시 식별자 투영. 원본 행과 도형은 바꾸지 않는다. */
public final class ProtectedAreaDisplaySql {

    private ProtectedAreaDisplaySql() {}

    /**
     * 도형을 합치기 전에 가벼운 속성만으로 전체 공개 그룹의 대표 번호와 기준일을 정한다.
     * 공간 후보 안에서 min(id)를 구하면 타일이나 선택 지역마다 같은 그룹의 번호가 달라진다.
     * 이름·출처를 모르는 원본과 적재기의 공통 대체 이름은 각각 독립된 표시 항목으로 남긴다.
     */
    public static final String IDENTITIES = """
            protected_display_ids AS (
                SELECT id raw_id, min(id) OVER display_group display_id,
                       max(source_date) OVER display_group source_date
                FROM active_protected_area
                WINDOW display_group AS (
                    PARTITION BY kind COLLATE "C", name COLLATE "C", source COLLATE "C",
                        CASE WHEN btrim(name) = '' OR btrim(source) = ''
                                  OR name LIKE '이름 미제공 %' OR name LIKE '이름 없는 %'
                             THEN id END
                )
            )
            """;
}
