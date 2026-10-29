-- 구버전 적재기가 모든 기본 종류에 넣던 초록색을 종류별 기본색으로 보완한다.
-- 별도 지정색, 관리자 등록/파일 업로드 흔적, 사용자 추가 종류는 보존한다.
-- 색 수정 이력은 없으므로 관리자가 같은 초록색을 직접 선택한 경우와는 구별할 수 없다.
UPDATE protected_kind k
SET color = p.color
FROM (VALUES
    ('NATIONAL_PARK', '#1f9d61'),
    ('WETLAND', '#0f9fb5'),
    ('BAEKDUDAEGAN', '#3f7d32'),
    ('PROVINCIAL_PARK', '#4fae76'),
    ('COUNTY_PARK', '#7cbf92'),
    ('WATER_SOURCE', '#3d8bfd'),
    ('MARINE_PROTECTED', '#1d6fb8'),
    ('WILDLIFE_PROTECTION', '#9a7b2f'),
    ('FOREST_PROTECTION', '#5c8a3a'),
    ('NATIONAL_PARK_3KM', '#1f9d61')
) AS p(code, color)
WHERE k.code = p.code
  AND lower(k.color) = '#1f9d61'
  AND k.registered_by IS NULL
  AND k.registered_at IS NULL
  AND k.file_name IS NULL
  AND k.color IS DISTINCT FROM p.color;
