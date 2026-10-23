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

## 배포 검증 기록 (2026-10-23, S15P31C107-72)

| # | 종류 | 방법 | 결과 |
|---|---|---|---|
| 1 | 환경 준비 | 배포 Runner 의 터미널 없는 로그인 셸 종료 코드 | exit 0 (`.bash_logout` 가드 적용 후) |
| 2 | 테스트 단계 | MR 파이프라인 (Draft MR !53) | backend · frontend · screening 3개 success, ec2-docker |
| 3 | 재배포 | develop deploy-dev 재실행 (job 704993, 7ba73857) | success, "web 200, backend UP" |
| 4 | 동시 배포 방지 | deploy-dev 실행 1초 뒤 rollback 실행 (job 705047 / 704299) | rollback 이 `waiting_for_resource` 로 대기 후 실행. resource_group 정상 |
| 5 | 롤백 | rollback ROLLBACK_TAG=c7fbb25 (job 704920) | **실패** → 원인: 이 GitLab 은 job 에 `CI_REGISTRY_IMAGE` 를 주지 않아 이미지 이름이 깨짐. compose config 로 읽도록 수정 (이 MR). 머지 후 재검증 |
| 6 | 없는 태그 롤백 | ROLLBACK_TAG=deadbee1 (job 704570) | 실패 메시지 "태그 이미지가 없다", 서버 변경 없음 |
| 7 | 최신 복귀 | deploy-dev 재실행 (job 705024) | success, 7ba73857 |
| 8 | 배포 Runner 보호 | 보호 안 된 MR 에 `deploy` 태그 job (Draft MR !53, pipeline 238320) | 어떤 Runner 도 받지 않아 pending. 테스트 job 은 docker Runner 가 정상 실행 |

재배포는 캐시 덕에 약 15초, 첫 빌드는 약 2분 30초. 롤백 job 은 이미지가 있으면 빌드 없이 수십 초.

## 인증서 갱신 (3개월마다)
```bash
sudo certbot renew && sudo systemctl reload nginx
```
crontab 에 아래 등록:
```
0 3 1 * * certbot renew -q && systemctl reload nginx
```
