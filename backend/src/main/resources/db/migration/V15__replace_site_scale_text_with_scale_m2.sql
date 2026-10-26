-- 사업장 규모를 글자(scale_text)에서 ㎡ 숫자(scale_m2)로 바꾼다 (S15P31C107-31 · -100).
-- 규모는 ㎡ 로 통일해 숫자로 저장하고, 평 등 다른 단위는 화면이 ㎡ 로 환산해 보낸다(1평 = 3.3058㎡).
-- 도형 면적 area_ha(ha)와 이름 · 타입이 달라 서로 헷갈리지 않는다.
-- 기존 scale_text 의 자유 글자("연산 120만 톤")는 숫자로 바꿀 수 없어 함께 지운다.

-- 1) 새 칸. 소수 둘째 자리까지, 0 이상만 허용
ALTER TABLE site ADD COLUMN scale_m2 NUMERIC(14,2);
ALTER TABLE site ADD CONSTRAINT ck_site_scale_m2_nonneg CHECK (scale_m2 IS NULL OR scale_m2 >= 0);
COMMENT ON COLUMN site.scale_m2 IS '사업 활동 규모(㎡)';

-- 2) 입력 변경 번호 트리거 함수가 scale_text 대신 scale_m2 를 비교하게 다시 만든다.
--    (칸을 지우기 전에 바꿔 둔다. 함수는 이름이 같아 트리거 정의는 그대로 쓴다)
CREATE OR REPLACE FUNCTION track_site_input_revision()
 RETURNS trigger
 LANGUAGE plpgsql
AS $function$
BEGIN
    IF ROW(NEW.org_id, NEW.industry_code, NEW.energy_source, NEW.area_ha,
           NEW.activity_note, NEW.process_text, NEW.scale_m2, NEW.material_text,
           ST_AsEWKB(NEW.geom), ST_AsEWKB(NEW.boundary))
       IS DISTINCT FROM
       ROW(OLD.org_id, OLD.industry_code, OLD.energy_source, OLD.area_ha,
           OLD.activity_note, OLD.process_text, OLD.scale_m2, OLD.material_text,
           ST_AsEWKB(OLD.geom), ST_AsEWKB(OLD.boundary)) THEN
        NEW.input_revision := OLD.input_revision + 1;
        NEW.location_level := NULL;
        NEW.priority_first := NULL;
        NEW.priority_check := NULL;
        NEW.priority_ref := NULL;
    ELSE
        NEW.input_revision := OLD.input_revision;
    END IF;
    RETURN NEW;
END;
$function$;

-- 3) 옛 글자 칸을 없앤다
ALTER TABLE site DROP COLUMN scale_text;
