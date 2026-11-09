-- V29 이후 자료원이 적재된 DB에서 아직 비어 있는 알려진 종류만 연결한다.
-- 관리자가 직접 연결한 자료원은 유지한다. 자료원이 없으면 적재기가 나중에 채운다.
UPDATE protected_kind SET data_source_code = 'NP_BUFFER'
WHERE code = 'NATIONAL_PARK_3KM' AND data_source_code IS NULL
  AND EXISTS (SELECT 1 FROM data_source WHERE code = 'NP_BUFFER');

UPDATE protected_kind SET data_source_code = 'PROTECTED_VWORLD'
WHERE code IN ('NATIONAL_PARK', 'PROVINCIAL_PARK', 'COUNTY_PARK', 'WETLAND', 'MARINE_PROTECTED',
               'WILDLIFE_PROTECTION', 'FOREST_PROTECTION', 'BAEKDUDAEGAN', 'WATER_SOURCE')
  AND data_source_code IS NULL
  AND EXISTS (SELECT 1 FROM data_source WHERE code = 'PROTECTED_VWORLD');
