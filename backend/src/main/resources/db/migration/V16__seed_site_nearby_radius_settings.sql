-- 주변 조회 지도 원·민감 판정·보호종 공개 기준을 설정 표에 준비한다.
-- 이미 운영자가 지정한 값이 있으면 덮어쓰지 않는다.
INSERT INTO app_setting(key, value, note) VALUES
    ('analysis.radii_km', '1,3,5', '사업장 주변 지도 원과 면적 집계 반경(km, 쉼표 구분)'),
    ('analysis.core_radius_km', '5', '민감지역 내부·근접 판정 기준 반경(km, 분석 반경 중 하나)'),
    ('species.min_display_radius_km', '5', '보호종 고유종 수를 공개할 최소 반경(km)')
ON CONFLICT (key) DO NOTHING;
