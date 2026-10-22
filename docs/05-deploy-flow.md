# 05. 배포 흐름 및 운영

## 전체 흐름
```
개발자 push(feature) → MR → develop 머지
   └→ GitLab CI: test(docker executor) → deploy-dev(shell executor, 서버에서 compose up -d --build)
develop → main MR 머지
   └→ GitLab CI: test → deploy-prod (수동 ▶)
서버: 소스를 받아 직접 빌드 → 이미지 태그 = 커밋 해시 → db / redis / backend / screening / web
바깥에 열리는 건 web(8088) 하나. HTTPS 는 호스트 nginx 를 앞에 둠 (docker/nginx/default.conf 예시, -51 결정 후)
GitLab Registry(5050)는 접속 불가라 이미지를 올리지 않는다. 롤백은 서버에 남은 이전 태그로 (rollback job).
```

## EC2 디렉토리 구조
```
/home/ubuntu/app/
├── .env                    ← 수동 관리 (.env.example 참고, COOKIE_SECURE·WEB_PORT·TILES_DIR 포함, 600)
├── repo/                   ← 최초 기동용 develop 클론 (CI 는 /home/ubuntu/gitlab-runner/builds/… 에서 띄움)
├── scripts/backup-db.sh
├── data/tiles/dem/         ← 고도 타일 (개발 PC 에서 복사, 선택)
└── backups/                ← DB 백업
```

## 최초 1회 수동 작업
1. `scripts/setup-server.sh` 실행
2. `~/app/.env` 작성
3. 도메인 연결 후 인증서: `sudo certbot certonly --standalone -d <도메인>`
4. 호스트 nginx 설치 후 `docker/nginx/default.conf` 를 `/etc/nginx/sites-available/terre` 로 복사, `YOUR_DOMAIN` 치환, `.env` 의 `COOKIE_SECURE=true`
5. GitLab Runner 2개 등록 (docs/02)
6. CI/CD Variables 에 `CI_RUNNER_READY=true`
7. develop 에 머지 → 파이프라인 test → deploy-dev 확인

## 롤백
1. GitLab **Build → Pipelines** → develop 의 최근 파이프라인 → `rollback` job → 변수 `ROLLBACK_TAG` 에 이전 커밋 short sha → 실행
2. 수동으로 할 때 (서버에서):
```bash
cd ~/gitlab-runner/builds/*/0/s15-final/S15P31C107 2>/dev/null || cd ~/app/repo
docker images | grep s15p31c107          # 남아 있는 태그 확인 (최근 5개)
IMAGE_TAG=<이전 커밋 short sha> docker compose --env-file ~/app/.env --profile app up -d --no-build backend screening web
```

## 로그 확인
```bash
cd ~/app/repo   # 또는 CI 작업 폴더
docker compose --env-file ~/app/.env logs -f backend
docker compose --env-file ~/app/.env logs -f screening
docker compose --env-file ~/app/.env logs -f web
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
