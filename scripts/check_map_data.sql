-- 서버의 공개 지도 자료만 읽는다. psql -X -qAt -v ON_ERROR_STOP=1 로 실행한다.
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL statement_timeout = '60s';

WITH regions AS (
    SELECT level, count(*) AS rows,
           count(*) FILTER (WHERE ST_IsEmpty(geom) OR NOT ST_IsValid(geom)
                                  OR ST_SRID(geom) <> 4326) AS invalid,
           ST_Extent(geom)::text AS bounds
    FROM admin_region GROUP BY level
), kinds AS (
    SELECT k.code, k.is_public, count(p.id) AS rows,
           count(p.id) FILTER (WHERE ST_IsEmpty(p.geom) OR NOT ST_IsValid(p.geom)
                                    OR ST_SRID(p.geom) <> 4326) AS invalid,
           min(p.source_date)::text AS first_source_date,
           max(p.source_date)::text AS last_source_date,
           ST_Extent(p.geom)::text AS bounds
    FROM protected_kind k LEFT JOIN protected_area p ON p.kind = k.code
    GROUP BY k.code, k.is_public
), samples AS (
    (SELECT DISTINCT ON (level) lower(level) AS layer, code AS feature,
            ST_PointOnSurface(geom) AS point
     FROM admin_region WHERE level IN ('SGG', 'EMD') AND ST_IsValid(geom) AND NOT ST_IsEmpty(geom)
     ORDER BY level, ST_Area(geom::geography) DESC, code)
    UNION ALL
    (SELECT DISTINCT ON (kind) 'protected', id::text, ST_PointOnSurface(geom)
     FROM active_protected_area WHERE ST_IsValid(geom) AND NOT ST_IsEmpty(geom)
     ORDER BY kind, ST_Area(geom::geography) DESC, id)
), tiles AS (
    SELECT layer, feature, 12 AS z,
           floor((ST_X(point) + 180) / 360 * 4096)::integer AS x,
           floor((1 - asinh(tan(radians(ST_Y(point)))) / pi()) / 2 * 4096)::integer AS y
    FROM samples
)
SELECT jsonb_build_object(
    'checked_at', current_timestamp,
    'schema', current_schema(),
    'migrations', (SELECT coalesce(jsonb_agg(jsonb_build_object(
        'version', version, 'success', success) ORDER BY installed_rank), '[]'::jsonb)
        FROM flyway_schema_history),
    'regions', (SELECT coalesce(jsonb_agg(to_jsonb(r) ORDER BY level), '[]'::jsonb) FROM regions r),
    'protected_kinds', (SELECT coalesce(jsonb_agg(to_jsonb(k) ORDER BY code), '[]'::jsonb) FROM kinds k),
    'public_rows', (SELECT count(*) FROM active_protected_area),
    'private_rows_in_public_view', (SELECT count(*) FROM active_protected_area p
        LEFT JOIN protected_kind k ON k.code = p.kind WHERE k.is_public IS DISTINCT FROM true),
    'missing_public_rows', (SELECT count(*) FROM protected_area p JOIN protected_kind k ON k.code = p.kind
        WHERE k.is_public AND NOT EXISTS (SELECT 1 FROM active_protected_area a WHERE a.id = p.id)),
    'view_definition_md5', md5(pg_get_viewdef('active_protected_area'::regclass, true)),
    'sources', (SELECT coalesce(jsonb_agg(to_jsonb(d) ORDER BY code), '[]'::jsonb)
        FROM (SELECT code, name, provider, license, as_of FROM data_source
              WHERE code IN ('ADMIN_BOUNDARY', 'NP_BUFFER', 'PROTECTED_VWORLD')) d),
    'samples', (SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY layer, feature), '[]'::jsonb) FROM tiles t)
);
COMMIT;
