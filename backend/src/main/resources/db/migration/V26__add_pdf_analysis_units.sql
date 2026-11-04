-- 검증한 후보와 처리 단위를 함께 보존해 실패 단위만 다시 실행한다.
ALTER TABLE pdf_analysis ADD COLUMN units JSONB NOT NULL DEFAULT '[]';
ALTER TABLE pdf_analysis DROP CONSTRAINT pdf_analysis_status_check;
ALTER TABLE pdf_analysis ADD CONSTRAINT pdf_analysis_status_check CHECK (status IN
    ('PROCESSING','SUCCEEDED','PARTIAL','NO_EVIDENCE','NO_TEXT','UNSUPPORTED','INVALID_FILE','FAILED'));
