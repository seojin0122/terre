package kr.terre.domain.map.infrastructure;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.map.model.MapLayer;
import kr.terre.domain.map.model.MapLayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 공개 레이어만 읽고 등록자·파일 정보는 조회하지 않는다. */
@Repository
@RequiredArgsConstructor
public class JdbcMapLayerRepository implements MapLayerRepository {

    private static final String PARK_BUFFER = "NATIONAL_PARK_3KM";
    private static final String NP_BUFFER_SOURCE = "NP_BUFFER";
    private static final String VWORLD_SOURCE = "PROTECTED_VWORLD";
    private static final Set<String> VWORLD_KINDS = Set.of("NATIONAL_PARK", "PROVINCIAL_PARK", "COUNTY_PARK",
            "WETLAND", "MARINE_PROTECTED", "WILDLIFE_PROTECTION", "FOREST_PROTECTION", "BAEKDUDAEGAN", "WATER_SOURCE");

    // 공개 레이어 조회를 세 걸음으로 나눈다. 줄 수를 줄이는 집계는 SQL 에 남기고,
    // 줄마다 고르기만 하는 규칙(coalesce 사슬, 종류 → 자료원 연결)은 Java 로 옮겼다.
    //
    //   1단계 READ_PUBLIC_KINDS      보여 줄 레이어 종류 (열 줄 남짓)
    //   2단계 READ_FEATURE_METADATA  종류별 도형 출처·기준일 (도형 2만 → 종류 수만큼으로 줄인다)
    //   3단계 READ_DATA_SOURCES      자료원 표 전체 (아홉 줄)

    /** 1단계. 보여 줄 레이어 종류. 종류에 직접 적힌 출처는 빈 문자열을 여기서 null 로 바꿔 둔다. */
    private static final String READ_PUBLIC_KINDS = """
            SELECT code,name,color,default_on,sensitive_area,sensitive_type,
                   nullif(btrim(source),'') AS source,ref_date::text AS ref_date
            FROM protected_kind WHERE is_public ORDER BY sort, code
            """;

    /**
     * 2단계. 종류별로 도형에 적힌 출처를 모으고 가장 늦은 기준일을 고른다.
     *
     * <p>{@code string_agg} 와 {@code max} 는 SQL 에 남긴다. 도형이 2만 개라 여기서 줄이지 않으면
     * 전부 Java 로 가져오게 된다. 결과는 종류 수만큼, 열 줄 남짓이다.
     */
    private static final String READ_FEATURE_METADATA = """
            SELECT kind,
                   string_agg(DISTINCT nullif(btrim(source), ''), ' · '
                              ORDER BY nullif(btrim(source), '')) AS source,
                   max(source_date)::text AS ref_date
            FROM active_protected_area GROUP BY kind
            """;

    /** 3단계. 자료원 표 전체. 아홉 줄뿐이라 통째로 읽어 Java 가 종류에 연결한다. */
    private static final String READ_DATA_SOURCES = """
            SELECT code,name,provider,nullif(btrim(as_of),'') AS as_of FROM data_source
            """;

    /** 종류별로 도형에서 모은 출처와 기준일. */
    private record FeatureMetadata(String source, String refDate) {
    }

    /** 자료원 표 한 줄. name·provider 는 NOT NULL 이다. */
    private record DataSource(String name, String provider, String asOf) {
    }

    private final JdbcTemplate db;

    @Override
    public List<MapLayer> findPublicLayers() {
        // 1) 2·3단계를 먼저 읽어 둔다. 둘 다 열 줄 안팎이라 통째로 들고 있어도 된다.
        Map<String, FeatureMetadata> featureByKind = new HashMap<>();
        db.query(READ_FEATURE_METADATA, rs -> {
            featureByKind.put(rs.getString("kind"),
                    new FeatureMetadata(rs.getString("source"), rs.getString("ref_date")));
        });
        Map<String, DataSource> dataSourceByCode = new HashMap<>();
        db.query(READ_DATA_SOURCES, rs -> {
            dataSourceByCode.put(rs.getString("code"), new DataSource(rs.getString("name"),
                    rs.getString("provider"), rs.getString("as_of")));
        });

        // 2) 1단계를 읽으면서 출처와 기준일을 골라 붙인다.
        return db.query(READ_PUBLIC_KINDS, (rs, row) -> {
            String kind = rs.getString("code");
            FeatureMetadata feature = featureByKind.get(kind);
            DataSource dataSource = dataSourceByCode.get(dataSourceCodeOf(kind));
            return new MapLayer(kind, rs.getString("name"), rs.getString("color"),
                    rs.getBoolean("default_on"), rs.getBoolean("sensitive_area"), rs.getString("sensitive_type"),
                    sourceLabel(rs.getString("source"), feature, dataSource),
                    refDate(rs.getString("ref_date"), feature, dataSource));
        });
    }

    /** 레이어 종류에 딸린 자료원 코드. 연결된 자료원이 없으면 null 이다. */
    private static String dataSourceCodeOf(String kind) {
        if (PARK_BUFFER.equals(kind)) return NP_BUFFER_SOURCE;
        if (VWORLD_KINDS.contains(kind)) return VWORLD_SOURCE;
        return null;
    }

    /**
     * 출처 문구를 고른다. 종류에 직접 적힌 값 → 도형에서 모은 값 → 자료원 표 순이다.
     *
     * <p>도형에서 모은 값을 쓸 때는 앞에 제공 기관을 덧붙인다. 다만 기관 이름이 비었거나
     * 이미 그 문구 안에 들어 있으면 그대로 둔다.
     *
     * <p>비었는지는 {@code isBlank()} 로 본다. SQL 의 {@code nullif(btrim(provider),'')} 은 공백(U+0020)만
     * 떼지만 {@code isBlank()} 는 탭·줄바꿈도 세므로, 탭만으로 된 기관 이름이 있으면 결과가 갈린다.
     * 지금 자료에는 그런 행이 없다 ({@code data_source} 9행 중 탭·줄바꿈 0행, 앞뒤 공백 0행, 공백뿐 0행).
     */
    private static String sourceLabel(String kindSource, FeatureMetadata feature, DataSource dataSource) {
        if (kindSource != null) return kindSource;
        String provider = dataSource == null || dataSource.provider().isBlank() ? null : dataSource.provider();
        if (feature != null && feature.source() != null) {
            if (provider == null || feature.source().contains(provider)) return feature.source();
            return provider + " · " + feature.source();
        }
        if (dataSource == null) return null;
        // concat_ws(' · ', provider, name) 과 같다. 둘 다 NOT NULL 이라 늘 구분자로 이어진다.
        return dataSource.provider() + " · " + dataSource.name();
    }

    /** 기준일을 고른다. 종류에 적힌 값 → 도형에서 모은 가장 늦은 날 → 자료원 표 순이다. */
    private static String refDate(String kindRefDate, FeatureMetadata feature, DataSource dataSource) {
        if (kindRefDate != null) return kindRefDate;
        if (feature != null && feature.refDate() != null) return feature.refDate();
        return dataSource == null ? null : dataSource.asOf();
    }

    @Override
    public String findFeatureRevision() {
        // xmin 은 도형을 같은 개수로 UPDATE 하거나 재적재해도 바뀌므로 큰 좌표 값을 해시할 필요가 없다.
        return db.queryForObject("""
                SELECT md5(coalesce(string_agg(a.id::text || ':' || p.xmin::text, ',' ORDER BY a.id), ''))
                FROM active_protected_area a
                JOIN protected_area p ON p.id = a.id
                """, String.class);
    }
}
