ALTER TABLE rnw_doc_analysis_candidate
    ADD COLUMN approved_by BIGINT REFERENCES member(id) ON DELETE SET NULL,
    ADD COLUMN approved_at TIMESTAMPTZ;
