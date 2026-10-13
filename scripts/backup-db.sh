#!/usr/bin/env bash
# PostgreSQL 일일 백업 (서버 cron 용). 사용법: /home/ubuntu/app/scripts/backup-db.sh
# 복원: gunzip -c backups/terre_2026-10-20.sql.gz | docker compose --env-file .env exec -T db psql -U terre -d terre
set -euo pipefail
APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BACKUP_DIR="$APP_DIR/backups"
mkdir -p "$BACKUP_DIR"
set -a; . "$APP_DIR/.env"; set +a
FILE="$BACKUP_DIR/${POSTGRES_DB}_$(date +%F).sql.gz"
docker compose -f "$APP_DIR/docker-compose.yml" --env-file "$APP_DIR/.env" exec -T db \
  pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner | gzip > "$FILE"
find "$BACKUP_DIR" -name '*.sql.gz' -mtime +7 -delete
echo "$(date '+%F %T') backup ok: $FILE ($(du -h "$FILE" | cut -f1))"
