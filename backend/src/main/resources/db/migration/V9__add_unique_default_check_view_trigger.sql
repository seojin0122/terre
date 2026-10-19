-- ERD 그림에 드러나지 않던 DB 규칙을 보강한다: 중복 금지(UNIQUE) · 기본값(DEFAULT) · 허용 값(CHECK),
-- 공개한 보호지역만 보는 뷰, 사업장의 진단 입력이 바뀌면 입력 변경 번호를 올리는 트리거.

-- 1. 중복 금지
-- 같은 이메일로 두 번 가입하지 못한다
ALTER TABLE member ADD CONSTRAINT uk_member_email UNIQUE (email);
-- 공시 기준 안에서 지표 코드는 하나
ALTER TABLE indicator ADD CONSTRAINT uk_indicator_framework_code_code UNIQUE (framework_code, code);
-- 접수 번호는 하나
ALTER TABLE inquiry ADD CONSTRAINT uk_inquiry_ticket_no UNIQUE (ticket_no);
-- 같은 프로젝트에서 KPI 이름이 겹치지 않는다
ALTER TABLE monitoring_kpi ADD CONSTRAINT uk_monitoring_kpi_project_id_name UNIQUE (project_id, name);
-- KPI 하나에 한 달 값은 하나(같은 달은 고친다)
ALTER TABLE monitoring_value ADD CONSTRAINT uk_monitoring_value_kpi_id_month UNIQUE (kpi_id, month);
-- 압력 수준 이름은 하나
ALTER TABLE pressure_level ADD CONSTRAINT uk_pressure_level_name UNIQUE (name);
-- 같은 지역 · 종 · 출처 · 위치의 후보는 한 줄
ALTER TABLE species_candidate ADD CONSTRAINT uk_species_candidate_source UNIQUE (region_code, species_name, source_kind, source_label, source_ref);
-- 근거 · 못 채운 이유는 기업 · 지표 · 사업장마다 한 줄. 사업장이 없는(기업 단위) 줄도 겹치지 않게 site_id 가 비면 0 으로 본다
CREATE UNIQUE INDEX uk_evidence_org_indicator_site_origin ON evidence (org_id, indicator_id, COALESCE(site_id, 0), origin_key);
CREATE UNIQUE INDEX uk_indicator_explanation_org_indicator_site ON indicator_explanation (org_id, indicator_id, COALESCE(site_id, 0));

-- 2. 기본값. 코드가 값을 넣지 않아도 NOT NULL 열이 채워지게 한다
-- (assessment.radius_m 은 넣지 않는다: 분석 반경은 설정값(analysis.radii_km)에서 정해 진단할 때 함께 저장한다)
ALTER TABLE activity_type
    ALTER COLUMN scheme SET DEFAULT 'BASIC';
ALTER TABLE member
    ALTER COLUMN role SET DEFAULT 'CORP',
    ALTER COLUMN status SET DEFAULT 'PENDING';
ALTER TABLE assessment
    ALTER COLUMN table_versions SET DEFAULT '{}'::jsonb,
    ALTER COLUMN summary SET DEFAULT '{}'::jsonb,
    ALTER COLUMN input SET DEFAULT '{}'::jsonb,
    ALTER COLUMN spatial SET DEFAULT '{}'::jsonb;
ALTER TABLE candidate_review_log
    ALTER COLUMN reviewed_at SET DEFAULT now();
ALTER TABLE data_source
    ALTER COLUMN sort SET DEFAULT 0;
ALTER TABLE energy_source
    ALTER COLUMN sort SET DEFAULT 0;
ALTER TABLE evidence
    ALTER COLUMN confidence SET DEFAULT 'MEDIUM',
    ALTER COLUMN verification SET DEFAULT 'PREDICTED',
    ALTER COLUMN class SET DEFAULT 'OBTAINABLE',
    ALTER COLUMN updated_at SET DEFAULT now(),
    ALTER COLUMN origin_key SET DEFAULT '';
ALTER TABLE framework
    ALTER COLUMN sort SET DEFAULT 0;
ALTER TABLE indicator
    ALTER COLUMN evidence_rule SET DEFAULT 'corp',
    ALTER COLUMN sort SET DEFAULT 0,
    ALTER COLUMN active SET DEFAULT true,
    ALTER COLUMN site_scoped SET DEFAULT false;
ALTER TABLE indicator_explanation
    ALTER COLUMN updated_at SET DEFAULT now();
ALTER TABLE industry
    ALTER COLUMN scheme SET DEFAULT 'BASIC',
    ALTER COLUMN multi_isic SET DEFAULT false;
ALTER TABLE inquiry
    ALTER COLUMN status SET DEFAULT 'NEW';
ALTER TABLE issue_result
    ALTER COLUMN evidence SET DEFAULT '[]'::jsonb,
    ALTER COLUMN locked SET DEFAULT false,
    ALTER COLUMN no_location SET DEFAULT false;
ALTER TABLE issue_type
    ALTER COLUMN input_codes SET DEFAULT '{}'::varchar[],
    ALTER COLUMN scheme SET DEFAULT 'BASIC',
    ALTER COLUMN sort SET DEFAULT 0;
ALTER TABLE monitoring_kpi
    ALTER COLUMN indicator_codes SET DEFAULT '{}'::varchar[];
ALTER TABLE monitoring_value
    ALTER COLUMN updated_at SET DEFAULT now();
ALTER TABLE organization
    ALTER COLUMN plan SET DEFAULT 'FREE',
    ALTER COLUMN contract_status SET DEFAULT 'NONE';
ALTER TABLE pressure_result
    ALTER COLUMN verification SET DEFAULT 'PREDICTED';
ALTER TABLE pressure_type
    ALTER COLUMN sort SET DEFAULT 0,
    ALTER COLUMN scheme SET DEFAULT 'BASIC';
ALTER TABLE protected_kind
    ALTER COLUMN sort SET DEFAULT 0,
    ALTER COLUMN sensitive_area SET DEFAULT true,
    ALTER COLUMN color SET DEFAULT '#1f9d61',
    ALTER COLUMN default_on SET DEFAULT true,
    ALTER COLUMN is_public SET DEFAULT true;
ALTER TABLE report_snapshot
    ALTER COLUMN status SET DEFAULT 'QUEUED';
ALTER TABLE spatial_finding
    ALTER COLUMN confidence SET DEFAULT 'MEDIUM',
    ALTER COLUMN verification SET DEFAULT 'PREDICTED';
ALTER TABLE species_candidate
    ALTER COLUMN source_ref SET DEFAULT '',
    ALTER COLUMN status SET DEFAULT 'UNREVIEWED';
ALTER TABLE table_version
    ALTER COLUMN uploaded_at SET DEFAULT now(),
    ALTER COLUMN active SET DEFAULT true;
ALTER TABLE upload
    ALTER COLUMN uploaded_at SET DEFAULT now();

-- 3. 허용 값. 상태 값 목록, 연월은 yyyy-MM, 레이어 색은 #RRGGBB
ALTER TABLE customer_project ADD CONSTRAINT ck_customer_project_start_month CHECK (start_month ~ '^\d{4}-(0[1-9]|1[0-2])$');
ALTER TABLE monitoring_kpi ADD CONSTRAINT ck_monitoring_kpi_baseline_month CHECK (baseline_month ~ '^\d{4}-(0[1-9]|1[0-2])$');
ALTER TABLE monitoring_kpi ADD CONSTRAINT ck_monitoring_kpi_target_month CHECK (target_month ~ '^\d{4}-(0[1-9]|1[0-2])$');
ALTER TABLE monitoring_value ADD CONSTRAINT ck_monitoring_value_month CHECK (month ~ '^\d{4}-(0[1-9]|1[0-2])$');
ALTER TABLE monitoring_value ADD CONSTRAINT ck_monitoring_value_source CHECK (source IN ('DIRECT', 'CSV'));
ALTER TABLE organization ADD CONSTRAINT ck_organization_contract_status CHECK (contract_status IN ('NONE', 'ACTIVE', 'ENDED'));
ALTER TABLE protected_kind ADD CONSTRAINT ck_protected_kind_color CHECK (color ~ '^#[0-9a-fA-F]{6}$');
ALTER TABLE species_candidate ADD CONSTRAINT ck_species_candidate_source_kind CHECK (source_kind IN ('DOCUMENT', 'PUBLIC_RECORD', 'MANUAL'));
ALTER TABLE species_candidate ADD CONSTRAINT ck_species_candidate_status CHECK (status IN ('UNREVIEWED', 'KEEP', 'NEED_MORE', 'EXCLUDED'));
ALTER TABLE species_observation ADD CONSTRAINT ck_species_observation_observed_precision CHECK (observed_precision IN ('DAY', 'MONTH', 'YEAR'));
ALTER TABLE upload_log ADD CONSTRAINT ck_upload_log_kind CHECK (kind IN ('OBSERVATION_CSV', 'COMPANY_TABLES', 'LAYER_GEOJSON', 'MONITORING_CSV', 'EVIDENCE_DOC'));

-- 4. 공개한 보호지역만 보는 뷰. 지도 타일 · 지역 요약 · 반경 집계 · 진단은 이 뷰만 읽는다
--    (관리자가 레이어를 비공개로 돌리면 그 종류의 보호지역이 한꺼번에 빠진다)
CREATE VIEW active_protected_area AS
    SELECT p.id, p.name, p.kind, p.designation, p.geom, p.source, p.source_date, p.ext_id, p.zone_label
    FROM protected_area p
    JOIN protected_kind k ON k.code = p.kind
    WHERE k.is_public;

-- 5. 사업장의 진단 입력(업종 · 발전원 · 면적 · 활동 · 위치 · 영역)이 바뀌면 입력 변경 번호를 1 올리고,
--    예전 진단으로 정한 위치 민감도 · 그룹별 이슈 수는 지운다. 진단은 그때의 번호를 함께 저장해 "지금 정보로 한 진단인지" 비교한다
CREATE FUNCTION track_site_input_revision()
 RETURNS trigger
 LANGUAGE plpgsql
AS $function$
BEGIN
    IF ROW(NEW.org_id, NEW.industry_code, NEW.energy_source, NEW.area_ha,
           NEW.activity_note, NEW.process_text, NEW.scale_text, NEW.material_text,
           ST_AsEWKB(NEW.geom), ST_AsEWKB(NEW.boundary))
       IS DISTINCT FROM
       ROW(OLD.org_id, OLD.industry_code, OLD.energy_source, OLD.area_ha,
           OLD.activity_note, OLD.process_text, OLD.scale_text, OLD.material_text,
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

CREATE TRIGGER site_input_revision_before_update
    BEFORE UPDATE ON site
    FOR EACH ROW EXECUTE FUNCTION track_site_input_revision();
