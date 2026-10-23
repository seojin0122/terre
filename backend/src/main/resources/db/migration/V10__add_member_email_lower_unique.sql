-- 이메일은 대소문자를 구분하지 않고 하나만 가입할 수 있게 한다.
-- V9 의 uk_member_email 은 대소문자를 구분해서 User@x.com 과 user@x.com 이 둘 다 들어갈 수 있었고,
-- 로그인 조회(대소문자 무시)가 두 줄을 만나 오류가 날 수 있었다. 소문자로 바꾼 값 기준의 중복 금지를 더한다.
-- (V9 의 uk_member_email 은 이미 적용된 마이그레이션이라 그대로 둔다. 새 규칙이 더 엄격해서 겹쳐도 해가 없다.)
-- 주의: 대소문자만 다른 이메일이 이미 있는 DB 에서는 이 마이그레이션이 실패한다. 적용 전에
--   SELECT lower(email), count(*) FROM member GROUP BY 1 HAVING count(*) > 1;
-- 로 확인하고, 있으면 한쪽을 정리한 뒤 적용한다.
CREATE UNIQUE INDEX uk_member_email_lower ON member (lower(email));
