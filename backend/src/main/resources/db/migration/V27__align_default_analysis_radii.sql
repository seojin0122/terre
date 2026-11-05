-- 일반 완성본과 같은 후보 반경을 사용한다. 판정 기준 5km와 과거 진단 스냅샷은 바꾸지 않는다.
-- 기존 기본값만 갱신하고 별도로 정한 다른 반경 설정은 보존한다.
UPDATE app_setting SET value = '1,5,10'
WHERE key = 'analysis.radii_km' AND value = '1,3,5';
