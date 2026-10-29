#!/usr/bin/env bash
# PostgreSQL 일일 백업 (서버 cron 용). 사용법: /home/ubuntu/app/scripts/backup-db.sh
# 복원은 운영 DB 에 바로 넣지 않는다. 빈 복구 DB 에 복원 → 검증 → 전환 (docs/05-deploy-flow.md §DB 백업).
set -euo pipefail
APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BACKUP_DIR="$APP_DIR/backups"
DB_CONTAINER="${DB_CONTAINER:-terre-service-db-1}"   # compose 프로젝트 이름(terre-service)이 고정이라 어느 폴더에서 띄워도 같다
mkdir -p "$BACKUP_DIR"
# 한 번에 하나만 실행 (cron 과 수동 실행이 겹치면 두 번째는 바로 종료). 잠금은 프로세스가 끝나면 풀린다
exec 9>"$BACKUP_DIR/.backup.lock"
flock -n 9 || { echo "$(date '+%F %T') backup skipped: already running"; exit 1; }
set -a; . "$APP_DIR/.env"; set +a
FILE="$BACKUP_DIR/${POSTGRES_DB}_$(date +%F).sql.gz"
TMP="$(mktemp "$FILE.partial.XXXXXX")"   # 실행마다 다른 임시 파일. 끝나면 mv 로 한 번에 게시
trap 'rm -f "$TMP"' EXIT
# 실행 중인 db 컨테이너에 직접 붙는다 (compose 파일 복사본에 기대지 않음). pipefail 로 pg_dump 실패가 종료 코드로 전파된다
docker exec "$DB_CONTAINER" pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner | gzip > "$TMP"
gzip -t "$TMP"
mv "$TMP" "$FILE"
find "$BACKUP_DIR" -name '*.sql.gz' -mtime +7 -delete
echo "$(date '+%F %T') backup ok: $FILE ($(du -h "$FILE" | cut -f1))"
