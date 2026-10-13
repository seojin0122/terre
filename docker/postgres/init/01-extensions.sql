-- 컨테이너 최초 생성 시 1회 실행 (docker-entrypoint-initdb.d)
CREATE EXTENSION IF NOT EXISTS postgis;          -- 공간 타입·면적·교차 연산 (ST_Area, ST_Intersection)
CREATE EXTENSION IF NOT EXISTS postgis_topology;
CREATE EXTENSION IF NOT EXISTS pg_trgm;          -- 행정구역명 부분 검색 (시군구·읍면동)
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
