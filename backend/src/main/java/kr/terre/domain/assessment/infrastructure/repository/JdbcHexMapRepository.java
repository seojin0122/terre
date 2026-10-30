package kr.terre.domain.assessment.infrastructure.repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.assessment.model.HexCell;
import kr.terre.domain.assessment.model.HexMapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** PostGIS와 저장된 진단 JSON을 읽기 포트로 변환한다. 보호종 원점이나 개수는 밖으로 내보내지 않는다. */
@Repository
@RequiredArgsConstructor
public class JdbcHexMapRepository implements HexMapRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Override
    public Map<String, String> settings() {
        Map<String, String> values = new HashMap<>();
        jdbc.query("SELECT key,value FROM app_setting WHERE key LIKE 'hex.%' OR key LIKE 'priority.%'",
                rs -> { values.put(rs.getString("key"), rs.getString("value")); });
        return values;
    }

    @Override
    public Context context(long siteId) {
        // 가장 최근 진단이 오래됐으면 이전의 일치하는 진단으로 거슬러 올라가지 않는다.
        var current = jdbc.query("""
                SELECT a.id,a.result_snapshot::text AS snapshot
                FROM assessment a JOIN site s ON s.id=a.site_id
                WHERE a.id=(SELECT max(id) FROM assessment WHERE site_id=?)
                  AND a.site_input_revision IS NOT NULL AND a.site_input_revision=s.input_revision
                """, (rs, n) -> new Stored(rs.getLong("id"), rs.getString("snapshot")), siteId);
        if (current.isEmpty()) return Context.empty();
        Stored stored = current.get(0);
        List<Pressure> pressures;
        if (stored.snapshot() != null) {
            JsonNode frozen = json.readTree(stored.snapshot()).path("pressures");
            // 고정된 결과가 있으면 최신 기준표 이름으로 소급 대체하지 않는다.
            if (!frozen.isArray()) throw new IllegalStateException("저장된 진단 압력 형식을 확인해 주세요");
            pressures = new ArrayList<>();
            for (JsonNode p : frozen) pressures.add(new Pressure(text(p,"code"),text(p,"name"),text(p,"level"),
                    text(p,"levelLabel"),p.path("score").isNumber() ? p.path("score").intValue() : null));
        } else {
            pressures = jdbc.query("""
                    SELECT r.pressure_code,p.name,r.level,l.label,r.score::int AS score
                    FROM pressure_result r JOIN pressure_type p ON p.code=r.pressure_code
                    LEFT JOIN pressure_level l ON l.code=r.level
                    WHERE r.assessment_id=? ORDER BY p.sort
                    """, (rs,n) -> new Pressure(rs.getString("pressure_code"),rs.getString("name"),rs.getString("level"),
                    rs.getString("label"),rs.getObject("score",Integer.class)), stored.id());
        }
        Map<String,Integer> levels = new HashMap<>(), locations = new HashMap<>();
        Map<String,Map<String,String>> matrix = new HashMap<>();
        jdbc.query("SELECT code,score FROM pressure_level", rs -> { levels.put(rs.getString(1),rs.getInt(2)); });
        jdbc.query("SELECT code,score FROM location_level", rs -> { locations.put(rs.getString(1),rs.getInt(2)); });
        jdbc.query("SELECT pressure_level,location_level,group_code FROM priority_matrix", rs -> {
            matrix.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2),rs.getString(3));
        });
        return new Context(stored.id(), List.copyOf(pressures), levels, locations, matrix);
    }

    private static String text(JsonNode n, String field) { return n.path(field).isTextual() ? n.path(field).asText() : null; }
    private record Stored(long id, String snapshot) {}

    @Override
    public Layers layers() {
        return jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM active_protected_area p JOIN protected_kind k ON k.code=p.kind
                              WHERE k.sensitive_area) AS protected,
                       EXISTS(SELECT 1 FROM species_observation WHERE geom IS NOT NULL) AS species
                """, (rs,n) -> new Layers(rs.getBoolean("protected"),rs.getBoolean("species")));
    }

    @Override
    public Map<String, Geo> cells(List<HexCell> cells, double reachM) {
        Map<String,Geo> result = new LinkedHashMap<>();
        // 요청 트랜잭션에서만 JIT를 꺼 작은 공간 질의에 컴파일 비용이 붙지 않게 한다.
        jdbc.execute("SET LOCAL jit=off");
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    WITH c AS MATERIALIZED (
                      SELECT t.id,ST_Transform(ST_Centroid(ST_SetSRID(ST_GeomFromText(t.wkt),4326)),5179) AS pt
                      FROM unnest(?::text[],?::text[]) AS t(id,wkt)),
                    box AS (SELECT e AS m,ST_Transform(ST_SetSRID(e::geometry,5179),4326) AS b
                            FROM (SELECT ST_Expand(ST_Extent(pt),?) AS e FROM c) x),
                    sens AS MATERIALIZED (
                      SELECT ST_Subdivide(ST_ClipByBox2D(ST_Transform(p.geom,5179),box.m),128) AS g
                      FROM active_protected_area p JOIN protected_kind k ON k.code=p.kind,box
                      WHERE k.sensitive_area AND p.geom && box.b)
                    SELECT c.id,ST_X(c.pt) AS x,ST_Y(c.pt) AS y,
                           (SELECT min(ST_Distance(sens.g,c.pt)) FROM sens WHERE ST_DWithin(sens.g,c.pt,?)) AS d
                    FROM c
                    """);
            ps.setArray(1,con.createArrayOf("text",cells.stream().map(HexCell::id).toArray()));
            ps.setArray(2,con.createArrayOf("text",cells.stream().map(HexCell::wkt).toArray()));
            ps.setDouble(3,reachM); ps.setDouble(4,reachM);
            return ps;
        }, rs -> {
            double d = rs.getDouble("d");
            Double nearest = rs.wasNull() ? null : d;
            result.put(rs.getString("id"),new Geo(rs.getDouble("x"),rs.getDouble("y"),nearest));
        });
        return result;
    }

    @Override
    public Map<Square,List<List<Double>>> speciesSquares(Set<Square> squares, double gridM) {
        Map<Square,List<List<Double>>> result = new LinkedHashMap<>();
        if (squares.isEmpty()) return result;
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    WITH sq AS (
                      SELECT t.gx,t.gy,ST_MakeEnvelope(t.gx*?,t.gy*?,(t.gx+1)*?,(t.gy+1)*?,5179) AS env
                      FROM unnest(?::bigint[],?::bigint[]) AS t(gx,gy)),
                    hit AS (SELECT sq.* FROM sq WHERE EXISTS (
                      SELECT 1 FROM species_observation o JOIN species s ON s.ktsn=o.ktsn
                      WHERE s.endangered_grade IS NOT NULL AND o.geom IS NOT NULL
                        AND o.geom && ST_Transform(ST_Segmentize(sq.env,500),4326)
                        AND floor(ST_X(ST_Transform(o.geom,5179))/?)=sq.gx
                        AND floor(ST_Y(ST_Transform(o.geom,5179))/?)=sq.gy))
                    SELECT hit.gx,hit.gy,dp.path[2] AS i,ST_X(dp.geom) AS x,ST_Y(dp.geom) AS y
                    FROM hit,LATERAL ST_DumpPoints(ST_Transform(ST_Segmentize(hit.env,1000),4326)) AS dp
                    ORDER BY hit.gx,hit.gy,i
                    """);
            for (int i=1;i<=4;i++) ps.setDouble(i,gridM);
            ps.setArray(5,con.createArrayOf("bigint",squares.stream().map(Square::gx).toArray()));
            ps.setArray(6,con.createArrayOf("bigint",squares.stream().map(Square::gy).toArray()));
            ps.setDouble(7,gridM); ps.setDouble(8,gridM);
            return ps;
        }, rs -> {
            result.computeIfAbsent(new Square(rs.getLong("gx"),rs.getLong("gy")), k -> new ArrayList<>())
                    .add(List.of(Math.round(rs.getDouble("x")*1e6)/1e6,Math.round(rs.getDouble("y")*1e6)/1e6));
        });
        return result;
    }
}
