-- 자동 작업 오류는 사용자가 누른 실행/재시도 횟수(attempts)와 구분한다.
-- 기존 실행/후보/완료 단위는 그대로 두고, 재시도할 수 있는 시각만 덧붙인다.
ALTER TABLE rnw_doc_analysis
    ADD COLUMN automatic_failures INTEGER NOT NULL DEFAULT 0 CHECK (automatic_failures >= 0),
    ADD COLUMN next_retry_at TIMESTAMPTZ;
