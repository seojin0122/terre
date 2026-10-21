# 05. 배포 흐름 및 운영

## 전체 흐름
```
개발자 push(feature) → MR → develop 머지
   └→ GitLab CI: test → build(이미지) → deploy-dev (자동)
develop → main MR 머지
   └→ GitLab CI: test → build → deploy-prod (수동 ▶)
서버: docker compose --profile app pull → up -d  (db / redis / backend / screening / web)
바깥에 열리는 건 web(8088) 하나. HTTPS 는 호스트 nginx 를 앞에 둠 (docker/nginx/default.conf 예시)
```

## EC2 디렉토리 구조
```
/home/ubuntu/app/
├── docker-compose.yml      ← CI 가 매 배포마다 scp 로 덮어씀
├── .env                    ← 수동 관리 (.env.example 참고, COOKIE_SECURE·WEB_PORT 포함)
├── scripts/backup-db.sh    ← CI 가 복사
├── data/tiles/dem/         ← 고도 타일 (개발 PC 에서 복사, 선택)
└── backups/                ← DB 백업
```

## 최초 1회 수동 작업
1. `scripts/setup-server.sh` 실행
2. `~/app/.env` 작성
3. 도메인 연결 후 인증서: `sudo certbot certonly --standalone -d <도메인>`
4. 호스트 nginx 설치 후 `docker/nginx/default.conf` 를 `/etc/nginx/sites-available/terre` 로 복사, `YOUR_DOMAIN` 치환, `.env` 의 `COOKIE_SECURE=true`
5. GitLab Runner 등록 (docs/02)
6. CI/CD Variables 입력 (docs/01 §6)
7. develop 에 아무 커밋이나 푸시 → 파이프라인 확인

## 수동 롤백
```bash
cd ~/app
IMAGE_TAG=<이전 커밋 short sha> docker compose --env-file .env --profile app up -d backend screening web
```
이미지 태그는 GitLab **Deploy → Container Registry** 에서 확인.

## 로그 확인
```bash
docker compose --env-file .env logs -f backend
docker compose --env-file .env logs -f screening
docker compose --env-file .env logs -f web
```

## DB 백업
`scripts/backup-db.sh` 가 PostgreSQL 을 `~/app/backups/` 에 덤프하고 7일 지난 파일을 지운다.
```bash
crontab -e
0 4 * * * /home/ubuntu/app/scripts/backup-db.sh >> /home/ubuntu/app/backups/backup.log 2>&1
```
복원: `gunzip -c backups/terre_2026-10-20.sql.gz | docker compose --env-file .env exec -T db psql -U terre -d terre`

## 인증서 갱신 (3개월마다)
```bash
sudo certbot renew && sudo systemctl reload nginx
```
crontab 에 아래 등록:
```
0 3 1 * * certbot renew -q && systemctl reload nginx
```
