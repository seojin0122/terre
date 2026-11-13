-- 기업이 일반 문서의 특정 판을 특정 프로젝트에 공유한다. 새 판은 다시 확인해야 한다.
ALTER TABLE rnw_material_revision
    ADD COLUMN consultant_project_id BIGINT REFERENCES customer_project(id) ON DELETE SET NULL;
CREATE INDEX rnw_material_revision_consultant_project
    ON rnw_material_revision(consultant_project_id) WHERE consultant_project_id IS NOT NULL;

ALTER TABLE rnw_doc_analysis
    ADD COLUMN consultant_requested BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN consultant_project_id BIGINT REFERENCES customer_project(id) ON DELETE SET NULL;
CREATE INDEX rnw_doc_analysis_consultant_project
    ON rnw_doc_analysis(consultant_project_id) WHERE consultant_project_id IS NOT NULL;
