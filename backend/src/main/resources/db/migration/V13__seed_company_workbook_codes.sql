-- 빈 DB에서도 검증된 대조표를 적용할 수 있도록 표시용 코드만 준비한다.
-- 기존 코드·운영 설정은 보존하고, 점수와 판정표는 대조표 01 시트 적용 때 함께 저장한다.
INSERT INTO framework (code, name, version, sort) VALUES
    ('TNFD', 'TNFD 권고 공시', '2023', 1),
    ('GRI101', 'GRI 101 생물다양성', '2024', 2),
    ('ESRS_E4', 'ESRS E4 생물다양성·생태계', '2023', 3),
    ('CDSB', 'CDSB 생물다양성 적용지침', '2021', 4)
ON CONFLICT (code) DO NOTHING;

INSERT INTO pressure_level (code, name, label, score, sort) VALUES
    ('VH', '매우높음', '매우 높음', 0, 1),
    ('H', '높음', '높음', 0, 2),
    ('M', '보통', '보통', 0, 3),
    ('L', '낮음', '낮음', 0, 4),
    ('VL', '매우낮음', '매우 낮음', 0, 5),
    ('NA', '연관없음', '연관 없음', 0, 6),
    ('ND', '데이터없음', '데이터 없음', 0, 7)
ON CONFLICT (code) DO NOTHING;

INSERT INTO location_level (code, name, score, rule, sort) VALUES
    ('HIGH', '높음', 0, '사업장이 민감지역 안에 있거나, 기준 반경 안에 멸종위기 야생생물 기록이 있어요', 1),
    ('MID', '보통', 0, '사업장은 민감지역 밖이지만, 기준 반경 안에 보호지역 등 민감지역이 있어요', 2),
    ('LOW', '낮음', 0, '위 조건에 해당하지 않아요', 3),
    ('ND', '데이터없음', 0, '판정에 필요한 보호지역 자료가 없어요', 4)
ON CONFLICT (code) DO NOTHING;

INSERT INTO priority_group (code, name, sort, shown) VALUES
    ('FIRST', '우선 확인', 1, TRUE),
    ('CHECK', '확인', 2, TRUE),
    ('REFERENCE', '참고', 3, TRUE),
    ('INCALCULABLE', '산정 불가', 4, TRUE),
    ('NOT_RELEVANT', '해당 없음', 5, FALSE)
ON CONFLICT (code) DO NOTHING;
