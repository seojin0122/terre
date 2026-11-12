package kr.terre.domain.region.infrastructure.repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.region.model.*;
import kr.terre.global.spatial.ProtectedAreaDisplaySql;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcRegionRepository implements RegionRepository {
    private final JdbcTemplate db;
    private static final String COLUMNS = "code,name,full_name,level,parent_code,source,"
            + "ST_XMin(Box3D(geom)) west,ST_YMin(Box3D(geom)) south,"
            + "ST_XMax(Box3D(geom)) east,ST_YMax(Box3D(geom)) north";
    private static final String SELECTED = """
            WITH selected AS (SELECT geom FROM admin_region WHERE code = ANY(string_to_array(?, ','))),
            region AS (SELECT ST_UnaryUnion(ST_Collect(geom)) geom FROM selected)
            """;
    // 보호지역 요약은 다섯 걸음으로 나눠 따로 조회한다. 앞 단계의 결과(번호 · 도형)를 다음 단계에 넘기고,
    // 목록 · 개수 · 비율은 Java 에서 만든다. RegionService 가 REPEATABLE_READ 읽기 트랜잭션이라 같은 시점을 본다.
    //
    //   1단계 HAS_PUBLIC_AREAS      "공개 자료가 있나"          → 참 · 거짓 (없으면 자료 없음)
    //   2단계 FIND_OVERLAPPING_IDS  "어느 보호지역이 닿나"      → 원본 번호 목록 (자르지 않음)
    //   3단계 READ_DISPLAY_GROUPS   "그게 어느 표시 그룹인가"   → 원본 번호 → 대표 ID · 기준일 · 이름 · 종류 · 출처
    //   4단계 READ_CLIPPED_GROUPS   "그룹별로 얼마나 겹치나"    → 대표 ID → 겹친 면적 · 잘린 도형 (공간 교차는 여기서만)
    //   5단계 UNION_AREA            "그룹들을 합치면 얼마인가"  → 합계 면적 (4단계 도형만 합침, 원본과 다시 교차하지 않음)

    /** 합계에서 빼는 3km 참고 영역 종류 */
    private static final String BUFFER_KIND = "NATIONAL_PARK_3KM";

    /** 1단계. 공개 본 자료(3km 참고 영역 제외)가 하나라도 있는가. */
    private static final String HAS_PUBLIC_AREAS = "SELECT EXISTS(SELECT 1 FROM active_protected_area WHERE kind<>?)";

    /** 2단계. 선택 지역과 닿는 공개 보호지역의 <b>원본 번호만</b> 고른다. 공간 인덱스로 후보를 좁히고 실제로 닿는지만 본다. */
    private static final String FIND_OVERLAPPING_IDS = SELECTED + """
            SELECT p.id
            FROM region r
            JOIN active_protected_area p ON p.geom && r.geom AND ST_Intersects(p.geom, r.geom)
            """;

    /**
     * 3단계. 2단계 번호가 속한 표시 그룹. 대표 ID(가장 작은 번호)와 기준일(가장 늦은 날)은
     * 선택 지역 밖 조각까지 포함한 공개 그룹 전체에서 정한다(지도와 같은 공용 정의).
     */
    private static final String READ_DISPLAY_GROUPS = "WITH " + ProtectedAreaDisplaySql.IDENTITIES + """
            SELECT d.raw_id, d.display_id, d.source_date, p.kind, k.name kind_name, p.name, p.source
            FROM protected_display_ids d
            JOIN active_protected_area p ON p.id = d.raw_id
            JOIN protected_kind k ON k.code = p.kind
            WHERE d.raw_id = ANY(?::bigint[])
            """;

    /**
     * 4단계. 2단계 번호의 도형을 선택 지역 안으로 잘라, 3단계 대표 ID 끼리 합친다.
     * 경계만 닿아 면적이 0 인 조각은 버린다. 합계에 다시 쓸 그룹 도형(WKB)과 선택 지역 면적도 함께 돌려준다.
     */
    private static final String READ_CLIPPED_GROUPS = SELECTED + """
            , clipped AS (
                SELECT m.display_id, p.id raw_id, ST_Intersection(p.geom, r.geom) geom
                FROM unnest(?::bigint[], ?::bigint[]) m(raw_id, display_id)
                JOIN active_protected_area p ON p.id = m.raw_id
                CROSS JOIN region r
            ), grouped AS (
                SELECT display_id, ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
                FROM clipped WHERE ST_Area(geom) > 0
                GROUP BY display_id
            )
            SELECT g.display_id, ST_Area(g.geom::geography)/1000000 area, ST_AsBinary(g.geom) shape,
                   ST_Area(r.geom::geography)/1000000 region_area
            FROM grouped g CROSS JOIN region r
            """;

    /** 5단계. 4단계 그룹 도형들을 합친 면적(km²). 그룹끼리 겹친 곳은 한 번만 센다. */
    private static final String UNION_AREA = """
            SELECT ST_Area(ST_UnaryUnion(ST_Collect(ST_GeomFromWKB(shape, 4326)))::geography)/1000000
            FROM unnest(?::bytea[]) shape
            """;

    /** 3단계 한 줄: 원본 하나가 속한 표시 그룹과 그 그룹의 표시 정보 */
    private record DisplayGroup(long rawId, long displayId, String sourceDate, String kind, String kindName,
                                String name, String source) {}

    /** 4단계 한 줄: 표시 그룹 하나가 선택 지역과 겹친 면적과 잘린 도형 */
    private record ClippedGroup(long displayId, double km2, byte[] shape, double regionKm2) {}

    @Override public List<Region> search(List<String> words) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM admin_region WHERE level IN ('SGG','EMD')");
        List<Object> args = new ArrayList<>();
        for (String word : words) {
            sql.append(" AND (name ILIKE ? ESCAPE '!' OR full_name ILIKE ? ESCAPE '!')");
            String pattern = like(word);
            args.add(pattern);
            args.add(pattern);
        }
        sql.append(" ORDER BY name,code LIMIT 30");
        return db.query(sql.toString(), this::region, args.toArray());
    }
    private String like(String query) { return "%" + query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"; }

    @Override public List<Region> children(String parentCode) {
        return db.query("SELECT " + COLUMNS + " FROM admin_region WHERE "
                + (parentCode == null ? "level='SIDO' AND parent_code IS NULL" : "parent_code=? AND level=(SELECT CASE level WHEN 'SIDO' THEN 'SGG' WHEN 'SGG' THEN 'EMD' END FROM admin_region WHERE code=?)")
                + " ORDER BY name,code", this::region, parentCode == null ? new Object[]{} : new Object[]{parentCode,parentCode});
    }
    @Override public List<Region> find(List<String> codes) {
        return db.query("SELECT " + COLUMNS + " FROM admin_region WHERE code=ANY(string_to_array(?,',')) ORDER BY code",
                this::region, String.join(",",codes));
    }
    @Override public RegionGeometry geometry(List<String> codes) {
        return db.queryForObject(SELECTED + """
                SELECT ST_Area(r.geom::geography)/1000000 area,
                       ST_XMin(Box3D(r.geom)) west,ST_YMin(Box3D(r.geom)) south,
                       ST_XMax(Box3D(r.geom)) east,ST_YMax(Box3D(r.geom)) north,
                       ST_X(ST_PointOnSurface(r.geom)) lng,ST_Y(ST_PointOnSurface(r.geom)) lat,
                       (SELECT sum(ST_Area(geom)) FROM selected)-ST_Area(r.geom)>1e-12 overlapping
                FROM region r
                """, (rs,n) -> new RegionGeometry(rs.getDouble("area"), bbox(rs),
                List.of(rs.getDouble("lng"),rs.getDouble("lat")),rs.getBoolean("overlapping")), String.join(",",codes));
    }
    /** 선택 지역의 보호지역 목록과 합계. 단계별 쿼리는 위 1~5단계 설명을 따른다. */
    @Override public ProtectedSummary protectedAreas(List<String> codes) {
        // 1) 1단계 — 공개 본 자료가 하나도 없으면 교차를 계산하지 않고 "자료 없음"으로 답한다.
        if (!hasPublicAreas()) return new ProtectedSummary(false, List.of(), null);
        String joinedCodes = String.join(",", codes);

        // 2) 2단계 — 선택 지역과 닿는 원본 번호만 고른다. 하나도 없으면 자료는 있지만 실제 0 건이다.
        List<Long> rawIds = db.queryForList(FIND_OVERLAPPING_IDS, Long.class, joinedCodes);
        if (rawIds.isEmpty()) return new ProtectedSummary(true, List.of(), new ProtectedSummary.Total(0, 0, 0));

        // 3) 3단계 — 원본마다 표시 그룹을 읽고, 대표 ID 로 그룹의 표시 정보를 찾을 수 있게 모은다.
        List<DisplayGroup> displayGroups = db.query(READ_DISPLAY_GROUPS, this::displayGroup, toSqlArray(rawIds));
        Map<Long, DisplayGroup> groupInfo = new HashMap<>();
        displayGroups.forEach(group -> groupInfo.putIfAbsent(group.displayId(), group));

        // 4) 4단계 — 원본을 선택 지역 안으로 잘라 대표 ID 끼리 합친다. 무거운 공간 교차는 이 한 번뿐이다.
        //    원본 번호와 대표 ID 를 같은 순서의 두 배열로 넘겨 SQL 에서 짝지어 쓴다.
        List<ClippedGroup> clipped = db.query(READ_CLIPPED_GROUPS, this::clippedGroup, joinedCodes,
                toSqlArray(displayGroups.stream().map(DisplayGroup::rawId).toList()),
                toSqlArray(displayGroups.stream().map(DisplayGroup::displayId).toList()));

        // 5) 목록 — 잘린 면적에 표시 정보를 붙이고, 면적이 큰 순서 · 같으면 대표 ID 순서로 놓는다(3km 참고 영역도 보인다).
        double regionKm2 = clipped.isEmpty() ? 0 : clipped.get(0).regionKm2();
        List<ProtectedSummary.Overlap> areas = clipped.stream()
                .sorted(Comparator.comparingDouble(ClippedGroup::km2).reversed()
                        .thenComparingLong(ClippedGroup::displayId))
                .map(group -> overlap(group, groupInfo.get(group.displayId()), regionKm2))
                .toList();

        // 6) 합계 — 3km 참고 영역은 지정 보호지역이 아니라서 빼고, 남은 그룹 도형으로 개수 · 합친 면적 · 비율을 만든다.
        List<byte[]> counted = clipped.stream()
                .filter(group -> !BUFFER_KIND.equals(groupInfo.get(group.displayId()).kind()))
                .map(ClippedGroup::shape).toList();
        return new ProtectedSummary(true, areas, total(counted, regionKm2));
    }

    private boolean hasPublicAreas() {
        return Boolean.TRUE.equals(db.queryForObject(HAS_PUBLIC_AREAS, Boolean.class, BUFFER_KIND));
    }

    /** 3km 참고 영역을 뺀 그룹들의 개수 · 합친 면적 · 지역 대비 비율. 그룹이 없으면 DB 를 부르지 않고 0 이다. */
    private ProtectedSummary.Total total(List<byte[]> shapes, double regionKm2) {
        // 1) 합칠 그룹이 없으면 DB 를 부르지 않고 0 건 · 0 km² · 0 비율이다.
        if (shapes.isEmpty()) return new ProtectedSummary.Total(0, 0, 0);
        // 2) 그룹끼리 겹친 곳을 한 번만 세도록 그룹 도형을 DB 에서 합쳐 면적을 구한다.
        double km2 = unionKm2(shapes);
        // 3) 개수는 그룹 수, 비율은 합친 면적을 지역 면적으로 나눈 값이다.
        return new ProtectedSummary.Total(shapes.size(), km2, share(km2, regionKm2));
    }

    private double unionKm2(List<byte[]> shapes) {
        return db.query(connection -> {
            // 1) 합집합 면적 SQL 을 준비한다.
            PreparedStatement statement = connection.prepareStatement(UNION_AREA);
            // 2) 그룹 도형(WKB)을 bytea 배열 하나로 넘긴다. PgJDBC 는 byte[][] 로만 받는다(Object[] 안의 byte[] 는 거절).
            statement.setArray(1, connection.createArrayOf("bytea", shapes.toArray(new byte[0][])));
            return statement;
            // 3) 결과는 한 줄 한 칸(km²)이다.
        }, (ResultSet rs) -> rs.next() ? rs.getDouble(1) : 0);
    }

    private DisplayGroup displayGroup(ResultSet rs, int n) throws SQLException {
        return new DisplayGroup(rs.getLong("raw_id"), rs.getLong("display_id"), rs.getString("source_date"),
                rs.getString("kind"), rs.getString("kind_name"), rs.getString("name"), rs.getString("source"));
    }

    private ClippedGroup clippedGroup(ResultSet rs, int n) throws SQLException {
        return new ClippedGroup(rs.getLong("display_id"), rs.getDouble("area"), rs.getBytes("shape"),
                rs.getDouble("region_area"));
    }

    /** 목록 한 항목: 4단계의 면적에 3단계의 표시 정보를 붙이고, 비율은 Java 에서 나눈다. */
    private static ProtectedSummary.Overlap overlap(ClippedGroup clipped, DisplayGroup group, double regionKm2) {
        return new ProtectedSummary.Overlap(clipped.displayId(), group.kind(), group.kindName(), group.name(),
                clipped.km2(), share(clipped.km2(), regionKm2), group.source(), group.sourceDate());
    }

    /** 번호 목록을 PostgreSQL 배열 값("{1,2,3}")으로 만든다. SQL 에서는 ?::bigint[] 로 받는다. */
    private static String toSqlArray(List<Long> values) {
        return "{" + String.join(",", values.stream().map(String::valueOf).toList()) + "}";
    }

    /** 지역 면적이 0 이면 비율도 0 (기존 SQL 의 NULLIF → 0 과 같다) */
    private static double share(double km2, double regionKm2) {
        return regionKm2 == 0 ? 0 : km2 / regionKm2;
    }
    private Region region(ResultSet rs,int n) throws SQLException {
        return new Region(rs.getString("code"),rs.getString("name"),rs.getString("full_name"),RegionLevel.valueOf(rs.getString("level")),
                rs.getString("parent_code"),bbox(rs),rs.getString("source"));
    }
    private List<Double> bbox(ResultSet rs) throws SQLException {
        return List.of(rs.getDouble("west"),rs.getDouble("south"),rs.getDouble("east"),rs.getDouble("north"));
    }
}
