-- 레이어 종류가 어느 자료원에서 왔는지를 표의 칸으로 옮긴다.
-- 전에는 JdbcMapLayerRepository 어댑터에 "이 코드들은 브이월드, 이건 국립공원 완충" 처럼 박혀 있었다.
-- protected_kind 는 관리자가 등록·수정하는 기준표라(F-32 레이어 등록, registered_by 칸 참고),
-- 코드에 고정하지 않고 표에서 읽는 게 맞다 (docs/06-backend-ddd.md 49줄).
ALTER TABLE protected_kind ADD COLUMN data_source_code VARCHAR(40);  -- 자료원 코드 — → 자료원(data_source)
ALTER TABLE protected_kind ADD CONSTRAINT fk_protected_kind_data_source_code
    FOREIGN KEY (data_source_code) REFERENCES data_source (code);
CREATE INDEX idx_protected_kind_data_source_code ON protected_kind (data_source_code);

-- 지금까지 코드에 박혀 있던 연결을 그대로 옮긴다. 값이 바뀌는 게 아니라 자리만 바뀐다.
-- 자료원 행이 아직 없는 DB(새로 만든 개발용 등)에서는 건너뛴다 — 외래키를 어기지 않기 위해서다.
UPDATE protected_kind SET data_source_code = 'NP_BUFFER'
WHERE code = 'NATIONAL_PARK_3KM'
  AND EXISTS (SELECT 1 FROM data_source WHERE code = 'NP_BUFFER');

UPDATE protected_kind SET data_source_code = 'PROTECTED_VWORLD'
WHERE code IN ('NATIONAL_PARK', 'PROVINCIAL_PARK', 'COUNTY_PARK', 'WETLAND', 'MARINE_PROTECTED',
               'WILDLIFE_PROTECTION', 'FOREST_PROTECTION', 'BAEKDUDAEGAN', 'WATER_SOURCE')
  AND EXISTS (SELECT 1 FROM data_source WHERE code = 'PROTECTED_VWORLD');
