-- Keep the existing public-record conflict target used by GBIF and the handoff script.
-- For new DOCUMENT rows, source_label identifies the project, file hash and KTSN.
ALTER TABLE species_candidate ADD COLUMN document_name VARCHAR(300);
CREATE UNIQUE INDEX uk_species_candidate_document
    ON species_candidate (project_id, source_label, source_ref) WHERE document_name IS NOT NULL;
