package kr.terre.domain.region.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kr.terre.domain.region.model.*;
import kr.terre.global.spatial.ProtectedAreaDisplaySql;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcRegionRepository implements RegionRepository {
    private final JdbcTemplate db;
    private static final String COLUMNS = "code,name,full_name,level,parent_code,source,"
            + "ST_XMin(Box3D(geom)) west,ST_YMin(Box3D(geom)) south,"
            + "ST_XMax(Box3D(geom)) east,ST_YMax(Box3D(geom)) north";
    /**
     * 고른 지역의 경계를 하나로 합친 모양을 {@code region} 이라는 이름으로 만드는 SQL 앞부분(WITH, CTE).
     * 혼자서는 실행하지 않고 {@code SELECTED + "SELECT ... FROM region r"} 처럼 뒤 쿼리 앞에 붙인다.
     * {@code selected} · {@code region} 은 테이블이 아니라 이 SQL 이 도는 동안만 있는 임시 결과다.
     * <pre>
     * ? = '1276040000,1276042000'                쉼표로 이은 코드 (동복면, 동면)
     * string_to_array(?, ',')                    → {1276040000, 1276042000}
     * selected : admin_region 에서 그 코드의 geom → 2줄 (동복면 MULTIPOLYGON, 동면 MULTIPOLYGON)
     * ST_Collect(geom)                           → 2줄을 값 하나로 묶음 (GEOMETRYCOLLECTION, 경계선은 그대로)
     * ST_UnaryUnion(...)                         → 하나의 모양으로 합침 (맞닿은 경계는 없어지고 겹친 곳은 한 번만)
     * region   : 1줄, 열 geom                   → POLYGON (130.19 km² = 62.80 + 67.39)
     * </pre>
     * 한 곳만 고르면 {@code region.geom} 은 그 지역 경계와 같은 모양이라, 뒤 쿼리는 개수와 상관없이 {@code region} 하나만 본다.
     */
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

    /**
     * 1단계. 공개 본 자료(3km 참고 영역 제외)가 하나라도 있는가.
     *
     * <p>{@code active_protected_area} 는 테이블이 아니라 V9 마이그레이션이 만든 뷰다.
     * 원본 테이블 {@code protected_area} 에서 {@code protected_kind.is_public} 이 참인 종류만 골라 보여 주므로,
     * 관리자가 비공개로 돌린 종류는 여기서 이미 빠져 있다. 그 위에서 3km 참고 영역({@code NATIONAL_PARK_3KM})만 한 번 더 뺀다.
     */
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
     * 4단계. 2단계 번호의 도형을 선택 지역 안으로 잘라, 3단계 대표 ID 끼리 합친다. 경계만 닿아 면적이 0 인 조각은 버린다.
     *
     * <p>{@code clipped} 는 반드시 {@code MATERIALIZED}. 한 번만 참조되는 CTE 는 플래너가 바깥으로 펼치는데,
     * 그러면 {@code ST_Intersection} 이 면적 0 거르기와 그룹 합치기 두 곳에 복사돼 같은 원본을 두 번 자른다.
     *
     * <p>합계에 다시 쓸 그룹 도형(WKB)은 합계에 들어가는 그룹만 돌려준다. 3km 참고 영역(두 번째 ?)은 NULL.
     * 선택 지역 면적은 스칼라 서브쿼리라 행마다가 아니라 한 번만 계산한다.
     */
    private static final String READ_CLIPPED_GROUPS = SELECTED + """
            , clipped AS MATERIALIZED (
                SELECT m.display_id, p.id raw_id, p.kind, ST_Intersection(p.geom, r.geom) geom
                FROM unnest(?::bigint[], ?::bigint[]) m(raw_id, display_id)
                JOIN active_protected_area p ON p.id = m.raw_id
                CROSS JOIN region r
            ), grouped AS (
                SELECT display_id, bool_and(kind <> ?) counted,
                       ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
                FROM clipped WHERE ST_Area(geom) > 0
                GROUP BY display_id
            )
            SELECT display_id, ST_Area(geom::geography)/1000000 area,
                   CASE WHEN counted THEN ST_AsBinary(geom) END shape,
                   (SELECT ST_Area(geom::geography)/1000000 FROM region) region_area
            FROM grouped
            """;

    /** 5단계. 4단계 그룹 도형들을 합친 면적(km²). 그룹끼리 겹친 곳은 한 번만 센다. */
    private static final String UNION_AREA = """
            SELECT ST_Area(ST_UnaryUnion(ST_Collect(ST_GeomFromWKB(shape, 4326)))::geography)/1000000
            FROM unnest(?::bytea[]) shape
            """;

    // 미리 계산한 길(V37). 적재할 때 refresh_protected_area_display() 가 읍면동마다 그룹별 겹친 면적과 합계를 저장해 둔다.
    // 미리 계산이 최신이고 고른 지역을 읍면동 값으로 나눠 더할 수 있으면, 위의 2~5단계 대신 아래 행만 더해 답한다.
    //
    //   준비 1단계 IS_PREPARED           "미리 계산을 쓸 수 있나"   → 세대가 최신이고 고른 지역이 모두 합계 표에 있나
    //   준비 2단계 FIND_LEAVES           "어느 읍면동을 더하나"     → 고른 지역 아래 읍면동 코드 (겹치게 골라도 한 번씩)
    //   준비 3단계 READ_PREPARED_GROUPS  "그룹별로 얼마나 겹치나"   → 대표 ID → 읍면동 면적의 합 · 표시 정보
    //   준비 4단계 READ_PREPARED_TOTAL   "지역 · 합계 면적은"       → 지역 면적의 합 · 보호지역 합친 면적의 합

    /**
     * 준비 1단계. 보호지역 · 행정경계가 미리 계산한 뒤로 바뀌지 않았고, 고른 지역이 모두 합계 표에 있는가.
     * 합계 표에는 읍면동과, 자식 경계가 빈틈 · 겹침 없이 나누는 상위 지역만 있다(V37).
     */
    private static final String IS_PREPARED = """
            SELECT s.generation = s.built_generation
               AND s.generation = s.overlap_generation
               AND s.region_generation = s.overlap_region_generation
               AND NOT EXISTS (
                   SELECT 1 FROM unnest(string_to_array(?, ',')) picked(code)
                   WHERE NOT EXISTS (SELECT 1 FROM protected_area_region_total t WHERE t.region_code = picked.code))
            FROM protected_area_display_state s
            """;

    /** 준비 2단계. 고른 지역 아래로 내려가 자식이 없는 지역(읍면동)만 모은다. 시군구와 그 읍면동을 같이 골라도 한 번씩이다. */
    private static final String FIND_LEAVES = """
            WITH RECURSIVE tree AS (
                SELECT code FROM admin_region WHERE code = ANY(string_to_array(?, ','))
                UNION
                SELECT c.code FROM admin_region c JOIN tree t ON c.parent_code = t.code
            )
            SELECT t.code FROM tree t
            WHERE NOT EXISTS (SELECT 1 FROM admin_region c WHERE c.parent_code = t.code)
            """;

    /** 준비 3단계. 읍면동별 그룹 면적을 그룹끼리 더하고, 미리 만든 표시 자료에서 표시 정보를 붙인다. */
    private static final String READ_PREPARED_GROUPS = """
            SELECT o.display_id, sum(o.overlap_km2) area, c.kind, k.name kind_name, c.name, c.source, c.source_date
            FROM protected_area_region_overlap o
            JOIN protected_area_display_cache c ON c.id = o.display_id
            JOIN protected_kind k ON k.code = c.kind
            WHERE o.region_code = ANY(string_to_array(?, ','))
            GROUP BY o.display_id, c.kind, k.name, c.name, c.source, c.source_date
            """;

    /** 준비 4단계. 지역 면적과 보호지역 합친 면적(3km 참고 영역 제외)을 읍면동별 값에서 더한다. */
    private static final String READ_PREPARED_TOTAL = """
            SELECT coalesce(sum(region_km2), 0) region_km2, coalesce(sum(protected_km2), 0) protected_km2
            FROM protected_area_region_total
            WHERE region_code = ANY(string_to_array(?, ','))
            """;

    /** 준비 3단계 한 줄: 표시 그룹 하나의 읍면동 면적 합과 표시 정보 */
    private record PreparedGroup(long displayId, double km2, String kind, String kindName, String name,
                                 String source, String sourceDate) {}

    /** 준비 4단계 한 줄: 고른 지역의 면적과 보호지역 합친 면적 */
    private record PreparedTotal(double regionKm2, double protectedKm2) {}

    /** 3단계 한 줄: 원본 하나가 속한 표시 그룹과 그 그룹의 표시 정보 */
    private record DisplayGroup(long rawId, long displayId, String sourceDate, String kind, String kindName,
                                String name, String source) {}

    /** 4단계 한 줄: 표시 그룹 하나가 선택 지역과 겹친 면적과 잘린 도형. 합계에서 빼는 그룹(3km 참고 영역)은 shape 가 null. */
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
    /**
     * 고른 지역을 합친 모양({@code region})에서 면적 · 감싸는 상자 · 대표점 · 겹침 여부를 한 번에 구한다.
     * {@link #SELECTED} 뒤에 SELECT 를 붙인 SQL 한 번으로, 결과는 항상 1줄이다.
     * <pre>
     * codes = ["1276040000", "1276042000"]       → ? = '1276040000,1276042000' (쉼표로 이어 넘김)
     * area        ST_Area(geom::geography)/1e6   → 130.19                       실제 땅 넓이(km²). ::geography 가 없으면 도² 라 못 쓴다
     * west·south  ST_XMin·ST_YMin(Box3D(geom))   → 126.99378, 34.98564          모양을 감싸는 상자의 서쪽 경도 · 남쪽 위도
     * east·north  ST_XMax·ST_YMax(Box3D(geom))   → 127.19301, 35.13228          같은 상자의 동쪽 경도 · 북쪽 위도 (지도를 이 지역으로 옮길 때)
     * lng·lat     ST_PointOnSurface(geom)        → 127.09848, 35.05908          모양 안쪽의 점(중심점과 달리 ㄷ자 모양이어도 안쪽에 찍힌다)
     * overlapping 따로 잰 넓이의 합 − 합친 넓이  → false                        고른 지역끼리 겹치면 그만큼 차이가 나 true
     *               (동복면 + 동면: 8.7e-18 도², 남영동 + 한강로동: 7.2e-8 도² ≈ 708 m² → true)
     * </pre>
     * {@code Box3D(geom)} 은 도형을 감싸는 가장 작은 직사각형 상자({@code box3d} 값) 하나를 돌려준다.
     * <pre>
     * Box3D(geom) → BOX3D(126.99378 34.98564 0, 127.19301 35.13228 0)
     *                     └ 서쪽 · 남쪽 · z      └ 동쪽 · 북쪽 · z      왼쪽 아래 모서리와 오른쪽 위 모서리 (z 는 경계 자료에 없어 0)
     * </pre>
     * 상자는 값 하나라 숫자를 하나씩 꺼내려고 {@code ST_XMin · ST_YMin · ST_XMax · ST_YMax} 를 쓴다.
     * 2차원만 쓰니 {@code Box2D} 와 숫자는 같다. {@code ST_Envelope} 는 같은 상자를 숫자가 아니라 POLYGON 도형으로 만든다.
     * 맞닿기만 한 지역은 계산 오차 수준(1e-18)이라 겹침이 아니다. 문턱 1e-12 도² 는 한국 위도에서 약 0.01 m² 이다.
     * 여기서만 {@code ::geography} 없이 도² 로 비교한다. 차이가 있는지만 보면 되고 더 가볍기 때문이다.
     * {@code overlapping} 은 서비스가 받아 고도 합산(겹치면 합친 값을 비움)과 보호지역 계산(겹치면 미리 계산을 쓰지 않음)에 넘긴다.
     */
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
    /** 선택 지역의 보호지역 목록과 합계. 주석의 [n단계] 는 위 단계 표의 쿼리 상수를, [Java] 는 앱에서 만드는 부분을 뜻한다. */
    @Override public ProtectedSummary protectedAreas(List<String> codes, boolean overlapping) {
        // 1) [1단계 HAS_PUBLIC_AREAS] 공개 본 자료가 하나도 없으면 교차를 계산하지 않고 "자료 없음"으로 답한다.
        if (!hasPublicAreas()) return new ProtectedSummary(false, List.of(), null);
        String joinedCodes = String.join(",", codes);

        // 2) [준비 1단계 IS_PREPARED] 미리 계산이 최신이고 고른 지역을 읍면동 값으로 나눠 더할 수 있으면, 저장된 값만 더해 답한다.
        //    고른 지역끼리 겹치면 읍면동 값을 더할 때 겹친 곳을 두 번 세므로, 합집합을 자르는 원래 계산으로 간다.
        if (!overlapping && Boolean.TRUE.equals(db.queryForObject(IS_PREPARED, Boolean.class, joinedCodes))) {
            return preparedSummary(joinedCodes);
        }

        // 3) [2단계 FIND_OVERLAPPING_IDS] 선택 지역과 닿는 원본 번호만 고른다. 하나도 없으면 자료는 있지만 실제 0 건이다.
        List<Long> rawIds = db.queryForList(FIND_OVERLAPPING_IDS, Long.class, joinedCodes);
        if (rawIds.isEmpty()) return new ProtectedSummary(true, List.of(), new ProtectedSummary.Total(0, 0, 0));

        // 4) [3단계 READ_DISPLAY_GROUPS] 원본마다 표시 그룹을 읽고, 대표 ID 로 그룹의 표시 정보를 찾을 수 있게 모은다.
        List<DisplayGroup> displayGroups = db.query(READ_DISPLAY_GROUPS, this::displayGroup, toSqlArray(rawIds));
        Map<Long, DisplayGroup> groupInfo = new HashMap<>();
        displayGroups.forEach(group -> groupInfo.putIfAbsent(group.displayId(), group));

        // 5) [4단계 READ_CLIPPED_GROUPS] 원본을 선택 지역 안으로 잘라 대표 ID 끼리 합친다. 무거운 공간 교차는 이 한 번뿐이다.
        //    원본 번호와 대표 ID 를 같은 순서의 두 배열로 넘겨 SQL 에서 짝지어 쓰고, 합계에서 뺄 종류도 넘긴다.
        List<ClippedGroup> clipped = db.query(READ_CLIPPED_GROUPS, this::clippedGroup, joinedCodes,
                toSqlArray(displayGroups.stream().map(DisplayGroup::rawId).toList()),
                toSqlArray(displayGroups.stream().map(DisplayGroup::displayId).toList()),
                BUFFER_KIND);

        // 6) [Java] 지역 면적은 4단계가 모든 행에 같은 값으로 실어 준다. 행이 없으면 비율을 쓰지 않으므로 0 이다.
        double regionKm2 = clipped.isEmpty() ? 0 : clipped.get(0).regionKm2();

        // 7) [Java] 목록 — 잘린 면적에 표시 정보를 붙이고, 면적이 큰 순서 · 같으면 대표 ID 순서로 놓는다(3km 참고 영역도 보인다).
        List<ProtectedSummary.Overlap> areas = clipped.stream()
                .sorted(Comparator.comparingDouble(ClippedGroup::km2).reversed()
                        .thenComparingLong(ClippedGroup::displayId))
                .map(group -> overlap(group, groupInfo.get(group.displayId()), regionKm2))
                .toList();

        // 8) [Java → 5단계 UNION_AREA] 합계 — 4단계가 도형을 준 그룹(3km 참고 영역 제외)만으로 개수 · 합친 면적 · 비율을 만든다.
        List<byte[]> counted = clipped.stream().map(ClippedGroup::shape).filter(Objects::nonNull).toList();
        return new ProtectedSummary(true, areas, total(counted, regionKm2));
    }

    /** 미리 계산한 값으로 만든 요약. 목록 순서 · 합계 규칙은 원래 계산과 같다. */
    private ProtectedSummary preparedSummary(String joinedCodes) {
        // 1) [준비 2단계 FIND_LEAVES] 고른 지역 아래 읍면동을 모은다. 상위 지역은 읍면동 값의 합으로 답한다.
        String leaves = String.join(",", db.queryForList(FIND_LEAVES, String.class, joinedCodes));

        // 2) [준비 3단계 READ_PREPARED_GROUPS] 읍면동별 그룹 면적을 그룹끼리 더한 값과 표시 정보를 읽는다.
        List<PreparedGroup> groups = db.query(READ_PREPARED_GROUPS, this::preparedGroup, leaves);

        // 3) [준비 4단계 READ_PREPARED_TOTAL] 지역 면적과 보호지역 합친 면적을 읍면동별 값에서 더한다.
        PreparedTotal total = db.queryForObject(READ_PREPARED_TOTAL,
                (rs, n) -> new PreparedTotal(rs.getDouble("region_km2"), rs.getDouble("protected_km2")), leaves);

        // 4) [Java] 목록 — 원래 계산과 같이 면적이 큰 순서 · 같으면 대표 ID 순서로 놓는다(3km 참고 영역도 보인다).
        List<ProtectedSummary.Overlap> areas = groups.stream()
                .sorted(Comparator.comparingDouble(PreparedGroup::km2).reversed()
                        .thenComparingLong(PreparedGroup::displayId))
                .map(group -> new ProtectedSummary.Overlap(group.displayId(), group.kind(), group.kindName(),
                        group.name(), group.km2(), share(group.km2(), total.regionKm2()), group.source(),
                        group.sourceDate()))
                .toList();

        // 5) [Java] 합계 — 개수는 3km 참고 영역을 뺀 그룹 수, 면적은 읍면동별로 합친 면적의 합이다.
        long designations = groups.stream().filter(group -> !BUFFER_KIND.equals(group.kind())).count();
        return new ProtectedSummary(true, areas, new ProtectedSummary.Total(designations, total.protectedKm2(),
                share(total.protectedKm2(), total.regionKm2())));
    }

    private PreparedGroup preparedGroup(ResultSet rs, int n) throws SQLException {
        return new PreparedGroup(rs.getLong("display_id"), rs.getDouble("area"), rs.getString("kind"),
                rs.getString("kind_name"), rs.getString("name"), rs.getString("source"), rs.getString("source_date"));
    }

    private boolean hasPublicAreas() {
        return Boolean.TRUE.equals(db.queryForObject(HAS_PUBLIC_AREAS, Boolean.class, BUFFER_KIND));
    }

    /** 3km 참고 영역을 뺀 그룹들의 개수 · 합친 면적 · 지역 대비 비율. 그룹이 없으면 DB 를 부르지 않고 0 이다. */
    private ProtectedSummary.Total total(List<byte[]> shapes, double regionKm2) {
        // 1) 합칠 그룹이 없으면 DB 를 부르지 않고 0 건 · 0 km² · 0 비율이다.
        if (shapes.isEmpty()) return new ProtectedSummary.Total(0, 0, 0);
        // 2) [5단계 UNION_AREA] 그룹끼리 겹친 곳을 한 번만 세도록 그룹 도형을 DB 에서 합쳐 면적을 구한다.
        //    도형(WKB)은 bytea 배열 하나로 넘긴다. PgJDBC 는 실제 타입이 byte[][] 인 배열만 받는다.
        double km2 = db.queryForObject(UNION_AREA, Double.class,
                new SqlArrayValue("bytea", (Object[]) shapes.toArray(new byte[0][])));
        // 3) 개수는 그룹 수, 비율은 합친 면적을 지역 면적으로 나눈 값이다.
        return new ProtectedSummary.Total(shapes.size(), km2, share(km2, regionKm2));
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
