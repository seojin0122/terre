#!/usr/bin/env bash
# 부하 테스트 동안 서버에서 도는 관찰 기록 (S15P31C107-126). run.ps1 이 서버에 올려 백그라운드로 띄우고, 끝나면 멈춘다.
#   bash monitor.sh <기록 폴더>
# stats.csv: 시각, 컨테이너, CPU%, 메모리 사용/상한, 메모리%  (약 1~2초 간격, docker stats 한 번에 1초 남짓 걸림)
# db.csv:    시각, 전체 연결 수, 실행 중 쿼리 수, 잠금 대기 수 (5초 간격)
set -u
OUT=${1:?기록 폴더}
mkdir -p "$OUT"
DB=terre-service-db-1

(
  while true; do
    now=$(date '+%H:%M:%S')
    docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}},{{.MemPerc}}' \
      | sed "s|^|$now,|" >> "$OUT/stats.csv"
  done
) &

(
  while true; do
    now=$(date '+%H:%M:%S')
    row=$(docker exec "$DB" sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "
      select count(*),
             count(*) filter (where state = '\''active'\''),
             count(*) filter (where wait_event_type = '\''Lock'\'')
      from pg_stat_activity where datname = current_database()"' 2>/dev/null | tr '|' ',')
    echo "$now,${row:-error}" >> "$OUT/db.csv"
    sleep 5
  done
) &

wait
