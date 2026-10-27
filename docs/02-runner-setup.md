# 02. GitLab Runner 설정

SSAFY GitLab(lab.ssafy.com)에는 공용 Runner 가 없어서 **팀 EC2 에 Runner 를 직접 설치**한다.
Runner 는 2개다. 테스트는 언어별 컨테이너 안에서 돌리고(docker executor), 배포는 서버에서 compose 를 직접 실행한다(shell executor).

| Runner | executor | 태그 | 하는 job | 실행 계정 |
|---|---|---|---|---|
| ec2-docker | docker | `docker` (untagged 허용) | backend-test · frontend-test · screening-test · backend-integration-test · scripts-test | 컨테이너 (통합 테스트는 job 안에 PostGIS·Redis 서비스 컨테이너를 함께 띄움) |
| ec2-shell-deploy | shell | `deploy` | deploy-dev · deploy-prod · rollback | ubuntu (docker 그룹, `~/app/.env` 접근). **Protected** (보호 브랜치 develop · main 의 job 만 실행. 아무 MR 이 `deploy` 태그 job 을 넣어도 서버에서 돌지 않음) |

GitLab Container Registry(lab.ssafy.com:5050)는 개인 PC · EC2 어디서도 접속되지 않는다. 그래서 build 단계가 없고, 배포 job 이 서버에서 `docker compose up -d --build` 로 이미지를 만든다 (docs/05).

## 1. EC2 기본 세팅
```bash
# 로컬에서
ssh -i K15C107T.pem ubuntu@k15c107.p.ssafy.io 'bash -s' < scripts/setup-server.sh
```
Docker 설치, UFW 에 80 · 443 · 8088 추가, `~/app` 디렉토리 생성. 이어서 `~/app/.env` 를 만든다 (docs/07 §6).

## 2. Runner 토큰 발급 (2개)
GitLab 프로젝트 → **Settings → CI/CD → Runners → New project runner**
- 테스트용: Tags `docker`, "Run untagged jobs" **체크**
- 배포용: Tags `deploy`, "Run untagged jobs" **해제**, 등록 후 Runners → 편집 → **Protected** 체크 (또는 API `access_level=ref_protected`)
생성 후 나오는 `glrt-...` 토큰을 각각 복사한다.

## 3. Runner 설치 · 등록
```bash
scp -i K15C107T.pem scripts/install-runner.sh ubuntu@k15c107.p.ssafy.io:~/
ssh -i K15C107T.pem ubuntu@k15c107.p.ssafy.io 'bash ~/install-runner.sh glrt-<docker> glrt-<shell>'
```
GitLab Runners 화면에 둘 다 초록불이면 완료. 서비스는 `ubuntu` 계정으로 돈다 (`/etc/gitlab-runner/config.toml`, 작업 폴더 `/home/ubuntu/gitlab-runner`).

## 4. CI 변수 · 설정
**Settings → CI/CD → Variables**

| Key | 값 | 비고 |
|---|---|---|
| `CI_RUNNER_READY` | `true` | 이 변수가 없으면 파이프라인이 생성되지 않는다 (.gitlab-ci.yml 의 게이트) |
| `SMOKE_EMAIL` | 확인용 계정 이메일 | **Protected**. 배포·롤백 job 이 끝에 이 계정으로 로그인(200) → `/api/v1/me`(200) 를 확인한다. 없으면 경고만 남기고 건너뜀 |
| `SMOKE_PASSWORD` | 확인용 계정 비밀번호 | **Protected · Masked**. 8자 이상 영숫자. 채팅·문서에 적지 않는다 |

확인용 계정은 개발 서버에서 한 번 가입시켜 만든다 (비밀번호는 만든 사람만 알고 바로 변수에 넣는다):
```bash
curl -s -o /dev/null -w '%{http_code}
' -H 'Content-Type: application/json'   -d '{"email":"ci-smoke@terre.local","password":"<비밀번호>","name":"CI Smoke","orgName":"CI","agreedTerms":true}'   http://localhost:8088/api/v1/auth/signup      # 201 이면 완료 (서버 안에서 실행)
```

서버 접속용 SSH 키 변수는 필요 없다. 배포 job 이 서버 안에서 돌기 때문이다. 배포·롤백 job 은 `resource_group: server` 로 묶여 서버에서 한 번에 하나만 돈다.
**Settings → Merge requests → "Pipelines must succeed"** 는 팀장과 정해서 켠다.

## 4-1. 통합 테스트 job (S15P31C107-119)
실제 DB 가 필요한 테스트는 job 안에 격리된 서비스 컨테이너를 띄워 돈다. 운영 DB · 회사 원본 · 인증정보는 쓰지 않고, 비밀번호는 CI 전용 임시값이다.

| job | 서비스 | 명령 | 실행 조건 | 성공 기준 |
|---|---|---|---|---|
| backend-integration-test | postgis/postgis:17-3.5 (DB `terre_tiles_test`) · redis:7-alpine | `./gradlew integrationTest` (`@Tag("integration")`) | backend/** 변경 | 실제 실행(전체 − skip) > 0, 실패 · 오류 0, skip 은 testcase 단위로 확인해 `ScreeningHealthIndicatorIntegrationTest.설정한_실제_FastAPI로_연결한다` 1건(`SCREENING_INTEGRATION_URL` 없을 때)만 허용. 그 밖의 skip 은 필수 DB 테스트 미실행으로 보고 실패 |
| scripts-test | postgis/postgis:17-3.5 (DB `terre_load_test`) | `pytest scripts/tests` (`DATA_LOAD_TEST_DSN` 지정) | scripts/** · migration 변경 | 실행 수 > 0, 실패 · 오류 · **skip 0** (DSN 이 없으면 DB 테스트가 skip 되므로 skip 을 성공으로 치지 않음) |

- 테스트 DB 이름 `terre_tiles_test` 는 DemTile · MapTile · RegionApi 테스트가 요구하는 고정값이다.
- 두 job 은 test 스테이지라 하나라도 실패하면 deploy 스테이지(deploy-dev · deploy-prod)로 넘어가지 않는다.
- **CI 에서 돌지 않는 것**: screening 실제 FastAPI 연결 테스트(`ScreeningHealthIndicatorIntegrationTest` 의 `SCREENING_INTEGRATION_URL` 조건). CI 는 screening 이미지를 받을 레지스트리가 없어 서비스로 띄울 수 없다. 로컬에서 docs/07 대로 screening 을 띄우고 `SCREENING_INTEGRATION_URL=http://localhost:8000` 을 주면 돈다. DB 검증이 통과했다고 이 확인을 대신하지 않는다.
- 검증 기록 (2026-10-26, MR !71 파이프라인 242238, 커밋 d3446af):

| job | 결과 | 실행 / 실패 / 오류 / skip | 소요 |
|---|---|---|---|
| backend-integration-test (job 718192) | success | 96 / 0 / 0 / 1 (skip 1 = screening 실제 연결 테스트, 조건 변수 없음) | 3분 29초 |
| scripts-test (job 718193) | success | 182 / 0 / 0 / 0 | 59초 |
| backend-test · frontend-test · screening-test | success | 기존 검증 유지 | |

  1차 파이프라인(242187)에서 scripts-test 가 `libexpat.so.1` 없음으로 실패 → slim 이미지에 설치 추가 후 통과. 로컬(JDK 17 + 격리 컨테이너)에서도 backend 통합 테스트 96/0/0/1 동일.

- 로컬에서 같은 조건으로 돌리기:
```bash
docker run -d --name it-pg -e POSTGRES_DB=terre_tiles_test -e POSTGRES_USER=terre_test -e POSTGRES_PASSWORD=<임시값> -p 127.0.0.1:5499:5432 postgis/postgis:17-3.5
docker run -d --name it-redis -p 127.0.0.1:6399:6379 redis:7-alpine
docker exec it-pg psql -U terre_test -d terre_tiles_test -c "CREATE DATABASE terre_load_test"
# backend: SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5499/terre_tiles_test SPRING_DATASOURCE_USERNAME=terre_test SPRING_DATASOURCE_PASSWORD=<임시값> REDIS_HOST=localhost REDIS_PORT=6399 ./gradlew integrationTest
# scripts: DATA_LOAD_TEST_DSN=postgresql://terre_test:<임시값>@localhost:5499/terre_load_test python -m pytest scripts/tests -rs
docker rm -f it-pg it-redis
```

## 5. 동작 확인
develop 에 머지(또는 푸시)하면 **Build → Pipelines** 에서 test → deploy-dev 순으로 돈다.
deploy-dev 로그에 "정상: web 200, backend UP" 이 찍히면 성공. 화면은 http://k15c107.p.ssafy.io:8088.

## 6. 자주 나는 문제
| 증상 | 원인 / 해결 |
|---|---|
| job 이 pending 에서 안 움직임 | Runner 서비스가 죽어 있음. `sudo systemctl status gitlab-runner`, `sudo journalctl -u gitlab-runner -n 20`. 작업 폴더 `/home/ubuntu/gitlab-runner` 가 없으면 `chdir … no such file` 로 바로 죽는다 → `mkdir -p` 후 `sudo systemctl restart gitlab-runner` |
| deploy job 이 **Preparing environment: exit status 1** 로 1초 만에 실패 | ubuntu 의 `~/.bash_logout` 이 `clear_console` 을 호출하는데 터미널 없는 Runner 셸에서 실패한다. `setup-server.sh` 가 `[ -t 0 ]` 가드를 넣은 파일로 바꿔 둔다. 이미 세팅한 서버는 그 블록만 복사해 `~/.bash_logout` 을 고친 뒤 job 재시도 (10/23 job 704569 → 704755 로 확인) |
| deploy job 에서 `permission denied` (docker) | Runner 가 ubuntu 가 아닌 계정으로 돎. `sudo gitlab-runner install --user ubuntu ...` 다시 |
| `.env 가 없다` | `~/app/.env` 누락. docs/07 §6 대로 작성 |
| 빌드가 Killed | 메모리 부족. `free -h` 확인, 스왑 추가 (`fallocate -l 4G /swapfile ...`) |
| 배포 후 상태 확인 실패 | `docker compose --env-file ~/app/.env --profile app logs --tail=100 backend` 로 원인 확인 후 rollback job |
