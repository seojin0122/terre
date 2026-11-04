-- 승인한 범위와 원문 후보·검토자의 연결을 공시 근거 행에 보존한다.
ALTER TABLE evidence ADD COLUMN pdf_range_details JSONB;
