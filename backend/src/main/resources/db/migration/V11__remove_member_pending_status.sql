-- 회원 상태에서 승인 대기(PENDING)를 없앤다. 가입한 기업 담당자는 바로 쓸 수 있는 ACTIVE 로 저장한다(화면명세서 S-02).
-- 1) 아직 남아 있는 PENDING 회원은 ACTIVE 로 바꾼다. (가입 기능이 배포된 적이 없어 시험 계정만 해당한다.
--    승인 전 계정이 실제로 있는 DB 에서는 이 UPDATE 가 그 계정을 활성화하므로, 적용 전 SELECT count(*) FROM member WHERE status = 'PENDING'; 로 확인한다.)
UPDATE member SET status = 'ACTIVE' WHERE status = 'PENDING';
-- 2) 새 회원의 기본 상태도 ACTIVE 로 바꾼다. (V9 는 'PENDING' 이 기본값이었다.)
ALTER TABLE member ALTER COLUMN status SET DEFAULT 'ACTIVE';
COMMENT ON COLUMN member.status IS '계정 상태 — ACTIVE 사용 중 · DISABLED 정지';
