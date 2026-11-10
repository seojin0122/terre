package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.LayerRow;
import kr.terre.renewal.admin.dto.LayerUpdate;
import kr.terre.renewal.admin.dto.MapLayers;
import kr.terre.renewal.common.KoreaBounds;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 레이어 설정 SQL: protected_kind(레이어 속성) · protected_area(도형) */
@Repository
public class LayerRepository {

    /** 기본 레이어 중 경계선만 점선으로 그리는 것 */
    static final String DASHED = "NATIONAL_PARK_3KM";

    private final JdbcTemplate db;

    public LayerRepository(JdbcTemplate db) {
        this.db = db;
    }

    /** 레이어 전체(등록 순서) */
    public List<LayerRow> all() {
        return db.query("""
                SELECT k.code, k.name, k.color, k.sort, k.default_on, k.is_public, k.sensitive_area, k.sensitive_type, k.source,
                       k.ref_date::text AS ref_date, k.file_name, u.name AS registered_by, k.registered_at::text AS registered_at,
                       (SELECT count(*) FROM protected_area p WHERE p.kind = k.code) AS features
                FROM protected_kind k LEFT JOIN member u ON u.id = k.registered_by
                ORDER BY k.sort, k.code""",
                (rs, i) -> new LayerRow(rs.getString("code"), rs.getString("name"), rs.getString("color"), rs.getInt("sort"),
                        rs.getBoolean("default_on"), rs.getBoolean("is_public"), rs.getBoolean("sensitive_area"),
                        rs.getString("sensitive_type"), rs.getString("source"), rs.getString("ref_date"), rs.getLong("features"),
                        rs.getString("file_name"), rs.getString("registered_by"), rs.getString("registered_at"),
                        rs.getString("file_name") != null));
    }

    public Optional<LayerRow> find(String code) {
        return all().stream().filter(l -> l.code().equals(code)).findFirst();
    }

    /** 지도에 쓰는 공개 레이어(등록 순서) */
    public List<MapLayers.Layer> publicLayers() {
        return db.query("""
                SELECT code, name, color, default_on, sensitive_area, sensitive_type, source, ref_date::text AS ref_date
                FROM protected_kind WHERE is_public ORDER BY sort, code""",
                (rs, i) -> new MapLayers.Layer(rs.getString("code"), rs.getString("name"), rs.getString("color"),
                        rs.getBoolean("default_on"), rs.getBoolean("sensitive_area"), rs.getString("sensitive_type"),
                        rs.getString("source"), rs.getString("ref_date"), DASHED.equals(rs.getString("code"))));
    }

    /** 레이어 구성(공개 여부 · 도형 수 · 등록 시각)이 바뀌면 달라지는 8자리 글자 */
    public String revision() {
        return db.queryForObject("""
                SELECT left(md5(coalesce(string_agg(k.code || ':' || k.is_public || ':' || coalesce(k.registered_at::text, '') || ':'
                       || (SELECT count(*) FROM protected_area p WHERE p.kind = k.code), ',' ORDER BY k.code), '')), 8)
                FROM protected_kind k""", String.class);
    }

    /** 바꿀 칸만 바꾼다. 글 칸에 빈 글자를 보내면 지운다 */
    public void update(String code, LayerUpdate u) {
        db.update("""
                UPDATE protected_kind SET
                  name = coalesce(?, name), color = coalesce(?, color), sort = coalesce(?, sort),
                  default_on = coalesce(?, default_on), is_public = coalesce(?, is_public), sensitive_area = coalesce(?, sensitive_area),
                  sensitive_type = CASE WHEN ?::text IS NULL THEN sensitive_type ELSE nullif(?, '') END,
                  source = CASE WHEN ?::text IS NULL THEN source ELSE nullif(?, '') END,
                  ref_date = CASE WHEN ?::text IS NULL THEN ref_date ELSE nullif(?, '')::date END
                WHERE code = ?""",
                u.name(), u.color(), u.sort(), u.defaultOn(), u.isPublic(), u.sensitiveArea(),
                u.sensitiveType(), u.sensitiveType(), u.source(), u.source(), u.refDate(), u.refDate(), code);
    }

    /** 새 레이어 코드: LAYER_1, LAYER_2 … */
    public String nextCode() {
        Integer n = db.queryForObject("""
                SELECT coalesce(max(substring(code FROM 7)::int), 0) + 1 FROM protected_kind WHERE code ~ '^LAYER_[0-9]+$'""", Integer.class);
        return "LAYER_" + (n == null ? 1 : n);
    }

    /** 맨 뒤 순서 */
    public int nextSort() {
        Integer n = db.queryForObject("SELECT coalesce(max(sort), 0) + 10 FROM protected_kind", Integer.class);
        return n == null ? 10 : n;
    }

    public void insertLayer(String code, String name, String color, int sort, boolean defaultOn, boolean isPublic, boolean sensitiveArea,
                            String sensitiveType, String source, String refDate, String fileName, long userId) {
        db.update("""
                INSERT INTO protected_kind (code, name, color, sort, default_on, is_public, sensitive_area, sensitive_type, source, ref_date,
                                            file_name, registered_by, registered_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, nullif(?, ''), nullif(?, ''), nullif(?, '')::date, ?, ?, now())""",
                code, name, color, sort, defaultOn, isPublic, sensitiveArea, sensitiveType, source, refDate, fileName, userId);
    }

    /** 파일을 다시 올려 도형을 바꿀 때 파일 정보 · 등록 시각을 새로 */
    public void touchFile(String code, String fileName, long userId) {
        db.update("UPDATE protected_kind SET file_name = ?, registered_by = ?, registered_at = now() WHERE code = ?", fileName, userId, code);
    }

    public void deleteFeatures(String code) {
        db.update("DELETE FROM protected_area WHERE kind = ?", code);
    }

    /**
     * 도형 하나(GeoJSON 글자)를 넣는다. 경위도(4326)로 보고, 고쳐서(ST_MakeValid) 면만 남긴다.
     *
     * @return 넣었으면 true, 면이 하나도 없으면 false
     */
    public boolean insertFeature(String code, String name, String geometryJson, String source, String refDate) {
        Integer n = db.queryForObject("""
                WITH g AS (SELECT ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON(?), 4326)), 3)) AS geom),
                     ins AS (INSERT INTO protected_area (name, kind, geom, source, source_date)
                             SELECT ?, ?, geom, ?, nullif(?, '')::date FROM g WHERE NOT ST_IsEmpty(geom) RETURNING 1)
                SELECT count(*) FROM ins""", Integer.class, geometryJson, name, code, source, refDate);
        return n != null && n > 0;
    }

    /** 레이어 도형이 모두 국내 좌표 범위 안인지(좌표계를 잘못 올린 파일을 거른다) */
    public boolean insideKorea(String code) {
        Boolean ok = db.queryForObject("""
                SELECT ST_XMin(e) >= ? AND ST_XMax(e) <= ? AND ST_YMin(e) >= ? AND ST_YMax(e) <= ?
                FROM (SELECT ST_Extent(geom) AS e FROM protected_area WHERE kind = ?) x""", Boolean.class,
                KoreaBounds.MIN_LNG - 1, KoreaBounds.MAX_LNG + 1, KoreaBounds.MIN_LAT - 1, KoreaBounds.MAX_LAT + 1, code);
        return Boolean.TRUE.equals(ok);
    }

    /** 파일로 올린 레이어 지우기(도형 · 속성). 지운 줄 수 */
    public int deleteUploaded(String code) {
        db.update("DELETE FROM protected_area WHERE kind = ? AND EXISTS (SELECT 1 FROM protected_kind WHERE code = ? AND file_name IS NOT NULL)",
                code, code);
        return db.update("DELETE FROM protected_kind WHERE code = ? AND file_name IS NOT NULL", code);
    }
}
