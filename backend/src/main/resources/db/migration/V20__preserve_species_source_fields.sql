-- 원본 보완 적재는 기존 종 번호·사진·보호속성·관측 참조를 변경하지 않는다.
ALTER TABLE species ADD COLUMN source_fields JSONB;
COMMENT ON COLUMN species.source_fields IS '국가생물종목록 원본 헤더·전체 셀·열 키·파일 지문·원본 행 위치';

CREATE TABLE species_source_column (
    field_key TEXT PRIMARY KEY,
    column_index INTEGER NOT NULL CHECK (column_index >= 0),
    original_headers JSONB NOT NULL,
    label TEXT NOT NULL,
    display_allowed BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE
);
