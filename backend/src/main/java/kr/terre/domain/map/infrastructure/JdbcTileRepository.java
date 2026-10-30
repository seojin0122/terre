package kr.terre.domain.map.infrastructure;

import kr.terre.domain.map.model.TileCoords;
import kr.terre.domain.map.model.TileLayer;
import kr.terre.domain.map.model.TileRepository;
import kr.terre.global.spatial.ProtectedAreaDisplaySql;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostGIS에서 공간 인덱스로 후보를 좁힌 뒤 MVT를 만든다. */
@Repository
@RequiredArgsConstructor
public class JdbcTileRepository implements TileRepository {

	private static final String SQL = """
			WITH b AS (SELECT ST_TileEnvelope(?, ?, ?) AS env),
			s AS (%s),
			m AS (
			  SELECT %s,
			         ST_AsMVTGeom(ST_Simplify(ST_Transform(s.geom, 3857), ?), b.env, 4096, 64, true) AS geom
			  FROM s, b
			  WHERE s.geom && ST_Transform(
			    ST_Intersection(
			      ST_Expand(b.env, (ST_XMax(b.env) - ST_XMin(b.env)) * 64.0 / 4096),
			      ST_TileEnvelope(0, 0, 0)), 4326)
			)
			SELECT ST_AsMVT(q.*, ?, 4096, 'geom')
			FROM (SELECT * FROM m WHERE geom IS NOT NULL ORDER BY %s) q
			""";

	private static final String RAW_PROTECTED_SQL = """
			WITH b AS (SELECT ST_TileEnvelope(?, ?, ?) AS env),
			""" + ProtectedAreaDisplaySql.IDENTITIES + """
			, candidates AS (
			  SELECT d.display_id id, p.id raw_id, p.name, p.kind, k.name kind_name, p.geom
			  FROM active_protected_area p
			  JOIN protected_display_ids d ON d.raw_id = p.id
			  JOIN protected_kind k ON k.code = p.kind
			  CROSS JOIN b
			  WHERE p.geom && ST_Transform(
			    ST_Intersection(
			      ST_Expand(b.env, (ST_XMax(b.env) - ST_XMin(b.env)) * 64.0 / 4096),
			      ST_TileEnvelope(0, 0, 0)), 4326)
			), s AS (
			  SELECT id, name, kind, kind_name, ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
			  FROM candidates GROUP BY id, name, kind, kind_name
			), m AS (
			  SELECT s.id, s.name, s.kind, s.kind_name,
			         ST_AsMVTGeom(ST_Simplify(ST_Transform(s.geom, 3857), ?), b.env, 4096, 64, true) AS geom
			  FROM s CROSS JOIN b
			)
			SELECT ST_AsMVT(q.*, ?, 4096, 'geom')
			FROM (SELECT * FROM m WHERE geom IS NOT NULL ORDER BY id) q
			""";

	private static final String CACHED_PROTECTED_SQL = """
			WITH b AS (SELECT ST_TileEnvelope(?, ?, ?) AS env),
			m AS (
			  SELECT c.id, c.name, c.kind, k.name kind_name,
			         ST_AsMVTGeom(ST_Simplify(c.geom, ?), b.env, 4096, 64, true) geom
			  FROM protected_area_display_cache c
			  JOIN protected_kind k ON k.code = c.kind AND k.is_public
			  CROSS JOIN b
			  WHERE c.geom && ST_Intersection(
			    ST_Expand(b.env, (ST_XMax(b.env) - ST_XMin(b.env)) * 64.0 / 4096),
			    ST_TileEnvelope(0, 0, 0))
			)
			SELECT ST_AsMVT(q.*, ?, 4096, 'geom')
			FROM (SELECT * FROM m WHERE geom IS NOT NULL ORDER BY id) q
			""";

	// 같은 SQL 스냅샷에서 세대를 확인한다. 빈 타일도 유효한 bytea라 COALESCE로 경로를 고르지 않는다.
	private static final String PROTECTED_SQL = """
			SELECT CASE WHEN COALESCE((SELECT generation = built_generation
			  FROM protected_area_display_state WHERE singleton), FALSE)
			THEN (%s) ELSE (%s) END
			""".formatted(CACHED_PROTECTED_SQL, RAW_PROTECTED_SQL);
	private static final String REGION_SQL = SQL.formatted(
			"SELECT code, name, full_name, geom FROM admin_region WHERE level = ?",
			"s.code, s.name, s.full_name", "code");

	private final JdbcTemplate db;

	@Override
	public byte[] mvt(TileLayer layer, TileCoords coords) {
		// MVT 버퍼만큼 후보 범위도 넓혀 인접 타일의 경계가 끊기지 않게 한다.
		// 세계 범위를 넘는 부분은 잘라 4326 변환 시 경도가 반대쪽 반구로 감기지 않게 한다.
		if (layer == TileLayer.PROTECTED) {
			return db.queryForObject(PROTECTED_SQL, byte[].class,
					coords.z(), coords.x(), coords.y(), coords.simplifyMeters(), layer.id(),
					coords.z(), coords.x(), coords.y(), coords.simplifyMeters(), layer.id());
		}
		return db.queryForObject(REGION_SQL, byte[].class,
				coords.z(), coords.x(), coords.y(), layer.name(), coords.simplifyMeters(), layer.id());
	}
}
