-- 지도 표현 기본값만 추가한다. 관리자가 저장한 값과 기존 우선그룹 기준은 덮어쓰지 않는다.
INSERT INTO app_setting(key,value,note) VALUES
 ('hex.resolution','9','사업장 둘레 H3 해상도'),
 ('hex.species_grid_km','6','멸종위기종 기록을 공개하는 고정 격자 한 변(km)'),
 ('hex.near_km','1','육각 칸의 보호지역 근접 범위(km)'),
 ('hex.radius_km','5','사업장 둘레 육각 지도 범위(km)'),
 ('hex.distance_bands_km','1,3,5','보호지역까지 거리 표시 구간(km)'),
 ('priority.first_min','10','기존 우선그룹 매트릭스가 없을 때 압력×위치의 우선 확인 기준'),
 ('priority.check_min','5','기존 우선그룹 매트릭스가 없을 때 압력×위치의 확인 기준'),
 ('priority.no_location.first_min','4','기존 우선그룹 매트릭스가 없고 위치 미반영일 때 우선 확인 기준'),
 ('priority.no_location.check_min','3','기존 우선그룹 매트릭스가 없고 위치 미반영일 때 확인 기준')
ON CONFLICT(key) DO NOTHING;
