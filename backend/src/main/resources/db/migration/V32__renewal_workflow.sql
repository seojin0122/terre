-- Keep native evidence and uploads. This table adds only the renewal document/page reference.
CREATE TABLE rnw_evidence_source (
    org_id BIGINT NOT NULL REFERENCES organization(id),
    indicator_id BIGINT NOT NULL REFERENCES indicator(id),
    site_key BIGINT NOT NULL DEFAULT 0,
    material_file_id BIGINT NOT NULL REFERENCES rnw_material_file(id) ON DELETE CASCADE,
    upload_id BIGINT NOT NULL REFERENCES upload(id),
    page_ref VARCHAR(200),
    PRIMARY KEY(org_id,indicator_id,site_key)
);
CREATE INDEX idx_rnw_evidence_source_material ON rnw_evidence_source(material_file_id);
