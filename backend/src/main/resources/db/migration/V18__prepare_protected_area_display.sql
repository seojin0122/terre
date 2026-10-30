-- 원본 경계는 유지하고 정확한 합집합·투영만 한 번 준비한다. 단순화는 요청 확대 단계에서 한다.
CREATE TABLE protected_area_display_state (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    generation BIGINT NOT NULL DEFAULT 0,
    built_generation BIGINT
);
INSERT INTO protected_area_display_state(singleton) VALUES (TRUE);

CREATE TABLE protected_area_display_cache (
    id BIGINT PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    kind VARCHAR(40) NOT NULL,
    source VARCHAR(200) NOT NULL,
    source_date DATE,
    geom geometry(MultiPolygon,3857) NOT NULL
);
CREATE INDEX idx_protected_area_display_cache_geom ON protected_area_display_cache USING GIST(geom);

-- 행을 쓰기 전에 세대 행을 잠가 여러 문장/동시 적재의 잠금 순서를 맞춘다.
CREATE FUNCTION invalidate_protected_area_display() RETURNS trigger
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
    -- TRUNCATE는 트리거보다 먼저 표의 강한 잠금을 잡는다. 세대를 기다리면 다른 작성자와 교착할 수 있다.
    IF TG_OP = 'TRUNCATE' THEN
        PERFORM 1 FROM protected_area_display_state WHERE singleton FOR UPDATE NOWAIT;
    END IF;
    UPDATE protected_area_display_state SET generation = generation + 1 WHERE singleton;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'protected area display state is missing';
    END IF;
    RETURN NULL;
END;
$$;
CREATE TRIGGER invalidate_protected_area_display_rows
BEFORE INSERT OR UPDATE OR DELETE OR TRUNCATE ON protected_area
FOR EACH STATEMENT EXECUTE FUNCTION invalidate_protected_area_display();
CREATE TRIGGER invalidate_protected_area_display_kinds
BEFORE INSERT OR DELETE OR TRUNCATE ON protected_kind
FOR EACH STATEMENT EXECUTE FUNCTION invalidate_protected_area_display();
CREATE TRIGGER invalidate_protected_area_display_visibility
BEFORE UPDATE OF is_public, code ON protected_kind
FOR EACH STATEMENT EXECUTE FUNCTION invalidate_protected_area_display();

-- 쓰기/다른 준비 작업과 경합하면 기다리지 않는다. 그동안 타일은 원본을 정확하게 계산한다.
CREATE FUNCTION refresh_protected_area_display() RETURNS boolean
LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE
    current_generation BIGINT;
    prepared_generation BIGINT;
BEGIN
    BEGIN
        SELECT generation, built_generation INTO STRICT current_generation, prepared_generation
        FROM protected_area_display_state WHERE singleton FOR UPDATE NOWAIT;
        IF current_generation = prepared_generation THEN
            RETURN TRUE;
        END IF;
        LOCK TABLE protected_area, protected_kind IN ACCESS SHARE MODE NOWAIT;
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
        UPDATE protected_area_display_state SET built_generation = current_generation WHERE singleton;
        RETURN TRUE;
    EXCEPTION WHEN lock_not_available THEN
        -- 이 블록에서 취득한 잠금/변경도 함께 되돌린다.
        RETURN FALSE;
    END;
END;
$$;
REVOKE ALL ON FUNCTION refresh_protected_area_display() FROM PUBLIC;
REVOKE ALL ON FUNCTION invalidate_protected_area_display() FROM PUBLIC;

-- 기존 자료도 배포 준비 때 한 번 계산한다. 이후 수집기는 적재 트랜잭션 끝에서 갱신한다.
SELECT refresh_protected_area_display();
