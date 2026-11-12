package kr.terre.domain.region.infrastructure.repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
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
    /** 합계에서 빼는 3km 참고 영역 종류 */
    private static final String BUFFER_KIND = "NATIONAL_PARK_3KM";

    /** ① 공개 본 자료(3km 참고 영역 제외)가 하나라도 있는가. 없으면 "자료 없음"으로 답한다. */
    private static final String HAS_PUBLIC_AREAS = "SELECT EXISTS(SELECT 1 FROM active_protected_area WHERE kind<>?)";

    /** ② 선택 지역과 겹치는 공개 보호지역을 지역 안으로 자른 조각. 무거운 공간 교차는 이 단계에서만 한다. */
    private static final String CLIPPED_AREAS = """
            , clipped_areas AS (
                SELECT d.display_id id,p.id raw_id,p.kind,k.name kind_name,p.name,p.source,d.source_date,
                       ST_Intersection(p.geom,r.geom) geom
                FROM region r JOIN active_protected_area p ON p.geom && r.geom AND ST_Intersects(p.geom,r.geom)
                JOIN protected_display_ids d ON d.raw_id=p.id
                JOIN protected_kind k ON k.code=p.kind
            )
            """;

    /** ② 같은 표시 그룹의 조각을 하나로 합친다. 경계만 닿아 면적이 0 인 조각은 버린다. */
    private static final String GROUPED_AREAS = """
            , grouped_areas AS (
                SELECT id,kind,kind_name,name,source,source_date,
                       ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
                FROM clipped_areas WHERE ST_Area(geom)>0
                GROUP BY id,kind,kind_name,name,source,source_date
            )
            """;

    /**
     * ② 그룹별 목록 한 줄: 표시 정보 · 겹친 면적 · 선택 지역 면적, 그리고 합계에 다시 쓸 그룹 도형(WKB).
     * 면적이 큰 순서, 같으면 대표 ID 순서.
     */
    private static final String READ_GROUPED_OVERLAPS = SELECTED + ", " + ProtectedAreaDisplaySql.IDENTITIES
            + CLIPPED_AREAS + GROUPED_AREAS + """
            SELECT o.id,o.kind,o.kind_name,o.name,o.source,o.source_date,
                   ST_Area(o.geom::geography)/1000000 area,
                   ST_Area(r.geom::geography)/1000000 region_area,
                   ST_AsBinary(o.geom) shape
            FROM grouped_areas o CROSS JOIN region r
            ORDER BY area DESC,o.id
            """;

    /** ③ 이미 자른 그룹 도형들을 합친 면적(km²). 그룹끼리 겹친 곳은 한 번만 센다. 보호지역 원본과 다시 교차하지 않는다. */
    private static final String UNION_AREA = """
            SELECT ST_Area(ST_UnaryUnion(ST_Collect(ST_GeomFromWKB(shape,4326)))::geography)/1000000
            FROM unnest(?::bytea[]) shape
            """;

    /** ② 의 한 줄. 목록 항목과, 합계 계산에 넘길 도형 · 지역 면적을 함께 든다. */
    private record GroupedOverlap(ProtectedSummary.Overlap overlap, double regionKm2, byte[] shape) {}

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
    /**
     * 선택 지역의 보호지역 목록과 합계.
     * 교차는 ② 에서 한 번만 계산하고, 목록 · 지정 개수 · 비율은 그 결과로 Java 에서 만든다.
     * 합계 면적만 ③ 에서 ② 의 그룹 도형을 합쳐 구한다. 같은 스냅숏은 RegionService 의 읽기 트랜잭션이 보장한다.
     */
    @Override public ProtectedSummary protectedAreas(List<String> codes) {
        // 1) 공개 본 자료(3km 참고 영역 제외)가 하나도 없으면 교차를 계산하지 않고 "자료 없음"으로 답한다.
        if (!hasPublicAreas()) return new ProtectedSummary(false, List.of(), null);
        // 2) 선택 지역과 겹치는 보호지역을 표시 그룹별로 잘라 읽는다. 무거운 공간 교차는 이 한 번뿐이다.
        List<GroupedOverlap> groups = db.query(READ_GROUPED_OVERLAPS, this::groupedOverlap, String.join(",", codes));
        // 3) 목록은 그룹 행을 그대로 쓴다(3km 참고 영역도 목록에는 보인다).
        List<ProtectedSummary.Overlap> areas = groups.stream().map(GroupedOverlap::overlap).toList();
        // 4) 합계에 넣을 그룹 도형만 고른다. 3km 참고 영역은 지정 보호지역이 아니라서 뺀다.
        List<byte[]> counted = groups.stream()
                .filter(g -> !BUFFER_KIND.equals(g.overlap().kind()))
                .map(GroupedOverlap::shape).toList();
        // 5) 지역 면적은 모든 행에 같은 값으로 실려 오므로 첫 행에서 꺼낸다. 겹친 그룹이 없으면 비율 계산에 쓰이지 않는다.
        double regionKm2 = groups.isEmpty() ? 0 : groups.get(0).regionKm2();
        // 6) 고른 그룹 도형으로 개수 · 합친 면적 · 비율을 만들어 함께 돌려준다.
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

    private GroupedOverlap groupedOverlap(ResultSet rs, int n) throws SQLException {
        // 1) 그룹이 지역과 겹친 면적과 선택 지역 전체 면적을 읽는다.
        double km2 = rs.getDouble("area");
        double regionKm2 = rs.getDouble("region_area");
        // 2) 화면에 보일 목록 항목을 만든다. 비율은 Java 에서 나눈다.
        var overlap = new ProtectedSummary.Overlap(rs.getLong("id"), rs.getString("kind"), rs.getString("kind_name"),
                rs.getString("name"), km2, share(km2, regionKm2), rs.getString("source"), rs.getString("source_date"));
        // 3) 합계 계산에 다시 넘길 그룹 도형과 지역 면적을 목록 항목과 함께 묶는다.
        return new GroupedOverlap(overlap, regionKm2, rs.getBytes("shape"));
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
