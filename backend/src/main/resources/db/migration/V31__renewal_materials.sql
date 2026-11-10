-- Additive renewal library/jobs. Existing team tables and values are not replaced.
-- 사업장 자료: 고객사가 올린 사후환경영향조사 · IBAT · WWF BRF 보고서와, 거기서 입력 · 추출한 값.
-- 공통 지역 관측 자료(species_observation)와 다른 자료다. 고객사 안에서만 쓰고 진단 계산 · 공시 근거에 자동으로 들어가지 않는다.
-- 재업로드는 새 revision 으로 남기고, 성공한 뒤에만 current_revision_id 를 옮긴다. 실패해도 앞 값이 그대로다.

CREATE TABLE rnw_material (
    id                  BIGSERIAL PRIMARY KEY,
    org_id              BIGINT NOT NULL REFERENCES organization(id),
    -- 자료가 있는 사업장은 지우지 못하게 막는다(자료를 조용히 함께 지우지 않는다)
    site_id             BIGINT NOT NULL REFERENCES site(id) ON DELETE RESTRICT,
    kind                VARCHAR(20) NOT NULL CHECK (kind IN ('POST_EIA', 'IBAT', 'WWF_BRF')),
    current_revision_id BIGINT,
    archived_at         TIMESTAMPTZ,
    created_by          BIGINT REFERENCES member(id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX rnw_material_site ON rnw_material(site_id, kind);

CREATE TABLE rnw_material_revision (
    id              BIGSERIAL PRIMARY KEY,
    material_id     BIGINT NOT NULL REFERENCES rnw_material(id) ON DELETE CASCADE,
    revision_no     INTEGER NOT NULL,
    -- 사후환경영향조사: 보고 연도 · 차년도 · 실제 조사 범위
    report_year     INTEGER,
    survey_round    INTEGER,
    survey_scope    TEXT,
    -- IBAT 분석일, WWF BRF 내보낸 날짜
    reference_date  DATE,
    -- REGISTERED 원본만 등록 · EXTRACTED 추출(확인 전) · EXTRACT_FAILED 추출 실패 · MANUAL 수동 입력 자료
    status          VARCHAR(20) NOT NULL CHECK (status IN ('REGISTERED', 'EXTRACTED', 'EXTRACT_FAILED', 'MANUAL')),
    extract_message TEXT,
    -- 어떤 추출 기준으로 읽었는지. 상세 정의서 전에는 잠정 기준이다
    mapping_version VARCHAR(60),
    -- 읽지 않고 남긴 시트 · 열 등 정의서로 정할 것
    extract_notes   TEXT,
    created_by      BIGINT REFERENCES member(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (material_id, revision_no)
);
ALTER TABLE rnw_material
    ADD CONSTRAINT rnw_material_current_fk FOREIGN KEY (current_revision_id) REFERENCES rnw_material_revision(id);

-- 큰 원본을 나눠 받는 중간 기록. 완료한 뒤 자료 등록에서 가져다 쓴다
CREATE TABLE rnw_material_upload (
    token          UUID PRIMARY KEY,
    org_id         BIGINT NOT NULL REFERENCES organization(id),
    created_by     BIGINT REFERENCES member(id),
    file_name      VARCHAR(300) NOT NULL,
    extension      VARCHAR(10) NOT NULL,
    size_bytes     BIGINT NOT NULL,
    chunk_bytes    INTEGER NOT NULL,
    next_chunk     INTEGER NOT NULL DEFAULT 0,
    temp_path      TEXT NOT NULL,
    storage_path   TEXT,
    sha256         CHAR(64),
    status         VARCHAR(12) NOT NULL DEFAULT 'RECEIVING' CHECK (status IN ('RECEIVING', 'COMPLETED', 'USED')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX rnw_material_upload_org ON rnw_material_upload(org_id, status);

CREATE TABLE rnw_material_file (
    id            BIGSERIAL PRIMARY KEY,
    revision_id   BIGINT NOT NULL REFERENCES rnw_material_revision(id) ON DELETE CASCADE,
    -- ORIGINAL 원본(사후조사) · SOURCE_XLSX 값을 읽는 Excel · VIEW_PDF 열람용 PDF
    role          VARCHAR(12) NOT NULL CHECK (role IN ('ORIGINAL', 'SOURCE_XLSX', 'VIEW_PDF')),
    file_name     VARCHAR(300) NOT NULL,
    mime          VARCHAR(120) NOT NULL,
    size_bytes    BIGINT NOT NULL,
    sha256        CHAR(64) NOT NULL,
    storage_path  TEXT NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX rnw_material_file_revision ON rnw_material_file(revision_id);
CREATE INDEX rnw_material_file_sha ON rnw_material_file(sha256);

-- Excel 에서 추출한 값(IBAT · WWF BRF). 읽은 그대로의 값과 사람이 확인 · 수정한 값을 함께 둔다
CREATE TABLE rnw_material_value (
    id             BIGSERIAL PRIMARY KEY,
    revision_id    BIGINT NOT NULL REFERENCES rnw_material_revision(id) ON DELETE CASCADE,
    section        VARCHAR(40) NOT NULL,
    field_key      VARCHAR(120) NOT NULL,
    label          VARCHAR(300) NOT NULL,
    sort_no        INTEGER NOT NULL,
    -- VALUE 값 있음 · NOT_APPLICABLE 해당 없음 · NOT_ASSESSED 미평가 · EMPTY 원본이 비어 있음. 서로 다른 상태라 0 이나 빈 글자로 합치지 않는다
    extracted_state VARCHAR(16) NOT NULL CHECK (extracted_state IN ('VALUE', 'NOT_APPLICABLE', 'NOT_ASSESSED', 'EMPTY')),
    extracted_text  TEXT,
    extracted_num   NUMERIC,
    unit            VARCHAR(40),
    source_file_id  BIGINT REFERENCES rnw_material_file(id),
    source_sheet    VARCHAR(120),
    source_cell     VARCHAR(20),
    source_page     INTEGER,
    -- UNREVIEWED 확인 전 · CONFIRMED 확인함 · CORRECTED 고침 · EXCLUDED 제외
    review_state    VARCHAR(12) NOT NULL DEFAULT 'UNREVIEWED' CHECK (review_state IN ('UNREVIEWED', 'CONFIRMED', 'CORRECTED', 'EXCLUDED')),
    reviewed_state  VARCHAR(16) CHECK (reviewed_state IN ('VALUE', 'NOT_APPLICABLE', 'NOT_ASSESSED', 'EMPTY')),
    reviewed_text   TEXT,
    reviewed_num    NUMERIC,
    reviewed_by     BIGINT REFERENCES member(id),
    reviewed_at     TIMESTAMPTZ
);
CREATE INDEX rnw_material_value_revision ON rnw_material_value(revision_id, section, sort_no);

-- 사후환경영향조사 조사결과 요약표: 항목 · 시기별 한 행. 사람이 입력한다
CREATE TABLE rnw_material_survey_row (
    id              BIGSERIAL PRIMARY KEY,
    revision_id     BIGINT NOT NULL REFERENCES rnw_material_revision(id) ON DELETE CASCADE,
    item            VARCHAR(200) NOT NULL,
    -- 사후조사 시기와 평가서 기준 시기. 원본에는 한 칸에 함께 적혀 있어 사람이 나눠 적는다
    period          VARCHAR(100) NOT NULL,
    baseline_period VARCHAR(100),
    baseline_value  VARCHAR(200),
    current_value   VARCHAR(200),
    unit            VARCHAR(40),
    criterion       VARCHAR(300),
    criterion_met   VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN' CHECK (criterion_met IN ('MET', 'NOT_MET', 'NOT_APPLICABLE', 'UNKNOWN')),
    issue_cause     TEXT,
    action_taken    TEXT,
    method          TEXT,
    source_file_id  BIGINT NOT NULL REFERENCES rnw_material_file(id),
    source_page     INTEGER NOT NULL CHECK (source_page > 0),
    created_by      BIGINT REFERENCES member(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by      BIGINT REFERENCES member(id),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX rnw_material_survey_row_revision ON rnw_material_survey_row(revision_id, id);

-- AI 문서 분석: 사업장 문서에서 공시 근거 후보를 찾는 작업과 결과.
-- 분석은 서버 작업자가 단위(쪽 묶음)마다 처리하고 끝날 때마다 저장한다. 서버가 다시 켜져도 임대가 끝난 작업을 이어 받는다.
-- 후보는 언제나 확인 전 제안이다. 근거 저장은 사용자가 기존 근거 입력으로 따로 한다(Verified 로 바꾸지 않는다).

-- 일반 문서(지속가능경영보고서 등)도 사업장 자료로 올린다
ALTER TABLE rnw_material DROP CONSTRAINT rnw_material_kind_check;
ALTER TABLE rnw_material ADD CONSTRAINT rnw_material_kind_check CHECK (kind IN ('POST_EIA', 'IBAT', 'WWF_BRF', 'DOCUMENT'));

CREATE TABLE rnw_doc_analysis (
    id               BIGSERIAL PRIMARY KEY,
    org_id           BIGINT NOT NULL REFERENCES organization(id),
    site_id          BIGINT NOT NULL REFERENCES site(id) ON DELETE RESTRICT,
    material_id      BIGINT NOT NULL REFERENCES rnw_material(id),
    file_id          BIGINT NOT NULL REFERENCES rnw_material_file(id),
    -- 실행을 구분하는 값: 파일 지문 · 분석 당시 항목 정의 지문 · 분석 버전. 하나라도 바뀌면 새 실행
    file_sha256      CHAR(64) NOT NULL,
    framework        VARCHAR(20) NOT NULL,
    indicator_defs   JSONB NOT NULL,
    defs_hash        CHAR(64) NOT NULL,
    analyzer_version VARCHAR(80) NOT NULL,
    -- QUEUED 대기 · RUNNING 처리 중 · SUCCEEDED 끝남(후보 있음) · NO_EVIDENCE 끝남(후보 없음)
    -- PARTIAL 끝났지만 일부 쪽 · 단위 실패 · FAILED 후보 없이 실패 · INVALID_FILE 파일 전체 문제
    status           VARCHAR(20) NOT NULL DEFAULT 'QUEUED'
                     CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'NO_EVIDENCE', 'PARTIAL', 'FAILED', 'INVALID_FILE')),
    -- INSPECT 파일 검사 · AI 항목 찾기 · DONE 끝
    phase            VARCHAR(20) NOT NULL DEFAULT 'INSPECT' CHECK (phase IN ('INSPECT', 'AI', 'DONE')),
    page_count       INTEGER,
    pages_text       INTEGER,
    pages_scan       INTEGER,
    error_code       VARCHAR(60),
    attempts         INTEGER NOT NULL DEFAULT 0,
    calls            INTEGER NOT NULL DEFAULT 0,
    input_tokens     BIGINT NOT NULL DEFAULT 0,
    output_tokens    BIGINT NOT NULL DEFAULT 0,
    lease_token      UUID,
    lease_until      TIMESTAMPTZ,
    requested_by     BIGINT REFERENCES member(id),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at       TIMESTAMPTZ,
    finished_at      TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- 끝난 작업의 알림을 사용자가 봤는지(같은 알림을 다시 띄우지 않는다)
    seen_at          TIMESTAMPTZ,
    UNIQUE (file_id, defs_hash, analyzer_version)
);
CREATE INDEX rnw_doc_analysis_org ON rnw_doc_analysis(org_id, created_at DESC);
CREATE INDEX rnw_doc_analysis_work ON rnw_doc_analysis(status, lease_until) WHERE status IN ('QUEUED', 'RUNNING');

CREATE TABLE rnw_doc_analysis_page (
    analysis_id BIGINT NOT NULL REFERENCES rnw_doc_analysis(id) ON DELETE CASCADE,
    page        INTEGER NOT NULL,
    -- TEXT 글자 쪽 · SCAN 스캔 쪽(글자가 거의 없다)
    kind        VARCHAR(10) NOT NULL CHECK (kind IN ('TEXT', 'SCAN')),
    chars       INTEGER NOT NULL DEFAULT 0,
    images      INTEGER NOT NULL DEFAULT 0,
    -- AI: WAIT 아직 · DONE 끝 · FAILED 읽지 못함
    ai_state    VARCHAR(10) NOT NULL DEFAULT 'WAIT' CHECK (ai_state IN ('WAIT', 'DONE', 'FAILED')),
    -- 글자 대조(OCR): NONE 필요 없음(글자 쪽) · QUEUED 대기 · DONE 끝 · FAILED 실패
    ocr_state   VARCHAR(10) NOT NULL DEFAULT 'NONE' CHECK (ocr_state IN ('NONE', 'QUEUED', 'DONE', 'FAILED')),
    error_code  VARCHAR(60),
    PRIMARY KEY (analysis_id, page)
);

-- 처리 단위: 쪽 묶음 하나. 사실 추출 결과를 저장해 두고, 항목 연결이 실패하면 사실은 다시 뽑지 않는다
CREATE TABLE rnw_doc_analysis_unit (
    analysis_id   BIGINT NOT NULL REFERENCES rnw_doc_analysis(id) ON DELETE CASCADE,
    seq           INTEGER NOT NULL,
    first_page    INTEGER NOT NULL,
    last_page     INTEGER NOT NULL,
    -- WAIT 아직 · DONE 끝(후보 있음) · NO_EVIDENCE 끝(후보 없음) · FAILED 실패
    status        VARCHAR(12) NOT NULL DEFAULT 'WAIT' CHECK (status IN ('WAIT', 'DONE', 'NO_EVIDENCE', 'FAILED')),
    error_code    VARCHAR(60),
    attempts      INTEGER NOT NULL DEFAULT 0,
    facts         JSONB,
    ms            INTEGER,
    finished_at   TIMESTAMPTZ,
    PRIMARY KEY (analysis_id, seq)
);

CREATE TABLE rnw_doc_analysis_candidate (
    analysis_id     BIGINT NOT NULL REFERENCES rnw_doc_analysis(id) ON DELETE CASCADE,
    -- 순번은 바뀌지 않는다. 다시 분석해 생긴 후보는 뒤에 붙는다
    ordinal         INTEGER NOT NULL,
    unit_seq        INTEGER NOT NULL,
    indicator_id    BIGINT NOT NULL REFERENCES indicator(id),
    page            INTEGER NOT NULL,
    quote           TEXT NOT NULL,
    reason          TEXT,
    value_text      TEXT,
    -- DOCUMENTED 실적 · NEGATIVE 하지 않음 · PLANNED 계획 · NOT_MEASURED 미측정 · UNCLEAR 불명확
    statement_kind  VARCHAR(20) NOT NULL,
    period          TEXT,
    scope           TEXT,
    measurements    JSONB NOT NULL DEFAULT '[]',
    ranges          JSONB NOT NULL DEFAULT '[]',
    -- 원문을 어디서 읽었나: TEXT PDF 글자 · IMAGE 쪽 그림(스캔 쪽)
    source          VARCHAR(10) NOT NULL CHECK (source IN ('TEXT', 'IMAGE')),
    -- 대조: TEXT_MATCHED PDF 글자와 같음 · IMAGE_ONLY 그림에서 읽음(대조 전) · OCR_MATCHED 글자 인식과 같음
    --       OCR_MISMATCH 글자 인식과 다름 · OCR_FAILED 글자 인식 실패
    check_state     VARCHAR(20) NOT NULL
                    CHECK (check_state IN ('TEXT_MATCHED', 'IMAGE_ONLY', 'OCR_MATCHED', 'OCR_MISMATCH', 'OCR_FAILED')),
    regions         JSONB NOT NULL DEFAULT '[]',
    ocr_reading     TEXT,
    -- 사람이 확인해야 할 점(보류한 필드와 이유)
    review_notes    JSONB NOT NULL DEFAULT '[]',
    dismissed_at    TIMESTAMPTZ,
    dismissed_by    BIGINT REFERENCES member(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (analysis_id, ordinal)
);
CREATE INDEX doc_candidate_page ON rnw_doc_analysis_candidate(analysis_id, page);

-- 스캔 쪽 글자 인식 작업. OCR 작업자가 가져가(임대) 읽고 결과를 돌려준다. 분석을 막지 않는다
CREATE TABLE rnw_doc_ocr_job (
    id           BIGSERIAL PRIMARY KEY,
    analysis_id  BIGINT NOT NULL REFERENCES rnw_doc_analysis(id) ON DELETE CASCADE,
    page         INTEGER NOT NULL,
    status       VARCHAR(10) NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    lease_token  UUID,
    lease_until  TIMESTAMPTZ,
    attempts     INTEGER NOT NULL DEFAULT 0,
    blocks       JSONB,
    error_code   VARCHAR(60),
    ms           INTEGER,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at  TIMESTAMPTZ,
    UNIQUE (analysis_id, page)
);
CREATE INDEX rnw_doc_ocr_job_queue ON rnw_doc_ocr_job(status, created_at) WHERE status IN ('QUEUED', 'RUNNING');

-- 근거가 어느 사업장 문서 · 쪽에서 왔는지(AI 후보를 초안으로 가져와 저장한 경우)


-- 스캔 표 쪽 글자 인식 대조에 '숫자는 글자 인식과 같음'(OCR_NUMBERS)을 더한다.
-- 문장 전체가 같으면 OCR_MATCHED, 기호 · 단위는 달라도 숫자가 같은 순서로 모두 있으면 OCR_NUMBERS(위치 상자 있음),
-- 숫자가 빠지면 OCR_MISMATCH(찾지 못한 숫자를 알려 준다). OCR_NUMBERS 는 '확인 필요'로 세지 않는다.
ALTER TABLE rnw_doc_analysis_candidate DROP CONSTRAINT IF EXISTS rnw_doc_analysis_candidate_check_state_check;
ALTER TABLE rnw_doc_analysis_candidate ADD CONSTRAINT rnw_doc_analysis_candidate_check_state_check
    CHECK (check_state IN ('TEXT_MATCHED', 'IMAGE_ONLY', 'OCR_MATCHED', 'OCR_NUMBERS', 'OCR_MISMATCH', 'OCR_FAILED'));

-- 사업장 문서(일반 문서)의 제목. 올릴 때 입력하고, 비우면 원본 파일 이름이 제목이 된다.
-- 같은 사업장 안에서 같은 제목(앞뒤 빈칸 · 대소문자 무시)은 두지 않는다(숨긴 문서는 빼고 서비스에서 확인한다).
ALTER TABLE rnw_material ADD COLUMN title VARCHAR(300);

-- 이미 올린 일반 문서: 지금 원본 파일 이름을 제목으로. 같은 사업장에 같은 이름이 여럿이면 뒤 것에 번호를 붙인다
WITH named AS (
    SELECT m.id, m.site_id,
           (SELECT f.file_name FROM rnw_material_file f
             WHERE f.revision_id = m.current_revision_id AND f.role = 'ORIGINAL' ORDER BY f.id LIMIT 1) AS name
      FROM rnw_material m WHERE m.kind = 'DOCUMENT'),
ranked AS (
    SELECT id, name, row_number() OVER (PARTITION BY site_id, lower(btrim(name)) ORDER BY id) AS n
      FROM named WHERE name IS NOT NULL)
UPDATE rnw_material m
   SET title = left(CASE WHEN r.n = 1 THEN r.name ELSE r.name || ' (' || r.n || ')' END, 300)
  FROM ranked r WHERE r.id = m.id;

CREATE INDEX rnw_material_title ON rnw_material (site_id, lower(btrim(title))) WHERE title IS NOT NULL;


-- Native source IDs keep existing uploads/AI/materials authoritative and addressable.
ALTER TABLE rnw_material ADD COLUMN legacy_material_id BIGINT UNIQUE REFERENCES site_material(id);
ALTER TABLE rnw_material ADD COLUMN legacy_survey_year_label TEXT;
ALTER TABLE rnw_material_upload ADD COLUMN upload_id BIGINT REFERENCES upload(id);
ALTER TABLE rnw_material_file ADD COLUMN upload_id BIGINT REFERENCES upload(id);
CREATE INDEX rnw_material_file_upload ON rnw_material_file(upload_id);

-- A retained native source remains private after its library document is deleted.
CREATE TABLE rnw_upload_policy (
 upload_id BIGINT PRIMARY KEY REFERENCES upload(id),
 org_id BIGINT NOT NULL REFERENCES organization(id),
 site_id BIGINT NOT NULL REFERENCES site(id),
 kind VARCHAR(20) NOT NULL CHECK(kind IN ('POST_EIA','IBAT','WWF_BRF','DOCUMENT'))
);
