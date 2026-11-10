# 05. 배포 흐름 및 운영

## 전체 흐름
```
개발자 push(feature) → MR → develop 머지
   └→ GitLab CI: test(docker executor) → deploy-dev(shell executor, 서버에서 compose up -d --build)
develop → main MR 머지
   └→ GitLab CI: test → deploy-prod (수동 ▶)
서버: 소스를 받아 직접 빌드 → 이미지 태그 = 커밋 해시 → db / redis / backend / screening / web
Docker web은 8088을 유지한다. 포트 없는 HTTP 주소는 EC2 호스트 nginx가 80에서 받고 127.0.0.1:8088로 넘긴다 (`docker/nginx/http-proxy.conf`). HTTPS 전환은 별도 인증서 설정 뒤 `docker/nginx/default.conf`로 처리한다.
GitLab Registry(5050)는 접속 불가라 이미지를 올리지 않는다. 롤백은 서버에 남은 이전 태그로 (rollback job).
```

## 포트 없는 주소와 프록시 이해하기 (S15P31C107-161)

도메인은 건물 주소, 포트는 출입문 번호라고 생각하면 된다. HTTP 주소에 포트를 적지 않으면 브라우저는 기본 출입문인 **80번**으로 요청한다. HTTPS의 기본 포트는 **443번**이다.

현재 요청과 응답은 아래 경로로 오간다.

```text
사용자 브라우저 ⇄ EC2 호스트 Nginx :80 ⇄ Docker Web :8088
```

Nginx는 실제 EC2의 80번 포트에서 요청을 받아 기존 Web 서비스의 8088번으로 전달하는 안내원 역할을 한다. 이처럼 앞에서 요청을 받아 뒤의 서비스로 전달하는 구성을 **리버스 프록시**라고 한다. 이름만 80번으로 붙인 것이 아니라 80번과 8088번을 모두 실제로 사용한다. 응답도 Nginx를 거쳐 사용자에게 돌아간다.

따라서 `http://k15c107.p.ssafy.io`로 접속해도 뒤의 Web 서비스는 계속 8088번을 사용한다. 현재 설정은 기존 `http://k15c107.p.ssafy.io:8088` 직접 접속도 유지한다. DNS만 수정해서 8088번을 숨기는 방식은 아니다.

### 80번 하나로 여러 서비스 연결하기

같은 IP의 80번 포트를 여러 독립 프로그램이 각각 차지하는 것은 일반적으로 불가능하다. 대신 Nginx 하나가 80번을 받아 **요청한 도메인이나 경로**에 따라 여러 서비스로 나눠 보낼 수 있다. 안내원 하나가 방문 목적을 보고 서로 다른 방으로 안내하는 것과 같다.

| 요청 주소 예시 | Nginx가 전달할 내부 서비스 예시 |
|---|---|
| `http://a.example.com` | Web 서비스 8088번 |
| `http://b.example.com` | 다른 서비스 9000번 |
| `http://example.com/api/` | API 서비스 8080번 |

위 표는 구성 방법을 설명하는 예시이며 실제 배포 설정은 아니다. 도메인별 분기는 `server_name`, 경로별 분기는 `location`, 전달 대상은 `proxy_pass`로 설정한다. Backend처럼 Docker 내부에만 있는 서비스는 프록시가 접근할 수 있는 연결 경로가 필요하며, 이 예시 때문에 해당 포트를 인터넷에 공개할 필요는 없다.

실제 HTTP 프록시 설정은 [`docker/nginx/http-proxy.conf`](../docker/nginx/http-proxy.conf)를 참고한다. 현재 호스트 Nginx는 모든 경로를 `127.0.0.1:8088`로 전달하고, Web 컨테이너가 API 요청을 Backend로 전달한다.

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
2. `~/app/.env` 작성 (`WEB_PORT=8088` 유지)
3. 포트 없는 HTTP 주소: 호스트 nginx 설치 후 `docker/nginx/http-proxy.conf`를 `/etc/nginx/sites-available/terre`로 복사하고 기본 사이트를 끈 뒤 활성화한다. `sudo nginx -t` 통과 후 반드시 `sudo systemctl reload nginx`를 실행한다. 설정 파일 복사·검사는 실행 중 worker에 설정을 적용하지 않는다. 이미 실행 중이면 `enable --now`만으로 변경 설정이 반영되지 않는다.
4. HTTPS 전환: 인증서를 발급한 뒤 `docker/nginx/default.conf`를 `/etc/nginx/sites-available/terre`로 교체하고 도메인을 치환한다. HTTPS에서만 `.env`의 `COOKIE_SECURE=true`를 설정한다.
5. GitLab Runner 2개 등록 (docs/02)
6. CI/CD Variables 에 `CI_RUNNER_READY=true`
7. develop 에 머지 → 파이프라인 test → deploy-dev 확인

## 롤백
앱 이미지(backend · screening · web)만 이전 커밋 태그로 되돌린다. DB 는 건드리지 않는다 (아래 §DB 호환 범위).

1. GitLab **Build → Pipelines** → develop 의 최근 파이프라인 → `rollback` job → 변수 `ROLLBACK_TAG` 에 이전 커밋 short sha → 실행
2. job 이 하는 일 (순서대로, 앞 두 단계에서 걸리면 아무것도 바꾸지 않고 실패)
   1. 세 이미지(backend · screening · web)가 서버에 모두 있는지 확인. 이미지 ID 를 로그에 남김
   2. DB 에 적용된 flyway 최고 버전과 롤백 대상 커밋의 migration 파일 최고 버전을 비교. DB 가 앞서면 중단
   3. `compose up -d --no-build` 로 컨테이너 교체
   4. 상태 확인: web 200 + backend `/actuator/health` UP (5초 × 40회, 못 넘기면 실패)
   5. 인증 API 확인: `SMOKE_EMAIL` 계정 로그인 200 → `/api/v1/me` 200 (변수 없으면 경고 후 건너뜀, docs/02 §4)
   6. 실행 중 이미지 태그 · ID · 시각을 로그에 남김
3. `ROLLBACK_FORCE=true` 는 2-ii 를 경고로만 남기고 계속한다. DB 복원(§DB 호환 범위)을 마친 뒤에만 쓴다.
4. 수동으로 할 때 (서버에서):
```bash
cd ~/gitlab-runner/builds/*/0/s15-final/S15P31C107 2>/dev/null || cd ~/app/repo
docker images | grep s15p31c107          # 남아 있는 태그 확인 (최근 5개)
IMAGE_TAG=<이전 커밋 short sha> docker compose --env-file ~/app/.env --profile app up -d --no-build backend screening web
```

## DB 호환 범위 (앱 롤백 vs DB)
backend 는 기동할 때 flyway 로 `backend/src/main/resources/db/migration/V<n>__*.sql` 을 DB 에 적용한다. 앱을 이전 태그로 되돌려도 **DB 는 이미 새 버전**이므로, 되돌린 코드가 그 스키마에서 도는지가 기준이다.

| 상황 | 판단 | 처리 |
|---|---|---|
| 롤백 대상 코드의 최고 V 번호 = DB 의 최고 V 번호 | 호환 | rollback job 그대로 |
| DB 가 앞서지만 그 사이 migration 이 **추가만** 함 (표 · 칸 · 제약 추가, 예 V10 · V11) | 대체로 동작 | job 은 일단 막는다. 사이 migration 을 읽고 추가만이면 `ROLLBACK_FORCE=true` 로 실행 |
| 사이 migration 에 **칸 삭제 · 이름 변경 · 표 분리** 가 있음 (예 V12 `split_industry_isic` 이 `isic_*` 칸 삭제) | 비호환 | 앱만 되돌리지 않는다. DB 복원(-52 절차) 후 `ROLLBACK_FORCE=true`. 복원 시점 이후 데이터는 사라지므로 팀장과 정한다 |

- 현재 서버 DB: V12. 보관 태그 중 c7fbb25 는 V9 코드라 **비호환**(job 이 막음), 5e81a39d 이후는 V12 라 호환
- **DB 복원 절차**: ①·② 는 2026-10-28 서버에서 검증됨(§DB 백업). ③·④ 전환은 -52 에서 확정한다.
  - 하지 말 것: 덤프를 **이미 표가 있는 운영 DB(`terre`)에 그대로 주입**하는 것. `pg_dump --no-owner` 평문 덤프는 기존 표와 충돌해 SQL 오류가 나도 `psql` 종료 코드가 0 이고, 바뀐 칸·데이터·새 flyway 이력이 섞여 남는다 (리뷰에서 격리 DB 로 재현됨)
  - 순서: ① 빈 복구 DB(예 `terre_restore`)를 새로 만들어 거기에 복원 → ② 스키마 · 핵심 표 행 수 · 참조 무결성 · `flyway_schema_history` 최고 버전이 덤프 시점과 맞는지 확인 → ③ backend · screening 을 멈추고 DB 이름을 바꿔 전환(또는 `.env` 의 `POSTGRES_DB` 변경) → ④ 되돌린 코드로 기동. 복원 명령은 `psql -v ON_ERROR_STOP=1` 과 `set -o pipefail` 로 압축 해제 · SQL 오류를 전파시킨다
  - ③·④ 의 실제 전환은 -52 에서 기록한다. 그때까지 DB 비호환 롤백(위 표 3행)은 수행하지 않고 팀장과 상의한다

## 로그 확인
```bash
cd ~/app/repo   # 또는 CI 작업 폴더
docker compose --env-file ~/app/.env logs -f backend
docker compose --env-file ~/app/.env logs -f screening
docker compose --env-file ~/app/.env logs -f web
```

## 컨테이너 안전장치 (S15P31C107-130)
docker-compose.yml 에만 있는 설정. 데이터 볼륨엔 영향 없음. 머지 → develop 자동 배포 때 컨테이너 5개가 재생성되며 적용된다.

| 설정 | 값 | 이유 |
| --- | --- | --- |
| 로그 상한 (`x-logging` 앵커, 5개 공통) | json-file, 10MB × 5개 = 컨테이너당 최대 50MB | 평소엔 하루 1MB 미만이지만 부하 테스트(-126) 땐 시간당 수십 MB. 상한이 없으면 `docker logs` 파일이 디스크를 계속 먹는다 |
| backend healthcheck | `/actuator/health/readiness` 를 bash `/dev/tcp` 로 요청, 본문에 `"UP"` 이 있을 때만 통과. 15초마다, 4번 연속 실패면 unhealthy, 처음 60초는 안 센다 | JRE 이미지에 curl 이 없어 bash 로 HTTP 를 친다. 기동 작업이 끝나 요청을 받을 준비가 됐는지 검사하며 DB·Redis·screening 상태는 readiness 기본 그룹에 포함하지 않는다 (S15P31C107-154) |
| web `depends_on: backend: service_healthy` | web 은 backend 헬스체크 통과 뒤에 뜬다 | 전에는 backend 가 켜지기만 하면 web 이 떠서 배포 직후 JVM 기동 중 짧은 502 가 날 수 있었다 |
| mem_limit | backend 2g · db 2g · screening 1g · redis 512m · web 256m | 컨테이너별 메모리 사용을 제한해 호스트 메모리 고갈 위험을 줄인다. 상한을 넘어 컨테이너가 종료되면 restart: unless-stopped 정책이 적용된다. DB·Redis 등 의존 서비스가 중단·재시작되는 동안 API 에 영향이 있을 수 있다. 실측(backend 450~935MB, db 180MB, screening 45MB, redis 20MB, web 12MB)의 2~10 배 여유. backend JVM 은 Dockerfile 의 `-XX:MaxRAMPercentage=60` 으로 2g 의 60%(약 1.2GB)까지만 힙으로 쓴다 |

주의: unhealthy 가 돼도 Docker 는 컨테이너를 자동 재시작하지 않는다(재시작은 프로세스가 죽었을 때만). unhealthy 는 `docker ps` 의 STATUS 에서 보이므로 확인 뒤 `docker compose ... restart backend` 로 살린다.

readiness 변경 확인 (S15P31C107-154):

- Spring Boot 4.1.1은 `management.endpoint.health.probes.enabled` 기본값이 `true`여서 별도 활성화 설정 없이 readiness 주소를 제공한다. readiness가 `UP`이 아닌 상태(`OUT_OF_SERVICE` 등)이거나 HTTP 연결이 안 되면 헬스체크는 실패한다.
- Docker의 backend 기동 판정과 배포 job의 전체 상태 확인을 구분한다. `.gitlab-ci.yml`의 배포·롤백 검사는 기존 `/actuator/health` UP과 web 200을 계속 확인하므로, 컨테이너가 healthy여도 DB 등 외부 의존성이 정상이라는 뜻은 아니다.
- 로컬 격리 검증: 같은 Boot 4.1.1 의존성의 최소 HTTP 앱에 합성 DB health `DOWN`을 주면 전체 health는 503/DOWN, readiness는 200/UP이며 compose의 bash 명령은 성공했다. 이는 운영 DB를 중단한 시험이나 실제 서비스의 부하·배포 검증을 대신하지 않는다. 배포 후 동작과 부하 중 DB 지연은 별도 QA·재측정에서 확인한다.

이전 설정의 로컬 검증 기록 (2026-10-30, Docker Desktop 29.7.2, `docker compose --env-file .env --profile app up -d --build`; 아래 헬스체크 결과는 readiness 변경 전 기록):

| 확인 | 결과 |
| --- | --- |
| `docker compose config` | 통과. mem_limit · logging · healthcheck · depends_on 조건이 5개 서비스에 펼쳐짐 |
| 기동 순서 | db · redis Healthy → backend Started → **backend Healthy(20초) → web Starting**. web 이 backend 헬스 통과를 기다림 |
| `docker inspect` | 5개 모두 `LogConfig = json-file {max-file 5, max-size 10m}`, Memory 상한 = 설정값. backend · db · redis · screening Health = healthy |
| `docker stats` | backend 450MiB / 2GiB, db 76MiB / 2GiB, screening 34MiB / 1GiB, redis 18MiB / 512MiB, web 12MiB / 256MiB |
| JVM 최대 힙 | `MaxHeapSize = 1289748480`(약 1.2GB, 2g 의 60%) |
| 헬스체크 명령 | 8080 응답 있음 → 종료코드 0, 아무도 안 듣는 포트 → 1. 기동 직후 첫 검사는 실패(JVM 기동 전), 5초 뒤 통과 |
| 외부 응답 | `/` 200, `/api/v1/me` 401(미로그인 정상). 외부 `/api/actuator/health` 는 401(nginx 가 /api/ 를 그대로 backend 에 넘기고 인증이 필요). 컨테이너 내부 `http://backend:8080/actuator/health` 는 200·UP 확인 |

배포 뒤 확인: 서버에서 `docker ps` 로 backend `(healthy)`, `docker inspect terre-service-backend-1 --format '{{.HostConfig.Memory}} {{json .HostConfig.LogConfig}}'`, 외부 `http://k15c107.p.ssafy.io/`와 `http://k15c107.p.ssafy.io:8088/` 모두 200. 이번 작업에서는 기존 외부 접속 경로를 유지하기로 했으므로 8088 UFW 규칙도 유지한다. 호스트 nginx의 loopback 프록시 자체는 8088 외부 허용 규칙을 필요로 하지 않는다.

### 호스트 프록시 계약과 적용 검증 (S15P31C107-161)

앞단 HTTP·HTTPS 설정은 Web nginx와 동일하게 요청 본문을 `502m`까지, 응답 읽기 대기를 `930s`로 설정한다. PDF 파일별 500MiB·일반 첨부 30MiB 검사는 기존 Backend가 수행한다. 502MiB는 multipart 부가 크기를 포함한 전체 요청 경계이며 모든 유형의 파일을 502MiB까지 허용한다는 뜻이 아니다. 930초는 최대 900초 동기 PDF 분석을 지원하기 위한 값이며, nginx의 읽기 제한은 응답 전체 시간이 아니라 연속된 읽기 사이의 대기 시간이다.

설정 적용 후 외부 80·8088 양쪽을 다음 기준으로 비교한다. `/`의 200만으로는 기본 `Welcome to nginx!` 페이지도 성공으로 오인하므로 적용 완료로 판정하지 않는다.

| 검사 | 양쪽 경로의 기대 결과 |
|---|---|
| `/` | HTTP 200, 서비스 HTML의 제목 `Terre`; 기본 Nginx 환영 페이지 아님 |
| `/api/v1/layers` | HTTP 200, JSON으로 파싱 가능 |
| `/api/v1/me` (쿠키 없는 익명 요청) | HTTP 401 |
| Backend·컨테이너 | Backend healthy와 전체 필수 서비스 실행 확인 |

2026-11-09 리뷰 수정 후 호스트 설정 설치 → `nginx -t` 성공 → `systemctl reload nginx` 순서로 적용했다. 외부 80·8088 각각에서 위 HTML·JSON·401을 확인했고, Backend running/healthy 및 컨테이너 6개 실행을 확인했다. 이는 실제 운영 경로 관측이며 합성 회귀 검사나 MR CI 결과와 구분한다. Docker 재배포·실제 PDF 업로드·유료 AI 호출은 이 관측에 포함하지 않았다.

합성 회귀는 Linux의 Python 3·nginx 환경에서 아래처럼 실행한다. 임시 loopback 포트에 호스트 앞단 → 저장소의 Web nginx → 합성 upstream을 구성하며 운영 API를 호출하지 않는다. 파일별 제한은 합성 upstream이 모사하므로 실제 Backend의 multipart·권한·파일 검증을 대신하지 않는다.

```bash
python3 scripts/tests/nginx_proxy_regression.py
python3 scripts/tests/nginx_proxy_regression.py --slow
```

기본 실행은 33/500MiB PDF 전달, PDF 500MiB+1·CSV 30MiB+1 거절, 전체 요청 502MiB·502MiB+1, query·쿠키·Set-Cookie·no-store 보존을 확인한다. `--slow`는 설정 시간을 줄이지 않고 실제 303초 응답의 200과 935초 지연 요청의 약 930초 504를 병렬 검사하므로 약 16분이 걸린다. CI의 `nginx-proxy-test`는 기본 경계 검사이며, 장시간 검사 결과는 별도 기록한다. `docs-check`만 통과한 CI는 프록시 기능 검증 근거가 아니다.

2026-11-09 자체 검사 결과: 기본 경계 검사 7건 통과(JUnit failures=0), 기존 Backend `UploadServiceTest` 7건 통과(failures=0, errors=0). 동일한 호스트·Web 프록시 설정으로 실제 지연을 준 `--slow` 검사에서 303초 요청은 **303.004초에 200**, 935초 무응답 요청은 **930.101초에 504**로 종료됐다. 합성 upstream의 파일별 제한 모사와 기존 Backend 단위 검사를 각각 수행한 결과이며, 실제 Backend까지 연결한 500MiB multipart 통합 검사나 회사 PDF·유료 AI 검증 결과로 확대하지 않는다. HTTP 앞단은 실제 체인을 실행했고 HTTPS 예시는 제한 설정값만 검사했으며 TLS 연결 시험은 포함하지 않았다. 새 MR head의 필수 CI 판정은 이 자체 검사와 별도로 확인해야 한다.

## DB 백업 (S15P31C107-124)
`scripts/backup-db.sh` 가 실행 중인 db 컨테이너(`terre-service-db-1`)에서 `pg_dump --no-owner | gzip` 으로 `~/app/backups/<DB>_<날짜>.sql.gz` 를 만들고 7일 지난 파일을 지운다. 쓰는 중에는 실행마다 다른 임시 파일(`.partial.XXXXXX`)에 받았다가 끝나면 이름을 바꾸므로 중간에 끊긴 파일이 백업으로 남지 않고, `flock` 으로 한 번에 하나만 실행되므로 cron 과 수동 실행이 겹쳐도 같은 파일을 두 번 쓰지 않는다(겹치면 두 번째는 "이미 실행 중" 으로 종료 코드 1). 서버의 `~/app/scripts/backup-db.sh` 는 저장소 파일을 복사한 것이라 바꾸면 다시 복사한다.

매일 KST 04:00 자동 실행 (서버 시간대가 UTC 라 cron 에는 `0 19` 로 적는다. 서버 `ubuntu` 사용자 crontab, 한 번만 등록. 2026-10-28 등록 완료):
```bash
LINE='0 19 * * * /home/ubuntu/app/scripts/backup-db.sh >> /home/ubuntu/app/backups/backup.log 2>&1'
crontab -l 2>/dev/null | grep -Fqx "$LINE" || { crontab -l 2>/dev/null; echo "$LINE"; } | crontab -
crontab -l                      # 등록 확인. 기존 줄 순서는 그대로, 이 줄이 없을 때만 끝에 추가
tail -3 ~/app/backups/backup.log   # 다음 날 "backup ok" 확인
```

복원은 운영 DB 에 덤프를 바로 주입하지 않는다. 빈 복구 DB 에 복원 → 검증 → 전환(§DB 호환 범위 ①~④) 순서다. ①·② 의 실제 명령:
```bash
cd ~/app && U=$(grep ^POSTGRES_USER= .env | cut -d= -f2) && F=$(ls -t backups/*.sql.gz | head -1)
docker exec terre-service-db-1 psql -U "$U" -d postgres -v ON_ERROR_STOP=1 -c "create database terre_restore"
set -o pipefail; gunzip -c "$F" | docker exec -i terre-service-db-1 psql -U "$U" -d terre_restore -v ON_ERROR_STOP=1 -q
docker exec terre-service-db-1 psql -U "$U" -d terre_restore -tAc \
  "select (select max(version::int) from flyway_schema_history where success), (select count(*) from protected_area), (select count(*) from admin_region), (select count(*) from member)"
# 위 결과가 운영 DB 의 같은 질의와 같으면 ③ 전환(-52). 시험만 했으면: drop database terre_restore
```

검증 기록 (2026-10-28): 수동 1회 백업 `terre_2026-10-28.sql.gz` 62MB → `terre_restore_test` 에 복원 → flyway 14 · protected_area 19,986 · admin_region 3,830 · member 2 로 운영 DB 와 동일 → 시험 DB 삭제. 운영 DB 는 건드리지 않았다. 그 전(10/22~10/27)에는 cron 이 등록돼 있지 않아 백업 파일이 없었다.

## 배포 검증 기록 (2026-10-23, S15P31C107-72)

| # | 종류 | 방법 | 결과 |
|---|---|---|---|
| 1 | 환경 준비 | 배포 Runner 의 터미널 없는 로그인 셸 종료 코드 | exit 0 (`.bash_logout` 가드 적용 후) |
| 2 | 테스트 단계 | MR 파이프라인 (Draft MR !53) | backend · frontend · screening 3개 success, ec2-docker |
| 3 | 재배포 | develop deploy-dev 재실행 (job 704993, 7ba73857) | success, "web 200, backend UP" |
| 4 | 동시 배포 방지 | deploy-dev 실행 1초 뒤 rollback 실행 (job 705047 / 704299) | rollback 이 `waiting_for_resource` 로 대기 후 실행. resource_group 정상 |
| 5 | 롤백 | rollback ROLLBACK_TAG=c7fbb25 (job 704920) | **실패** → 원인: 이 GitLab 은 job 에 `CI_REGISTRY_IMAGE` 를 주지 않아 이미지 이름이 깨짐. compose config 로 읽도록 수정 (이 MR). 수정판 사전 검사는 서버에서 수동 확인(아래 표), CI 재검증은 머지 후 |
| 6 | 없는 태그 롤백 | ROLLBACK_TAG=deadbee1 (job 704570) | 실패 메시지 "태그 이미지가 없다", 서버 변경 없음 |
| 7 | 최신 복귀 | deploy-dev 재실행 (job 705024) | success, 7ba73857 |
| 8 | 배포 Runner 보호 | 보호 안 된 MR 에 `deploy` 태그 job (Draft MR !53, pipeline 238320) | 어떤 Runner 도 받지 않아 pending. 테스트 job 은 docker Runner 가 정상 실행 |

재배포는 캐시 덕에 약 15초, 첫 빌드는 약 2분 30초. 롤백 job 은 이미지가 있으면 빌드 없이 수십 초.

수정판 rollback 사전 검사(이미지 3개 · DB 호환) 서버 수동 실행 결과 (2026-10-23 14시경 KST, 서버 DB V12, 실행 중 7775adbd):

| ROLLBACK_TAG | 이미지 3개 | DB 호환 | 결과 |
|---|---|---|---|
| deadbee1 (없는 태그) | 없음 | - | 중단 (rc=1), 컨테이너 유지 |
| c7fbb25 (V9 코드) | 있음 3d84d079c260 · eeaf7ab18425 · f43436cd5f21 | DB V12 > 코드 V9 | 중단 (rc=1), 컨테이너 유지 |
| 1292ce5b (V12 코드) | 있음 d3e113e9c0e9 · 1d0f26480cfc · 82c0afc95c19 | 같음 | 통과 (rc=0) |

### 머지 후 CI 재검증 (예정, 담당 박한수)
이 MR 이 develop 에 들어간 뒤 develop 파이프라인의 rollback job 으로 아래를 돌리고 결과를 채운다. Jira -72 는 그때까지 진행 중.

| # | 실행 | 대상 커밋 | 기대 | 파이프라인 / job | 실행 시각 | 이미지 태그 · ID | health / API |
|---|---|---|---|---|---|---|---|
| R1 | rollback ROLLBACK_TAG=<직전 develop 커밋> | V12 태그 | success | | | | |
| R2 | rollback ROLLBACK_TAG=deadbee1 | 없는 태그 | failed, 변경 전 중단, 컨테이너 유지 | | | | |
| R3 | rollback ROLLBACK_TAG=c7fbb25 | V9 태그 | failed, DB 호환에서 중단, 컨테이너 유지 | | | | |
| R4 | deploy-dev 재실행 | develop 최신 | success, 최신 복귀 | | | | |

## 인증서 갱신 (3개월마다)
```bash
sudo certbot renew && sudo systemctl reload nginx
```
crontab 에 아래 등록:
```
0 3 1 * * certbot renew -q && systemctl reload nginx
```
