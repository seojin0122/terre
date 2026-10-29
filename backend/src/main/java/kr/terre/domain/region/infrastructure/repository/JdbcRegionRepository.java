package kr.terre.domain.region.infrastructure.repository;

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
    private static final String OVERLAPS = SELECTED + ", " + ProtectedAreaDisplaySql.IDENTITIES + """
            , clipped_areas AS (
                SELECT d.display_id id,p.id raw_id,p.kind,k.name kind_name,p.name,p.source,d.source_date,
                       ST_Intersection(p.geom,r.geom) geom
                FROM region r JOIN active_protected_area p ON p.geom && r.geom AND ST_Intersects(p.geom,r.geom)
                JOIN protected_display_ids d ON d.raw_id=p.id
                JOIN protected_kind k ON k.code=p.kind
            ), grouped_areas AS (
                SELECT id,kind,kind_name,name,source,source_date,
                       ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
                FROM clipped_areas WHERE ST_Area(geom)>0
                GROUP BY id,kind,kind_name,name,source,source_date
            )
            """;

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
    @Override public ProtectedSummary protectedAreas(List<String> codes) {
        String joined = String.join(",",codes);
        boolean available = Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM active_protected_area WHERE kind<>?)",Boolean.class,"NATIONAL_PARK_3KM"));
        if (!available) return new ProtectedSummary(false,List.of(),null);
        List<ProtectedSummary.Overlap> areas = db.query(OVERLAPS + """
                SELECT o.*,ST_Area(o.geom::geography)/1000000 area,
                       ST_Area(o.geom::geography)/NULLIF(ST_Area(r.geom::geography),0) share
                FROM grouped_areas o CROSS JOIN region r
                ORDER BY area DESC,o.id
                """, (rs,n) -> new ProtectedSummary.Overlap(rs.getLong("id"),rs.getString("kind"),rs.getString("kind_name"),
                rs.getString("name"),rs.getDouble("area"),rs.getDouble("share"),rs.getString("source"),rs.getString("source_date")),joined);
        ProtectedSummary.Total total = db.queryForObject(OVERLAPS + """
                , combined AS (SELECT count(*) count,ST_UnaryUnion(ST_Collect(geom)) geom FROM grouped_areas
                               WHERE kind<>?)
                SELECT c.count,coalesce(ST_Area(c.geom::geography)/1000000,0) area,
                       coalesce(ST_Area(c.geom::geography)/NULLIF(ST_Area(r.geom::geography),0),0) share
                FROM combined c CROSS JOIN region r
                """, (rs,n) -> new ProtectedSummary.Total(rs.getLong("count"),rs.getDouble("area"),rs.getDouble("share")),joined,"NATIONAL_PARK_3KM");
        return new ProtectedSummary(true,areas,total);
    }
    private Region region(ResultSet rs,int n) throws SQLException {
        return new Region(rs.getString("code"),rs.getString("name"),rs.getString("full_name"),RegionLevel.valueOf(rs.getString("level")),
                rs.getString("parent_code"),bbox(rs),rs.getString("source"));
    }
    private List<Double> bbox(ResultSet rs) throws SQLException {
        return List.of(rs.getDouble("west"),rs.getDouble("south"),rs.getDouble("east"),rs.getDouble("north"));
    }
}
