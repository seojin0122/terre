-- 같은 코드라도 다른 차수의 명칭·근거가 섞이지 않게 현재 분류 차수를 기록한다.
ALTER TABLE isic ADD COLUMN revision INTEGER NOT NULL DEFAULT 4 CHECK (revision > 0);

-- 별도 관리 표 대신 기존 적용 이력에 출처·원본 경로·교체 전 ENCORE 근거를 보관한다.
ALTER TABLE table_version ADD COLUMN metadata JSONB NOT NULL DEFAULT '{}'::jsonb;
