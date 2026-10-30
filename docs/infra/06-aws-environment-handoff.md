# [INFRA] 설계 기반 AWS 환경 구축 — 확인·구축 절차·인계

- Jira: **S15P31C107-77** / 작성: **김주형(인프라 설계)**
- 확인일: **2026-10-30 09:40~09:41 KST**. 이후 확인은 해당 절에 별도 표시한다.
- 설계 기준: [53번 최종 설계](04-final-infra-design-cost.md), [MR !85](https://lab.ssafy.com/s15-final/S15P31C107/-/merge_requests/85), 병합 커밋 `254710b77451acefef98ba9c5dae54b9fcf31096`.
- 저장소 검토 기준: `852171ecd1fb737c690e31d996df65b7c5c85d8b`.
- 실행 환경 기준: Web·Backend·Screening 이미지와 배포 작업 폴더의 커밋 **`fb9b501392ae0751c99d16fa0b3f64019efedd0e`**. 검토 기준과 실행 버전은 구분한다. 두 버전의 Compose·최초 설정·백업 스크립트 지문은 일치한다.
- 상태: **환경 대조·기본 실행 확인 및 재현·인계 절차 정리 완료, 리뷰 전**. 담당자 수신·승인이나 Jira 완료를 선언하지 않는다.

## 1. 이번에 수행한 범위

기존 지급 서버 1대와 이미 구성된 자원을 활용했다. 서버를 새로 생성하거나 운영 DB를 교체하지 않았다. 53번의 서비스 배치·포트·저장 기준을 실행 환경과 대조하고, 부족했던 최신 확인 근거와 재현·인계 절차를 이 문서에 보완했다. **운영 설정의 불일치가 발견되지 않아 서버 설정 변경은 수행하지 않았다.**

| 구분 | 근거·이번 처리 |
|---|---|
| 기존 구축 재사용 | Docker·Compose·Runner, 5개 서비스, 영속 볼륨, SSH·UFW, DB 백업 자동 실행 |
| 이번 직접 확인 | 컨테이너 상태, 포트·마운트, 실행 사용자 접근, 환경파일·백업 대상 일치, 백업 스크립트 지문·구문, 자동 백업 파일·압축 무결성, 기본 HTTP 응답 |
| 기존 검증 재사용 | [129번 자료 반입·공급·검증](../server-data-load-129.md), [124번 DB 백업·격리 복원 기록](../05-deploy-flow.md#db-백업-s15p31c107-124) |
| 이번 산출물 | 현재 환경표, 구축·기동·백업 설치 절차, -80과 회사 자료 공급 방식의 대조, 후속 담당별 인계 사항 |

129번은 재오픈하지 않으며 77번 완료를 새 선행 조건으로 추가하지 않는다. 77→129는 환경 참조 관계다. 04·05번 인프라 문서의 10/29 오전 기록은 당시 스냅샷이며, 이후 적재 결과는 129번 기록과 이번 확인을 따른다. 이전 문서의 미적재 상태를 근거로 재적재하지 않는다.

## 2. 설계와 대조한 실제 환경

### 2-1. 실행·네트워크

| 항목 | 직접 확인 결과 |
|---|---|
| OS·실행 도구 | Ubuntu 24.04.5 LTS, Docker 29.9.2, Compose v5.6.1. Docker·GitLab Runner 서비스 active |
| 자원 참고 | 메모리 15,783MiB, 확인 시 available 12,248MiB. 루트 디스크 309GiB 중 11% 사용·277GiB 가용. 성능 시험 결과는 아님 |
| Compose 프로젝트 | `terre-service`. Web·Backend·Screening·DB·Redis 5개 running |
| 상태 확인 | DB·Redis·Screening healthy. Backend는 내부 health HTTP 200·`UP`. Web·Backend에는 Docker health 상태가 없으므로 running만으로 정상 판정하지 않음 |
| 앱 외부 진입 | Web 호스트 `8088` → 컨테이너 `80`. 외부·호스트 내 Web 요청 HTTP 200 |
| 내부 통신 | Backend `8080`, Screening `8000` 호스트 포트 미게시. Screening에서 Backend health에 접근 가능 |
| DB·Redis 관리 포트 | DB `127.0.0.1:5440` → `5432`, Redis `127.0.0.1:6379` → `6379`. 외부 주소에 게시하지 않음 |
| SSH | 22번, 공개키 인증 yes, 비밀번호 인증 no. 기존 접속 유지 |
| UFW | active, 기본 incoming deny. 22·80·443·8088 기존 허용 유지(IPv4·IPv6) |
| HTTPS | 80·443 실제 리스너 없음. 현재 HTTP·`COOKIE_SECURE=false`. 인증서 설치·HTTPS 전환은 이번 확인으로 완료 처리하지 않음 |
| 배포 방식 | 기존 테스트 Docker Runner·배포 Shell Runner 사용. 서버 직접 빌드, develop 배포와 수동 운영 배포·롤백 흐름 유지. CI·Runner 설정은 변경하지 않음 |

앱 진입점과 관리용 SSH를 구분한다. UFW 허용 규칙만으로 Docker 게시 포트의 모든 접근 통제를 보장하지 않으며 [기존 UFW 주의사항](05-data-load-redeploy-readiness.md#8-지급-서버-주의사항-재확인)을 유지한다. 클라우드 방화벽 콘솔의 실제 설정은 이번 SSH 확인 범위에 포함하지 않았다.

### 2-2. 저장·접근

| 대상 | 실제 연결·환경 | 이번 확인 |
|---|---|---|
| DB | `terre-service_dbdata` → `/var/lib/postgresql/data` | 기존 볼륨 유지. Flyway 최고 성공 버전 17 |
| Redis | `terre-service_redisdata` → `/data` | 기존 볼륨·AOF 설정 유지 |
| 공유 파일 | `terre-service_files` → Backend·Screening `/data` | 두 서비스 `UPLOAD_DIR=/data/uploads` 일치. Backend UID 10001에서 uploads·exports 쓰기 권한, Screening UID 10001에서 uploads 읽기·쓰기 권한 확인. 실제 파일 생성·교차 읽기는 후속 업무 |
| 생성 파일 | 공유 볼륨 `/data/exports` | 디렉토리 존재·쓰기 권한 확인. 실제 PDF·Excel 생성 성공 판정은 별도 QA |
| DEM | 호스트 `/home/ubuntu/app/data/tiles` → Backend `/tiles:ro`, `DEM_DIR=/tiles/dem` | 읽기 전용 마운트·manifest·표본 PNG 읽기 확인. 표본 HTTP 200·`X-Terre-DEM: data` |
| 환경파일 | `/home/ubuntu/app/.env` | ubuntu 소유·600. 비밀값은 출력·기록하지 않음. 백업이 읽는 DB명·사용자와 실행 DB 설정 일치 |
| 회사 기준 자료 | 운영 DB에 적용, 변경 시 승인된 원본만 임시 컨테이너에 읽기 전용 공급 | 운영 Backend에 회사 자료 상시 마운트·명시적 COMPANY_DIR 없음. 129번의 공급 방식과 구분하며 결함으로 단정하지 않음 |

DB의 생물종 62,604·해안선 1,720·지역 고도 3,830·업종 1,205행을 **집계만** 확인했다. 원본·개별 업무 행을 읽지 않았으며 이번에 적재하지 않았다. 전체 자료 보존·파일 지문 검사는 129번 기존 근거를 재사용한다.

`/home`은 root 소유 755, ubuntu 홈은 750, `.ssh`는 700, `authorized_keys`는 600이었다. 시스템·홈·SSH 권한과 공개키, UFW 규칙을 변경하지 않았다. 운영 환경파일·키·회사 원본은 Git·이미지·로그에 넣지 않는다.

## 3. 재현 가능한 구축·기동 절차

### 3-1. 기존 서버에서 이어갈 때

현재 서버에는 최초 설치·Runner 등록이 끝나 있다. `setup-server.sh`의 전체 패키지 업그레이드·셸 파일 덮어쓰기나 `install-runner.sh`의 서비스 재등록을 반복하지 않는다. 아래 조회와 4절 백업 경로 확인으로 기존 환경을 사용하고, 불일치가 생긴 항목만 담당자와 보완한다.

```bash
# 기존 서버의 읽기 전용 확인. 원본·비밀값·전체 inspect/config 출력을 남기지 않는다.
docker --version
docker compose version
systemctl is-active docker gitlab-runner
sudo ufw status verbose
docker ps --filter label=com.docker.compose.project=terre-service --format '{{.Names}} {{.Status}}'
docker volume ls --filter label=com.docker.compose.project=terre-service --format '{{.Name}}'
stat -c '%a %U' /home/ubuntu/app/.env /home/ubuntu/.ssh /home/ubuntu/.ssh/authorized_keys
```

DB 컨테이너는 최초 생성 위치가 `/home/ubuntu/app/repo`, 이후 앱은 Runner 작업 폴더에서 실행된 이력이 있다. **프로젝트 이름·영속 볼륨·타일 절대 경로가 같으므로 작업 폴더 차이만으로 DB를 다시 생성하지 않는다.** Runner의 가변 작업 폴더를 백업 스크립트의 설치 위치로 사용하지 않는다.

### 3-2. 새 서버 또는 초기화 이후 재구성이 필요한 때

다음은 **향후 재구성 절차**이며 이번 서버에서 실행하지 않았다. 소프트웨어 설치·설정 단계는 기존 [최초 설정 스크립트](../../scripts/setup-server.sh), [Runner 절차](../02-runner-setup.md), [배포 절차](../05-deploy-flow.md)를 재사용한다. 새 AWS 자원 구매는 이번 작업의 선행 조건이 아니다.

1. 지급받은 Ubuntu 서버의 승인된 SSH 접속을 먼저 확보한다. 클라우드 허용 포트와 실제 서비스 진입점을 확인하고 SSH 22를 유지한다. `/home`·시스템 디렉토리 권한을 임의 변경하지 않는다.
2. Docker·Compose가 없는 새 서버에만 최초 설치 단계를 적용한다. UFW를 활성화하고 22·선택한 Web 포트를 허용한다. HTTP 8088 구성을 유지하는 경우 HTTPS용 호스트 Nginx·인증서 단계는 분리한다. `setup-server.sh` 전체 실행에는 패키지 업그레이드·Nginx 설치 등이 포함됨을 확인한다.
3. ubuntu 계정의 `/home/ubuntu/app` 아래에 `repo`, `scripts`, `data/tiles`, `backups`를 준비한다. 접근이 허용된 팀 저장소를 `repo`에 받고 배포 담당자가 선택한 커밋으로 맞춘다. 토큰을 clone URL·명령 기록·문서에 넣지 않는다.
4. `.env.example`의 **항목명**을 기준으로 서버 전용 `/home/ubuntu/app/.env`를 승인된 방식으로 작성하고 파일 권한을 600으로 둔다. 비밀값·원본을 복사해 문서에 붙이지 않는다. 백업이 shell로 읽으므로 shell에서도 읽을 수 있는 대입 형식을 사용한다.
5. 다음 고정 설정과 4절 백업 설치를 맞춘다. 원본 데이터 공급과 실제 복원은 담당자 절차로 수행한다.

| 설정 | 재현 기준 |
|---|---|
| Compose 이름·볼륨 | `terre-service`, `dbdata`·`redisdata`·`files` 유지. `down -v`나 volume prune으로 기존 자료를 지우지 않음 |
| 실행 환경파일 | 항상 `/home/ubuntu/app/.env`를 `--env-file`로 지정. 배포 폴더의 별도 환경파일에 의존하지 않음 |
| 저장 경로 | 서버 `TILES_DIR=/home/ubuntu/app/data/tiles`를 절대 경로로 지정. Backend `/tiles:ro`, 두 서비스 공유 `/data` 유지 |
| DB·인증 | POSTGRES_DB·POSTGRES_USER·POSTGRES_PASSWORD·JWT_SECRET·관리 계정 등 필요한 값을 담당자가 공급. 복원 환경에서는 DB·JWT와 파일의 연속성도 고려 |
| Web·분석 | 현재 기준 WEB_PORT=8088, HTTP에서는 COOKIE_SECURE=false, LLM_PROVIDER=rules. 유료 API·추가 AWS 계정을 필수로 추가하지 않음 |
| 이미지·기동 | 선택한 소스에서 직접 빌드하고 태그를 해당 커밋으로 설정. Registry push/pull 성공을 초기 기동 조건으로 두지 않음 |

배포 담당자가 선택한 소스 커밋에서만 아래 초기 기동 명령을 사용한다. 운영 서버에 재배포가 필요하면 기존 CI를 우선 사용하고 시연 일정과 조율한다.

```bash
# 향후 초기 기동용. 이번 확인에서는 실행하지 않았다.
set -euo pipefail
cd /home/ubuntu/app/repo
test -f /home/ubuntu/app/.env
export IMAGE_TAG="$(git rev-parse --short=8 HEAD)"
docker compose --env-file /home/ubuntu/app/.env --profile app config --quiet
docker compose --env-file /home/ubuntu/app/.env --profile app up -d --build
```

`config --quiet`로 설정 유효성만 확인한다. 일반 `config`·컨테이너 환경 전체 출력에는 비밀값이 포함될 수 있다. UID 10001을 사용하는 앱이 공유 볼륨을 사용할 수 있는지 확인하되 홈·시스템·Docker 저장소 전체에 재귀 권한 변경을 적용하지 않는다.

CI 인계 시 기존 [Runner 2개와 보호 설정](../02-runner-setup.md)을 재사용한다. Runner를 새로 구성하는 경우만 담당자가 토큰을 공급·등록하고 프로젝트 측 준비 변수와 보호 설정을 확인한다. 기존 필수 CI·리뷰·병합 조건을 낮추지 않으며 MR 요청·승인·실제 병합을 구분한다.

### 3-3. 기본 기동·경로 확인

Web `8088/actuator/health`는 SPA HTML을 반환할 수 있어 Backend health로 판정하면 안 된다. 기존 CI와 같이 내부 `backend:8080/actuator/health`의 JSON 상태를 확인한다. 새 기동 직후에는 준비 시간을 두고 성공 여부를 판단한다.

```bash
# 읽기 전용. 2026-10-30 이 절의 명령을 실행한 결과는 6절에 기록한다.
set -euo pipefail
test "$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' http://127.0.0.1:8088/)" = 200
docker exec terre-service-screening-1 python -c 'import json,urllib.request; r=urllib.request.urlopen("http://backend:8080/actuator/health",timeout=5); assert r.status==200 and json.load(r)["status"]=="UP"; print("backend UP")'
docker exec terre-service-screening-1 python -c 'import os,urllib.request; r=urllib.request.urlopen("http://127.0.0.1:8000/health",timeout=5); assert r.status==200; assert os.access("/data/uploads",os.R_OK|os.X_OK); print("screening 200; uploads readable")'
docker exec terre-service-backend-1 sh -c 'test -w /data/uploads && test -w /data/exports && test -r /tiles/dem/latest-build.json && test -r /tiles/dem/9/436/202.png'
docker exec terre-service-screening-1 python -c 'import urllib.request; r=urllib.request.urlopen("http://backend:8080/api/v1/tiles/dem/9/436/202.png",timeout=5); assert r.status==200 and r.headers.get("X-Terre-DEM")=="data"; print("DEM data 200")'
printf 'basic checks passed\n'
```

이 확인은 기본 기동·접근 확인이며 로그인부터 진단·보고서까지의 업무 QA를 대신하지 않는다.

## 4. 백업 실행 설정과 복원 인계

### 4-1. 실제 경로

| 항목 | 확인한 설정 |
|---|---|
| 스크립트 설치 | `/home/ubuntu/app/scripts/backup-db.sh`, ubuntu 소유 755 |
| APP_DIR | 스크립트 위치의 상위 폴더이므로 `/home/ubuntu/app` |
| 환경파일 | `$APP_DIR/.env`. 실행 DB의 이름·사용자와 일치하는지 값을 출력하지 않고 확인 |
| 대상 | 기존 DB 컨테이너 `terre-service-db-1`. `docker exec`를 사용하며 Compose 파일을 직접 읽지 않음 |
| 저장 위치 | `$APP_DIR/backups`. 일일 SQL gzip, 실행별 임시 파일·flock·압축 검사 사용 |
| cron | ubuntu crontab에 `0 19 * * * /home/ubuntu/app/scripts/backup-db.sh >> /home/ubuntu/app/backups/backup.log 2>&1` 1건 |
| 시간·보관 | 서버 Etc/UTC. UTC 19:00 = 다음 날 KST 04:00. 파일명과 로그 날짜는 UTC. `find -mtime +7` 기준 삭제이며 정확히 최근 7개 파일만 남기는 방식은 아님 |
| 코드 일치 | 설치본·실행 checkout·이번 저장소 파일의 SHA256 `26ea13cb19bb1ba58a0add54b437e1521202326ef62f64d2f1e870dbc2f131ed` 일치 |

### 4-2. 재설치가 필요한 경우

현재는 일치하므로 재설치·cron 추가·수동 백업을 하지 않았다. 앞으로 스크립트가 변경됐을 때만 담당자가 검토된 파일을 정해진 위치에 다시 설치한다.

```bash
# 승인된 checkout의 루트에서 실행. 이번 서버 확인에서는 실행하지 않았다.
install -m 755 scripts/backup-db.sh /home/ubuntu/app/scripts/backup-db.sh
bash -n /home/ubuntu/app/scripts/backup-db.sh
sha256sum scripts/backup-db.sh /home/ubuntu/app/scripts/backup-db.sh
```

새 cron 설정 시 서버 시간대를 확인하고 `crontab -e`로 위 1줄을 한 번만 등록한다. 같은 업무의 기존 줄이 있다면 추가하지 말고 내용을 확인한다. 등록 확인은 `crontab -l`의 해당 줄만 기록하고 다른 업무 설정을 공유하지 않는다. 최초 출력은 다음 예정 시간의 생성을 확인하거나 담당자가 실행 시점을 조율해 수동 확인한다.

### 4-3. 이번 확인과 -52 복원 범위

최신 일일 파일은 `terre_2026-10-29.sql.gz`, **67,351,989바이트, 권한 600**이다. 최종 수정은 2026-10-30 04:00:10 KST, 로그의 backup ok는 같은 날 04:00:11이다. gzip 전체를 읽어 압축 무결성을 확인했다. 이번에 새로 DB에 복원한 결과는 아니며, 기존 격리 복원 실적은 124번·129번 기록을 참조한다.

| 보존 대상 | 현재 방식·복원 시 인계할 범위 |
|---|---|
| DB | `pg_dump --no-owner` 논리 백업. 빈 격리 DB에 복원해 스키마·Flyway·주요 건수·참조 무결성을 확인한 뒤 전환. 기존 운영 DB에 직접 주입하지 않음 |
| uploads·exports | 일일 DB 스크립트 대상 아님. 공유 files와 DB의 시점 정합·복사·복원을 -52에서 확인 |
| Redis | AOF는 같은 볼륨에서의 지속용이며 DB 덤프 대상 아님. 재구성 시 로그인 상태에 미치는 영향은 별도 확인 |
| DEM | DB 덤프 대상 아님. 129번의 검증된 가공본·manifest·해시로 재공급 |
| 환경파일·비밀값·회사 입력 | Git이나 DB 덤프를 비밀값 보관 수단으로 사용하지 않음. 승인된 관리자가 재공급 |
| 서버 외부 보관 | 별도 보관처 미확인. 같은 서버 내부 백업만으로 초기화·디스크 유실에서 복구할 수 없음. 이번에 추가 AWS·새 백업 기반을 만들지 않음 |

## 5. -80과 129번의 회사 자료 공급 방식

다음은 [-80의 대조표 적용 계약](../company-workbook.md#db-초안-적용-s15p31c107-80), [공식 연결 갱신 계약](../company-industry-mapping.md), [129번 공급·적용 기록](../server-data-load-129.md#3-회사-기준-자료-기존-java-경로-사용)을 대조한 결과이며 회사 원본은 열람·요청하지 않았다.

| -80 요구사항 | 129번 실행 기록과의 대응·77번 처리 |
|---|---|
| 컨테이너에서 자료 읽기 | 운영과 같은 Backend 이미지의 임시 컨테이너에 승인 자료를 읽기 전용 공급. 실행 사용자 읽기 권한 확인 기록 재사용 |
| 컨테이너 내부 COMPANY_DIR 지정 | 129번은 COMPANY_DIR·COMPANY_MAPPING_FILE을 명시하고 기본 대조표 → 공식 KSIC–ISIC5 순서로 기존 Java 적용 처리 사용 |
| 적용·활성 버전 확인 | 129번은 DB 후조건·활성 버전·재적용 시 보존을 확인. Started나 컨테이너 종료 코드만 성공 근거로 삼지 않음 |
| 공급 종료 후 | 임시 컨테이너 종료·정리, 주 Backend 재시작 없이 DB 적용 자료 사용. 상시 마운트 부재는 이 방식과 모순되지 않음 |
| 원본 보호 | 원본·원본 경로·비밀값을 문서·Git·이미지·CI 로그에 노출하지 않음. 이번에 원본이나 실제 경로를 재조사하지 않음 |

앞으로 변경이 필요한 경우만 자료 관리자가 승인 자료를 공급하고, 개발·데이터 담당자가 적용 정책과 대상 버전을 확인해 실행한다. **이번에는 재적용·상시 마운트 추가·주 Backend 재시작을 하지 않았다.** 실제 공급·업무 연결 QA의 종합 판정은 -114에 인계한다.

## 6. 자체 확인 기록과 담당별 인계

### 6-1. 확인 기록

| 확인 | 결과·근거의 범위 |
|---|---|
| 설계와 실행 설정 | 2절 배치·포트·볼륨 일치. Compose config --quiet 성공 |
| 설정 재현 기준 | 실행판·검토판의 Compose·setup-server.sh·backup-db.sh SHA256 일치 |
| 기본 기동 | 09:40~09:41 KST, 5개 서비스 running, Web 200·내부 Backend UP·Screening 200 |
| 공유 파일·타일 | 앱 실행 사용자의 권한·읽기, DEM 표본 HTTP data 200. 실제 보고서 생성 검증은 아님 |
| 백업 | 환경·대상 일치, 설치 스크립트 일치·구문 검사 성공, cron 1건, 당일 자동 생성·gzip 전체 읽기 성공 |
| 회사 공급 | -80·129번의 저장소 절차 대조. 이번 원본 읽기·적용 실행 없음 |
| 문서 절차 검증 | 09:47 KST, Bash 블록 4개 구문 검사 종료 코드 0. 3-3절 조회 전용 명령을 LF 원문으로 실행해 종료 코드 0·basic checks passed 확인. 초기 설치·기동·백업 재설치 명령은 구문만 검사 |

상세 실행 출력은 Git 제외 실행 기록으로 보관하고, 안전한 집계·설정 결과만 이 문서에 남긴다. 앱 소스·운영 설정을 변경하지 않아 앱 빌드·전체 테스트는 재실행하지 않았다. 문서 UTF-8·상대 링크·표 열 수·코드 블록·공백과 기록 수치·스크립트 지문 대조를 자체 검사했다. 원격 CI는 아직 실행하지 않았다.

### 6-2. 인계 목록

다음은 담당자에게 전달할 사항이며 전송·수신·승인이 완료됐다는 뜻은 아니다.

| 담당·후속 업무 | 인계할 내용 |
|---|---|
| 배포 담당·박한수 | 3절 초기 구성·내부 health 확인법, 고정 환경파일·볼륨·타일, 4절 백업 설정. 기존 CI·보호 조건을 유지하며 필요한 때만 재배포 |
| 개발·데이터 담당 / -80 | 5절 임시 공급·129번 실행 기록. 원본 경로를 문서에 회신하지 않고, 추가 변경 때만 대상·버전·적용 정책 확인 |
| -52 | DB 격리 복원·전환, files와 DB 정합, 별도 보관처·복구 가능 범위. 이번에 운영 전환을 시험하지 않음 |
| -72 | 필요한 재배포·서비스 연결·이미지 rollback과 DB 호환성 확인. 수동 대기 rollback을 상태 해소 목적으로 실행하지 않음 |
| -114 | 자료 공급·기동·업무 연결 QA. 이번 문서 대조·기존 데이터 건수를 전체 QA 성공으로 보지 않음 |
| -118 | DEM 지형 표시·지역 집계·사진 표시 브라우저 QA. HTTP 200을 표시 확인으로 대신하지 않음 |

평상시 테스트·빌드·배포는 유지하고 중요한 시연과 겹치는 배포는 사전 공유·조율한다. 실제 지연·자원 경합이 생기면 필요한 작업을 조정한다. 새 전면 중지·통제 절차를 77번 완료 조건에 추가하지 않는다.

### 6-3. 완료 확인과 남은 제약

- [x] 기존 지급 환경을 설계와 대조하고 이번 확인·기존 구축 범위를 구분했다.
- [x] 재현 절차·초기 기동·자료 공급·백업 경로를 기록했다.
- [x] -80·129번 방식을 대조하고 원본 없이 기존 근거를 재사용했다.
- [x] 설정·권한·경로·기본 기동의 직접 확인 결과를 기록했다.
- [x] 배포·복원·운영 QA의 담당별 인계 사항을 정리했다.
- [ ] 리뷰·필요 수정·필수 CI·리뷰어의 MR 승인·병합. 이번 작업만으로 Jira 완료를 선언하지 않는다.

HTTPS, 클라우드 측 실제 포트 설정, 실제 지급 상품·제공 종료일, 서버 외부 백업처는 미확인 또는 별도 판단 사항으로 남긴다. SSH·HTTP 가동을 클라우드 전체 설정 확인이나 전체 기능 성공으로 확대하지 않는다. 실제 복원·기능 연결·성능·브라우저 QA는 기존 후속 업무에서 추적한다.
