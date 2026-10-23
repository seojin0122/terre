# [INFRA] 현재 구조 · 의존성 분석

- 작성: 김주형 · 기준일: 2026-10-23 · Jira: S15P31C107-90
- 두 기준을 나눠 적는다. 이 문서의 “완성 구조” 열은 참고 구현의 비교 정보이며 팀의 확정 인프라 목표를 뜻하지 않는다. 팀 적용 기준은 이미 채택한 Redis 인증(접속 토큰 30분·재발급 토큰 14일)과 GitLab CI/CD를 유지한다. 현재 코드 기준은 develop c96d071(2026-10-23)이며 서버 조회 결과는 01-service-flow-analysis.md 1-1과 구분한다. 참고 구현의 비교 정보에는 사용한 브랜치·커밋·조회일을 함께 적는다.
- 표기: **미확인** = 문서 · 설정에 없거나 직접 보지 않음. **가정** = 설계에 쓰려고 둔 값. 저장소 배치 · 백업 방식 같은 결정은 여기서 하지 않는다.

## 1. 구성도 (완성 구조. ※ 는 현재와 다른 점)

```
[브라우저] ──HTTP :8088──▶ 서버 1대 (Ubuntu 24.04, 4 vCPU · 15 GiB · 309 GB, UFW 22·80·443·8088)
    │   (도메인 연결 뒤 호스트 nginx + Let's Encrypt 를 앞에 두고 COOKIE_SECURE=true. 현재 미설정)
    │                  docker compose (프로젝트 terre-service)
    │                    web(nginx:80) ──/api/──▶ backend(8080) ──SQL──▶ db(PostGIS 5432, 호스트 127.0.0.1:5440)  volume dbdata
    │                                              ├──HTTP /species──▶ screening(8000, 비공개)
    │                                              ├── volume files(/data/uploads · /data/exports) ← screening 과 같은 경로로 공유
    │                                              └── 호스트 data/tiles → /tiles:ro (DEM PNG 파일)
    │                    redis(6379, AOF) — 로그인 토큰 저장소. GitLab Runner 2개가 같은 서버에서 test · deploy
    └──HTTPS──▶ tile.openstreetmap.org (바탕 지도. 서버 경유 없음)

[개발 PC] 적재 스크립트(Python · GDAL) ──▶ 개발 DB(127.0.0.1:5440) ──pg_dump──▶ 서버 DB(pg_restore, 완성 구조의 권장 경로)
[GitLab]  ※ 현재: Runner 가 폴링해 test(docker executor) · deploy(shell executor, 서버에서 compose --build). 참고 구현의 배포 예시와 별개로 팀은 GitLab CI/CD를 사용
```

## 2. 실행 위치

| 구성요소 | 완성 구조 | 현재 (develop c96d071 · 서버) | 근거 |
|---|---|---|---|
| web | 컨테이너, nginx:1.27-alpine + React 빌드 산출물. 80 → **0.0.0.0:8088**. 외부에 열린 유일한 서비스 포트 | 같음 | `docker-compose.yml`, `frontend/nginx.conf` |
| backend | 컨테이너, eclipse-temurin:17-jre, Spring Boot, JVM 메모리 상한 60%. 8080 비공개. 첫 관리자는 기동 시 `.env` 의 `ADMIN_EMAIL` · `ADMIN_PASSWORD` 로 자동 생성 | 같음. 단 관리자 자동 생성은 **미구현**(값만 읽음). 유휴 약 475 MB | `backend/Dockerfile:11,15`, docs/07 §6 |
| db | 컨테이너, postgis/postgis:17-3.5. 5432 → **127.0.0.1:5440**(호스트 안에서만). 볼륨 `dbdata` | 같음 | `docker-compose.yml` db |
| redis | 팀 적용 기준: Redis 7을 로그인 토큰 저장소로 사용한다. 접속 토큰 허용 목록은 30분, 재발급 토큰은 14일이며 AOF·영속 볼륨을 사용한다. | **있음**. redis:7-alpine, AOF 1초, 127.0.0.1:6379. 접속 토큰 허용 목록(30분) · 리프레시(14일) 저장. 유실 시 전원 재로그인 | `docker-compose.yml:29-44`, `application.yml:42-44` |
| screening | 컨테이너, python:3.12-slim FastAPI. 8000 비공개. `/health` · `/species`(문서에서 멸종위기종 이름 찾기, 규칙) · `/screen`(표 · 문서 근거 후보, 규칙 또는 AI API). PDF · DOCX · XLSX 파서 포함 | `/health` 만. 파서 · 분석 없음 | `screening/app/main.py`, docs/screening.md |
| 호스트 nginx(HTTPS) | 도메인 연결 뒤 앞단에 두는 선택 구성. 예시 설정 `docker/nginx/default.conf` | **미설정**. 80 · 443 은 UFW 만 열림 | docs/05, 서버 조회 |
| GitLab Runner | 팀 적용 기준: GitLab CI/CD를 사용한다. 참고 구현의 수동 실행 예시는 팀의 자동 배포를 대체하는 목표가 아니다. | **2개, 같은 서버**. ec2-docker(docker executor, test) · ec2-shell-deploy(shell executor, `ubuntu`, Protected, deploy · rollback). 10/23 실제 job 실행 확인(§5) | docs/02, §5 |
| 적재 스크립트 | 개발 PC(Python venv + GDAL)에서 개발 DB 에 넣고 **pg_dump 로 서버 DB 에 이전**(권장). 서버에서 직접 실행도 가능하나 그 경로로는 대조표가 들어가지 않음 | 개발 PC 실행. 서버 DB 이전은 **미정 · 기록 없음** | docs/data-load.md, 완성본 배포 문서 |
| 바탕 지도 타일 | 브라우저가 OSM 을 직접 호출. 서버 자원 사용 없음 | 같음 | `style.ts:36` |

## 3. 통신

| 호출자 → 대상 | 완성 구조 | 현재 | 근거 |
|---|---|---|---|
| 브라우저 → web | HTTP :8088, 정적 파일 · SPA | 같음 | `nginx.conf:33-35` |
| web → backend | `/api/` 프록시, 읽기 대기 300 s, 본문 32 MB. 같은 출처라 쿠키 그대로 | 같음 | `nginx.conf:11-17` |
| 브라우저 → backend: **행정경계 · 보호지역 MVT** | `GET /api/v1/tiles/{sgg,emd,protected}/{z}/{x}/{y}.mvt`. backend 가 PostGIS `ST_AsMVT` 로 요청마다 생성(파일 없음). 보호지역은 공개 뷰 `active_protected_area` 만 | **구현 · develop 반영 완료**(-35, `c96d071`). 로그인 없이 공개. 행정경계 `max-age=3600`, 보호지역 · 레이어 목록 `no-store`, 목록 `revision` 으로 타일 URL 갱신. 배포 데이터 준비 · 지도 통합 검증은 -112 · -113 에 남음 | `TileController.java:21-27`, docs/map-tiles.md |
| 브라우저 → backend: **고도(DEM) PNG** | `GET /api/v1/tiles/dem/{z}/{x}/{y}.png`. backend 가 `/tiles/dem/{z}/{x}/{y}.png` **파일**을 그대로 내보내고, 없는 칸은 평평한 타일 | **미구현**(-49). `DEM_DIR` 설정과 `/tiles:ro` 마운트만 있음 | 완성본 `DemTileService`, `docker-compose.yml:67,72` |
| 브라우저 → backend: 공개 레이어 목록 | `GET /api/v1/layers`(공개 보호지역 종류 · 색 · 기본 켜기) | 구현 완료(-35). 로그인 없이 공개 | `MapLayerController.java`, docs/map-tiles.md |
| 브라우저 → backend: 사업장 육각 지도 | `GET/POST /api/v1/sites/{id}/hex`. h3 칸마다 민감지역 거리 · 종 기록 격자를 PostGIS 로 계산(칸 1,000개 1초 안) | 없음 | 완성본 `HexMapService` |
| backend → db | JDBC :5432. 공간 계산(거리 · 면적 · 합집합)은 DB 에서 | 같음 | `application.yml:5` |
| backend → db(member) | 요청마다 회원 상태 · 역할을 DB 에서 확인(토큰의 역할을 믿지 않음). 로그인 실패 15분 5회 제한 | DB의 현재 회원 상태·역할 확인과 Redis 접속 토큰 허용 목록 검증은 구현돼 있다. 로그인 실패 15분 5회 제한은 현재 팀 코드에 미구현이다. | `MemberJwtAuthenticationConverter.java:32-38` |
| backend → redis | 팀 적용 기준에서는 로그인 토큰 상태 확인을 위해 Redis를 사용한다. | :6379, 연결 1 s · 응답 2 s 제한. 인증 요청마다 | `application.yml:9-14` |
| backend → screening | `POST /species`(연결 5 s, 응답 **120 s**). 컨설턴트가 고객 프로젝트에 문서를 올릴 때만. 기업 근거 첨부(`POST /api/v1/uploads`)는 저장만 하고 `/screen` 은 부르지 않음 | `GET /health` 만(각 2 s). 업무 호출 미구현 | 완성본 `ScreeningClient`, `ScreeningHealthIndicator.java` |
| screening → LLM API | `LLM_PROVIDER=rules`(기본) 또는 `api`(승인된 키). `cli` 는 운영에서 차단 | `rules` · `fixture` 만 허용 | `.env.example:23-32`, `screening/app/config.py` |
| backend → 외부 | 없음(`VWORLD_API_KEY` 는 주입되나 코드에 사용처 없음) | 같음 | compose 63행 |
| 적재 스크립트 → 외부 | 브이월드 API · 공공데이터포털 · 위키미디어 API · Copernicus 공개 버킷 | 같음(개발 PC) | docs/data-load.md |
| GitLab → Runner | 없음 | Runner 가 lab.ssafy.com 을 폴링. deploy job 은 같은 호스트에서 `compose up -d --build --remove-orphans` 후 screening 컨테이너에서 `backend:8080/actuator/health` 확인 | `.gitlab-ci.yml:113-142` |

외부에 열린 포트: **22**(SSH) · **8088**(web). 80 · 443 은 방화벽만 열림. 5440 · 6379 는 호스트 안에서만. 8080 · 8000 은 비공개. `/actuator/health` 는 DB 와 screening 상태를 함께 본다.

## 4. 데이터 저장 · 공유

| 데이터 | 위치 | 공유 | 백업 (완성본 지침 / 현재) | 비고 |
|---|---|---|---|---|
| DB(업무 · 공간 · 기준표 · 대조표) | 볼륨 `dbdata` | db 만 | `pg_dump` 권장 / `scripts/backup-db.sh` 일 1회 · 7일 보관이 있으나 **cron 미등록** | 현재 47표(V12), 완성본 56표 |
| 로그인 토큰 | 볼륨 redisdata(AOF 1초, 팀 적용 기준) | redis 만 | 없음 | 팀 인증 구성에 필요 |
| 업로드 원본 | 볼륨 `files` → `/data/uploads`. 기업 근거 첨부(저장만) · 컨설턴트 문서 · CSV | **backend · screening 공유**(screening 이 같은 절대경로를 읽음) | `files` 볼륨 복사 권장 / 없음 | `backend/Dockerfile:11` |
| 보고서 파일 | `/data/exports/{기업 id}/{번호}.pdf · .xlsx`. 요청 시 JSON 스냅샷 고정 → **단일 스레드 백그라운드**로 PDF(나눔고딕) · Excel 생성 → 상태 조회 후 다운로드 | backend 만 | 위와 같음 / 없음 | 현재 미구현. `report_snapshot` 표만 |
| 고도(DEM) 타일 | 호스트 `data/tiles/dem`(수십 MB) → backend `/tiles:ro`. 개발 PC 에서 복사하거나 서버에서 `build_dem_tiles.py` | backend 만(읽기) | 재생성 가능 / 없음 | 없으면 지형만 평평 |
| 회사 대조표 엑셀 | 기동 시 terre.company-dir(기본 ./data/company)의 최신 엑셀을 읽어 검증하고 DB 초안 적용·버전 활성화를 수행한다(팀 구현). 컨테이너에서 읽으려면 읽기 전용 폴더 공급과 컨테이너 내부 경로 지정이 필요하다. | — | DB에 적용된 자료는 DB 백업 범위 | 적용 로직 구현 완료. 팀 Compose의 폴더 마운트·COMPANY_DIR 전달과 운영 공급·재시작 검증은 후속 범위 |
| `.env`(비밀값) | 호스트 `~/app/.env`(600) | compose 가 읽음 | 없음 | |
| 소스 · 빌드 작업 폴더 | `~/app/repo`(최초 기동) · `/home/ubuntu/gitlab-runner/builds/…`(CI) | — | — | 현재만 |
| Docker 이미지 | 호스트, 태그 = 커밋 해시, 최근 5개 보존(롤백) | — | — | 현재만. `.gitlab-ci.yml:21` |
| 원본 · 가공 공공 데이터 | 개발 PC `data/raw` · `processed` · `samples` · `tiles`(Git 제외) | — | 없음 | |
| 로그 | 컨테이너 stdout(`docker compose logs`) | — | 보관 정책 미정 | |

## 5. 빌드 · Runner · 배포 실행 위치

| 작업 | 완성 구조 | 현재 |
|---|---|---|
| 테스트 | 개발 PC: `gradlew test`, `npm run typecheck · build`, `pytest`, `scripts/smoke_test.py`(전체 흐름) | CI docker executor Runner(같은 서버)의 언어별 컨테이너. 바뀐 영역만 |
| 이미지 빌드 | 서버에서 수동 `git pull` → `compose up -d --build`(Gradle · npm · pip 멀티스테이지) | deploy-dev job 이 같은 서버에서 `compose up -d --build`. **`IMAGE_TAG=커밋 short SHA`** 라 빌드 결과가 같아도 이미지 참조가 바뀌어 컨테이너가 재생성될 수 있다(문서만 바꾼 머지도 배포 대상). 추가 메모리 1~2 GB, 스왑 없음 |
| 배포 · 롤백 | 수동 | develop 머지 → deploy-dev 자동, main → 수동, rollback 수동. `resource_group: server` 로 한 번에 하나 |
| 배포 상태 기록 | — | 10/22 최초 기동 수동(docs/07 §6). **10/23 자동 배포 확인**: 파이프라인 [238872](https://lab.ssafy.com/s15-final/S15P31C107/-/pipelines/238872)(develop `01c0a06`: backend-test job 707026 ec2-docker 성공, deploy-dev ec2-shell-deploy 성공 16:23 KST), [238943](https://lab.ssafy.com/s15-final/S15P31C107/-/pipelines/238943)(develop `c96d071`: job 707314 성공, deploy-dev 성공 16:47 KST). 따라서 `CI_RUNNER_READY` 와 Runner 2개는 **동작 중**. 리뷰어 조회(2026-10-23) 기준 |
| 중단 시간 | — | 최초 수동 빌드 · 기동 총시간 약 2분 30초(docs/07 §6)는 중단 시간이 아니다. 실제 요청 실패 구간 · 중단 시간은 **미측정** |
| 데이터 적재 · 타일 생성 | 개발 PC. 서버 DB 는 pg_dump → pg_restore 로 이전(대조표 포함) | 개발 PC. 서버 이전 경로 미정 |
| 운영 점검 | 서버에서 `TERRE_BASE=http://localhost:8088 scripts/smoke_test.py` · `seed_sample.py` | `smoke_test.py` · `seed_sample.py` 없음 |

## 6. 미확인 · 가정

- 서버 DB 에 기준 데이터 · 대조표가 들어 있는지와 이전 경로(pg_restore 권장은 완성본 지침이며 팀 결정은 아직 없음)
- 상시 서비스 상태 · 지도 데이터 정상 표시 · 실제 중단 시간. 배포 job 성공만으로는 보장되지 않음
- 호스트 nginx · 도메인 · 인증서 일정(-51 · -77)
- Redis 인증과 GitLab CI/CD는 현재 채택된 팀 구성이다. 참고 구현과의 차이만으로 Redis 제거 또는 수동 배포 전환을 전제하지 않는다.
- 적재 스크립트는 개발 PC 실행으로 가정. 서버에서 돌리려면 Python · GDAL 필요

## 7. 완성 구조 대비 현재 차이 (설계에서 다룰 것)

| 항목 | 완성 구조 | 현재 |
|---|---|---|
| 토큰 저장소 | 팀 적용 기준: Redis 기반 접속 허용 목록·재발급 토큰 저장소 | Redis 컨테이너·영속 볼륨 사용 |
| CI · Runner | 팀 적용 기준: GitLab CI/CD 자동 배포·수동 롤백 | Runner 2개가 서비스와 같은 서버. 커밋별 이미지 태그 · 롤백 5개 |
| DEM 타일 | backend 가 파일 서빙 | 미구현(-49). 마운트만 |
| screening 업무 호출 | `/species` 120 s | `/health` 만 |
| 보고서 파일 | `/data/exports/{기업}/` 백그라운드 생성 | 미구현 |
| 대조표 운영 경로 | 팀 적용 계약: 읽기 전용 파일 공급 → 기동 시 검증·DB 적용 | 적용 로직 구현 완료. 컨테이너 파일 공급·운영 적용 및 재시작 검증은 후속 범위 |
| 운영 점검 스크립트 | smoke_test · seed_sample | 없음 |

## 8. 제약 (짧게)

- 서비스 · 빌드 · 테스트 · Runner 가 **한 서버**에 있고 스왑이 없다. 빌드 중 CPU · 메모리(1~2 GB)를 서비스와 나눠 쓴다.
- 백업은 DB 덤프 스크립트뿐이고 cron 도 아직 없다. `files`(업로드 · 보고서) · 토큰 · 타일은 백업 대상이 아니다. 완성본 지침은 `pg_dump` + `files` 볼륨 복사다.
- 서버 DB 로 기준 데이터 · 대조표를 옮기는 경로가 정해지지 않았다(5440 은 호스트 전용).
