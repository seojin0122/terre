-- 지역 요약의 보호지역 겹침을 적재할 때 읍면동마다 미리 계산해 둔다(S15P31C107-165).
-- 요청 때는 고른 지역 아래 읍면동의 행만 더하고, 미리 계산이 낡았거나 쓸 수 없는 지역이면 원래 계산(공간 교차)으로 답한다.
-- 전국 계산은 1~2분 걸려 배포(앱 기동) 때는 하지 않는다. 다음 적재나 SELECT refresh_protected_area_display(); 때 채운다.

-- 1) 행정경계 세대와, 겹침 표를 만들 때 본 두 세대를 기록한다. 둘 중 하나라도 다르면 겹침 표는 낡은 것이다.
ALTER TABLE protected_area_display_state
    ADD COLUMN region_generation BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN overlap_generation BIGINT,
    ADD COLUMN overlap_region_generation BIGINT;

-- 2) 읍면동(가장 아래 단계) × 표시 그룹별 겹친 면적. 경계만 닿아 면적이 0 인 그룹은 행이 없다.
CREATE TABLE protected_area_region_overlap (
    region_code VARCHAR(20) NOT NULL,       -- 읍면동 코드
    display_id BIGINT NOT NULL,             -- 표시 그룹 대표 ID (protected_area_display_cache.id)
    overlap_km2 DOUBLE PRECISION NOT NULL,  -- 그 읍면동 안에서 그룹이 겹친 면적(km²)
    PRIMARY KEY (region_code, display_id)
);

-- 3) 지역별 면적과 보호지역 합친 면적. 읍면동과, 자식 경계가 빈틈·겹침 없이 나누는 상위 지역만 있다.
--    상위 지역 행이 없으면 그 지역은 읍면동 값을 더할 수 없으니 원래 계산으로 답한다.
CREATE TABLE protected_area_region_total (
    region_code VARCHAR(20) NOT NULL,         -- 행정구역 코드
    region_km2 DOUBLE PRECISION NOT NULL,     -- 지역 면적(km², 읍면동 면적의 합)
    protected_km2 DOUBLE PRECISION NOT NULL,  -- 3km 참고 영역을 뺀 그룹들을 합친 면적(km², 읍면동 값의 합)
    PRIMARY KEY (region_code)
);

-- 4) 행정경계가 바뀌면 행정경계 세대를 올린다. 잠금 순서는 보호지역 쪽 트리거(V18)와 같다.
CREATE FUNCTION invalidate_protected_area_regions() RETURNS trigger
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        PERFORM 1 FROM protected_area_display_state WHERE singleton FOR UPDATE NOWAIT;
    END IF;
    UPDATE protected_area_display_state SET region_generation = region_generation + 1 WHERE singleton;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'protected area display state is missing';
    END IF;
    RETURN NULL;
END;
$$;
CREATE TRIGGER invalidate_protected_area_regions_rows
BEFORE INSERT OR UPDATE OR DELETE OR TRUNCATE ON admin_region
FOR EACH STATEMENT EXECUTE FUNCTION invalidate_protected_area_regions();

-- 5) 겹침 표를 처음부터 다시 만든다. refresh_protected_area_display() 가 잠금을 잡은 뒤에만 부른다.
--    잘못된 원본 도형 등으로 계산이 실패하면 표를 그대로 두고 FALSE 다. 그때 요약은 원래 계산으로 답하고,
--    표시 자료 준비와 적재는 실패시키지 않는다.
CREATE FUNCTION rebuild_protected_area_region_overlap() RETURNS boolean
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE
    -- 자식 면적 합 · 빈틈 면적이 부모와 이만큼(km²)까지 어긋나도 나눠 더한다. 화면의 가장 작은 단위(0.01 km²)보다 작다.
    tolerance_km2 CONSTANT DOUBLE PRECISION := 0.001;
    rejected VARCHAR[] := '{}';
    progressed BOOLEAN;
    parent RECORD;
BEGIN
  BEGIN
    -- 1) 지난 값을 지운다. MVCC DELETE 라 이미 시작한 조회는 지난 값을 그대로 본다.
    DELETE FROM protected_area_region_overlap;
    DELETE FROM protected_area_region_total;

    -- 2) 읍면동마다 보호지역 원본을 잘라 표시 그룹별로 합치고, 그룹 면적과 3km 참고 영역을 뺀 합친 면적을 남긴다.
    --    표시 그룹은 지도 · 요약과 같은 정의(ProtectedAreaDisplaySql.IDENTITIES)이고, 면적 0 인 조각은 버린다.
    WITH leaf AS (
        SELECT code, geom FROM admin_region a
        WHERE NOT EXISTS (SELECT 1 FROM admin_region c WHERE c.parent_code = a.code)
    ), display_ids AS (
        SELECT id raw_id, min(id) OVER display_group display_id
        FROM active_protected_area
        WINDOW display_group AS (
            PARTITION BY kind COLLATE "C", name COLLATE "C", source COLLATE "C",
                CASE WHEN btrim(name) = '' OR btrim(source) = ''
                          OR name LIKE '이름 미제공 %' OR name LIKE '이름 없는 %'
                     THEN id END
        )
    ), clipped AS MATERIALIZED (
        SELECT l.code, d.display_id, p.id raw_id, p.kind, ST_Intersection(p.geom, l.geom) geom
        FROM leaf l
        JOIN active_protected_area p ON p.geom && l.geom AND ST_Intersects(p.geom, l.geom)
        JOIN display_ids d ON d.raw_id = p.id
    ), grouped AS MATERIALIZED (
        SELECT code, display_id, bool_and(kind <> 'NATIONAL_PARK_3KM') counted,
               ST_UnaryUnion(ST_Collect(geom ORDER BY raw_id)) geom
        FROM clipped WHERE ST_Area(geom) > 0
        GROUP BY code, display_id
    ), saved AS (
        INSERT INTO protected_area_region_overlap(region_code, display_id, overlap_km2)
        SELECT code, display_id, ST_Area(geom::geography) / 1000000 FROM grouped
    ), protected AS (
        SELECT code, ST_Area(ST_UnaryUnion(ST_Collect(geom))::geography) / 1000000 km2
        FROM grouped WHERE counted
        GROUP BY code
    )
    INSERT INTO protected_area_region_total(region_code, region_km2, protected_km2)
    SELECT l.code, ST_Area(l.geom::geography) / 1000000, coalesce(p.km2, 0)
    FROM leaf l LEFT JOIN protected p ON p.code = l.code;

    -- 3) 아래 단계부터 올라가며 상위 지역을 넣는다. 자식이 모두 들어 있고, 자식 면적의 합이 자기 면적과 같고(겹침 없음),
    --    자식을 합친 모양과의 차이가 없을 때(빈틈 없음)만 자식 값을 더해 넣는다. 아니면 그 지역과 조상은 원래 계산으로 답한다.
    LOOP
        progressed := FALSE;
        FOR parent IN
            SELECT p.code, ST_Area(p.geom::geography) / 1000000 own_km2,
                   sum(t.region_km2) region_km2, sum(t.protected_km2) protected_km2,
                   ST_Area(ST_SymDifference(p.geom, ST_UnaryUnion(ST_Collect(c.geom)))::geography) / 1000000 gap_km2
            FROM admin_region p
            JOIN admin_region c ON c.parent_code = p.code
            LEFT JOIN protected_area_region_total t ON t.region_code = c.code
            WHERE p.code <> ALL(rejected)
              AND NOT EXISTS (SELECT 1 FROM protected_area_region_total done WHERE done.region_code = p.code)
            GROUP BY p.code, p.geom
            HAVING bool_and(t.region_code IS NOT NULL)
        LOOP
            progressed := TRUE;
            IF abs(parent.region_km2 - parent.own_km2) <= tolerance_km2 AND parent.gap_km2 <= tolerance_km2 THEN
                INSERT INTO protected_area_region_total(region_code, region_km2, protected_km2)
                VALUES (parent.code, parent.region_km2, parent.protected_km2);
            ELSE
                rejected := rejected || parent.code;
            END IF;
        END LOOP;
        EXIT WHEN NOT progressed;
    END LOOP;
    RETURN TRUE;
  EXCEPTION WHEN OTHERS THEN
    -- 4) 이 블록의 삭제 · 삽입은 되돌아가고 겹침 표는 낡은 채로 남는다(요약은 원래 계산으로 답한다).
    RAISE WARNING '읍면동별 보호지역 겹침을 미리 계산하지 못했습니다: %', SQLERRM;
    RETURN FALSE;
  END;
END;
$$;

-- 6) 표시 자료(V18)와 겹침 표를 함께 준비한다. 쓰기/다른 준비 작업과 경합하면 기다리지 않고 FALSE 다.
CREATE OR REPLACE FUNCTION refresh_protected_area_display() RETURNS boolean
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE
    s protected_area_display_state%ROWTYPE;
BEGIN
    BEGIN
        SELECT * INTO STRICT s FROM protected_area_display_state WHERE singleton FOR UPDATE NOWAIT;
        IF s.generation = s.built_generation
           AND s.generation = s.overlap_generation
           AND s.region_generation = s.overlap_region_generation THEN
            RETURN TRUE;
        END IF;
        LOCK TABLE protected_area, protected_kind, admin_region IN ACCESS SHARE MODE NOWAIT;

        -- 표시 자료는 보호지역이 바뀌었을 때만 다시 만든다(V18 과 같은 계산).
        IF s.built_generation IS DISTINCT FROM s.generation THEN
            -- TRUNCATE 대신 MVCC DELETE를 써 이미 시작한 조회가 빈 준비 표를 보지 않게 한다.
            DELETE FROM protected_area_display_cache;
            INSERT INTO protected_area_display_cache(id, name, kind, source, source_date, geom)
            SELECT min(id), name COLLATE "C", kind COLLATE "C", source COLLATE "C", max(source_date),
                   ST_Multi(ST_CollectionExtract(
                       ST_Transform(ST_UnaryUnion(ST_Collect(geom ORDER BY id)),3857),3))
            FROM active_protected_area
            GROUP BY kind COLLATE "C", name COLLATE "C", source COLLATE "C",
                     CASE WHEN btrim(name) = '' OR btrim(source) = ''
                               OR name LIKE '이름 미제공 %' OR name LIKE '이름 없는 %'
                          THEN id END;
        END IF;

        UPDATE protected_area_display_state SET built_generation = s.generation WHERE singleton;

        -- 겹침 표는 보호지역이나 행정경계가 바뀌면 다시 만든다(여기까지 왔으면 둘 중 하나는 바뀌었다).
        -- 만들지 못했으면 세대를 기록하지 않아, 요약은 원래 계산으로 답하고 표시 자료 준비는 그대로 성공한다.
        IF rebuild_protected_area_region_overlap() THEN
            UPDATE protected_area_display_state
            SET overlap_generation = s.generation, overlap_region_generation = s.region_generation
            WHERE singleton;
        END IF;
        RETURN TRUE;
    EXCEPTION WHEN lock_not_available THEN
        -- 이 블록에서 취득한 잠금/변경도 함께 되돌린다.
        RETURN FALSE;
    END;
END;
$$;
REVOKE ALL ON FUNCTION refresh_protected_area_display() FROM PUBLIC;
REVOKE ALL ON FUNCTION rebuild_protected_area_region_overlap() FROM PUBLIC;
REVOKE ALL ON FUNCTION invalidate_protected_area_regions() FROM PUBLIC;
