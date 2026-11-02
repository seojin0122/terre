-- 추정값 설명(못 채운 이유 ESTIMATE)의 산출 방법 · 가정을 각각 보관한다 (S15P31C107-60)
-- 기존 설명은 그대로 둔다. reason 은 NOT NULL 이라 추정값은 "산출 방법: …\n가정: …" 을 함께 적어 예전 화면 · 파일에도 같은 설명이 나오게 한다.
ALTER TABLE indicator_explanation ADD COLUMN method TEXT;        -- 산출 방법(추정값일 때)
ALTER TABLE indicator_explanation ADD COLUMN assumption TEXT;    -- 가정(추정값일 때)
