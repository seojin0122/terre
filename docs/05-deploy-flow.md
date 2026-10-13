# 05. 배포 흐름 및 운영

## 전체 흐름
```
개발자 push(feature) → MR → develop 머지
   └→ GitLab CI: test → build(이미지) → deploy-dev (자동)
develop → main MR 머지
   └→ GitLab CI: test → build → deploy-prod (수동 ▶)
EC2: docker compose pull → up -d  (nginx / frontend / backend / postgres(PostGIS) / redis)
```

## EC2 디렉토리 구조
```
/home/ubuntu/app/
├── docker-compose.yml      ← CI 가 매 배포마다 scp 로 덮어씀
├── .env                    ← 수동 관리 (.env.example 참고)
├── docker/nginx/default.conf
└── docker/postgres/init/01-extensions.sql   ← PostGIS 확장 (DB 최초 생성 시 1회)
```

## 최초 1회 수동 작업
1. `scripts/setup-server.sh` 실행
2. `~/app/.env` 작성
3. 도메인 연결 후 인증서: `sudo certbot certonly --standalone -d <도메인>`
4. `docker/nginx/default.conf` 의 `YOUR_DOMAIN` 치환
5. GitLab Runner 등록 (docs/02)
6. CI/CD Variables 입력 (docs/01 §6)
7. develop 에 아무 커밋이나 푸시 → 파이프라인 확인

## 수동 롤백
```bash
cd ~/app
IMAGE_TAG=<이전 커밋 short sha> docker compose up -d backend frontend
```
이미지 태그는 GitLab **Deploy → Container Registry** 에서 확인.

## 로그 확인
```bash
docker compose logs -f backend
docker compose logs -f nginx
```

## DB 백업
`scripts/backup-db.sh` 가 PostgreSQL 을 `~/app/backups/` 에 덤프하고 7일 지난 파일을 지운다.
```bash
crontab -e
0 4 * * * /home/ubuntu/app/scripts/backup-db.sh >> /home/ubuntu/app/backups/backup.log 2>&1
```
복원: `gunzip -c backups/terre_2026-10-20.sql.gz | docker compose exec -T postgres psql -U terre -d terre`

## 인증서 갱신 (3개월마다)
```bash
sudo certbot renew && docker compose restart nginx
```
crontab 에 아래 등록:
```
0 3 1 * * certbot renew -q && docker compose -f /home/ubuntu/app/docker-compose.yml restart nginx
```
