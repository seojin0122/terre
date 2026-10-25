-- 사업장 소프트 삭제: 사업장을 지워도 행은 남기고 지운 시각만 적는다.
-- 진단 결과 · 근거 · 지표 설명 · 문의 · 보고서 스냅숏이 site 를 외래키로 가리키고 있어서(ON DELETE 규칙 없음),
-- 행을 실제로 지우면 DB 가 거절하거나 기록이 사라진다. 지운 사업장은 앱의 조회에서 빠진다(SiteEntity 의 @SoftDelete).
ALTER TABLE site ADD COLUMN deleted_at TIMESTAMPTZ;
COMMENT ON COLUMN site.deleted_at IS '지운 시각 — NULL 이면 사용 중';

-- 기업별 사업장 목록은 지우지 않은 것만 찾으므로, 지우지 않은 행만 담는 부분 인덱스를 둔다
CREATE INDEX idx_site_org_id_active ON site (org_id) WHERE deleted_at IS NULL;
