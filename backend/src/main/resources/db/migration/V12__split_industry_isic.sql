-- 업종(KSIC)과 국제 업종(ISIC)의 다대다 관계를 연결표로 나눈다.
-- 지금까지는 industry 한 칸에 ISIC 목록을 문자열로 이어 붙였다(isic_codes · isic_names · isic_names_en).
-- 한 칸에 여러 값이 들어 있으면 "이 ISIC 에 대응하는 KSIC" 를 찾을 수 없고 코드와 이름의 순서가 어긋날 수 있어서
-- ISIC 표(isic)와 연결표(industry_isic)로 나눈다. 엑셀 한 줄(KSIC 하나 + ISIC 하나)이 연결표 한 줄과 같다.

-- 0) 안전장치: 옛 ISIC 칸에 값이 있는 DB 에서는 값을 잃지 않도록 멈춘다.
--    (업종을 적재하는 기능이 아직 없어 모든 DB 에서 비어 있어야 한다. 값이 있다면 옮기는 SQL 을 따로 만들어야 한다.)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM industry WHERE isic_codes IS NOT NULL OR isic_names IS NOT NULL OR isic_names_en IS NOT NULL) THEN
        RAISE EXCEPTION 'industry 에 ISIC 값이 남아 있어 표를 나눌 수 없습니다. 값을 isic · industry_isic 로 먼저 옮기세요.';
    END IF;
END $$;

-- 1) 국제 업종 (isic)
CREATE TABLE isic (
    code VARCHAR(10) NOT NULL,    -- 국제 업종 코드(ISIC 4단계, 4자리)
    name_ko VARCHAR(300),         -- 국제 업종 한글 이름
    name_en VARCHAR(500),         -- 국제 업종 영문 이름 — 영문 검색용
    PRIMARY KEY (code)
);

-- 2) 업종-국제 업종 연결 (industry_isic) — KSIC 하나와 ISIC 하나의 짝
CREATE TABLE industry_isic (
    industry_code VARCHAR(40) NOT NULL,  -- 업종 코드 — → 업종(industry)
    isic_code VARCHAR(10) NOT NULL,      -- 국제 업종 코드 — → 국제 업종(isic)
    relation VARCHAR(10),                -- 관계 종류(KSIC→ISIC 대응 방향, 예: N:N)
    multi_isic BOOLEAN NOT NULL DEFAULT false,  -- 이 업종이 국제 업종 여러 개에 대응하는지(검토 필요 표시)
    encore_match VARCHAR(20),            -- 기준 활동 대응 단위(예: class)
    encore_row_id VARCHAR(40),           -- 기준 활동 행 번호
    version VARCHAR(40),                 -- 대응표 버전
    ref_date DATE,                       -- 대응표 기준일
    PRIMARY KEY (industry_code, isic_code),
    CONSTRAINT fk_industry_isic_industry_code FOREIGN KEY (industry_code) REFERENCES industry (code),
    CONSTRAINT fk_industry_isic_isic_code FOREIGN KEY (isic_code) REFERENCES isic (code)
);
-- 거꾸로(ISIC -> KSIC) 찾을 때 쓴다
CREATE INDEX idx_industry_isic_isic_code ON industry_isic (isic_code);

-- 3) industry 에서 목록을 이어 붙이던 칸을 없앤다. multi_isic(복수 ISIC 대응 표시)는 짝마다 붙는 값이라 연결표로 옮겼다.
ALTER TABLE industry
    DROP COLUMN isic_codes,
    DROP COLUMN isic_names,
    DROP COLUMN isic_names_en,
    DROP COLUMN multi_isic;
