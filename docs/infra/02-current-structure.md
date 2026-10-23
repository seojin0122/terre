# [INFRA] 현재 구조 · 의존성 분석

- 작성: 김주형 · 기준일: 2026-10-23 · Jira: S15P31C107-90
- 근거: `docker-compose.yml`, `frontend/nginx.conf`, `docker/nginx/default.conf`, `.gitlab-ci.yml`, `docs/02` · `05` · `07`, `docs/data-load.md`, 백엔드 설정(`application.yml`), 2026-10-23 서버 조회 결과(`01-service-flow-analysis.md` 1-1)
- 표기: **미확인** = 문서·설정에 없거나 서버에서 직접 보지 않음. **가정** = 설계에 쓰기 위해 둔 값. 현재 구성은 설계의 출발점이지 최종 배치가 아니다.

## 1. 구성도 (현재)

```
[브라우저] ──HTTP 8088──▶ EC2 1대 (k15c107.p.ssafy.io, Ubuntu 24.04, 4 vCPU · 15 GiB · 309 GB, UFW 22·80·443·8088)
    │                      docker compose (프로젝트 terre-service)
    │                        web(nginx:80) ──/api/──▶ backend(8080) ──▶ db(PostGIS 5432)      volume dbdata
    │                                                    ├──────────▶ redis(6379, AOF)       volume redisdata
    │                                                    ├──────────▶ screening(8000)        volume files(/data) ← backend 와 공유
    │                                                    └── /tiles:ro ← 호스트 ${TILES_DIR}
    │                      GitLab Runner 2개 (docker executor: test / shell executor: deploy, 같은 서버에서 compose --build)
    │                      호스트 nginx HTTPS(80·443): 미설정
    └──HTTPS──▶ tile.openstreetmap.org (바탕 지도, 서버 경유 없음)

[개발 PC] 적재 스크립트(Python · GDAL) ──▶ 개발 DB(127.0.0.1:5440) · 브이월드 API · 공공데이터포털 · Copernicus 공개 버킷
[GitLab lab.ssafy.com] ──▶ Runner 가 폴링. Container Registry(5050)는 접속 불가 → 서버에서 직접 빌드
```

## 2. 실행 위치

| 구성요소 | 실행 위치 | 런타임 · 이미지 | 포트 (내부 → 공개) | 근거 · 상태 |
|---|---|---|---|---|
| web | EC2 · 컨테이너 | nginx:1.27-alpine + React 빌드 산출물 | 80 → **0.0.0.0:8088** | compose `web`, `frontend/nginx.conf`. 외부에 열린 유일한 서비스 포트 |
| backend | EC2 · 컨테이너 | eclipse-temurin:17-jre, Spring Boot, JVM 메모리 상한 60% | 8080 → 공개 안 함 | compose `backend`, `backend/Dockerfile:15`. 유휴 약 475 MB(docs/07 §6) |
| db | EC2 · 컨테이너 | postgis/postgis:17-3.5 | 5432 → **127.0.0.1:5440**(호스트 안에서만) | compose `db`. 볼륨 `dbdata` |
| redis | EC2 · 컨테이너 | redis:7-alpine, AOF everysec | 6379 → **127.0.0.1:6379** | compose `redis`. 로그인 토큰 저장소(허용 목록 · 리프레시) |
| screening | EC2 · 컨테이너 | python:3.12-slim, FastAPI | 8000 → 공개 안 함 | compose `screening`. 현재 `/health` 만 구현 |
| 호스트 nginx(HTTPS) | EC2 · 호스트 | nginx + certbot (예시 설정 `docker/nginx/default.conf`) | 80 · 443 | **미설정**. UFW 는 열려 있으나 대기 프로세스 없음(서버 조회) |
| GitLab Runner | EC2 · 호스트 서비스(`ubuntu` 계정) | gitlab-runner, concurrent 2 | — | docs/02. README 는 10/22 등록 완료로 표시, **서버에서 실행 여부 미확인** |
| 적재 스크립트 | **개발 PC** (Windows venv) | Python 3.12 + GDAL | — | docs/data-load.md. DB 기본 접속 `localhost:5440` |
| 바탕 지도 타일 | 외부(OSM) | — | 443 | `style.ts:36`. 서버 자원 사용 없음 |

## 3. 통신

| 호출자 → 대상 | 경로 · 방식 | 용도 | 상태 · 근거 |
|---|---|---|---|
| 브라우저 → web | HTTP :8088 | 화면 파일, SPA | 동작. `nginx.conf:33-35` |
| web → backend | `/api/` 프록시, 읽기 대기 300 s, 본문 32 MB | 모든 API. 같은 출처라 쿠키 그대로 전달 | 동작. `nginx.conf:11-17` |
| 브라우저 → backend(web 경유) | `/api/v1/tiles/{sgg,emd,protected}/…mvt`, `/api/v1/tiles/dem/…png` | 행정경계 · 보호지역 벡터 타일, 고도 타일 | **미구현**(프론트만 기대). 서빙 주체 미정 |
| backend → db | JDBC :5432 | 업무 · 공간 데이터 | 동작. `application.yml:5` |
| backend → redis | :6379, 연결 1 s · 응답 2 s 제한 | 토큰 허용 목록 · 리프레시 | 동작. `application.yml:9-14`. 인증 요청마다 조회 |
| backend → db(member) | 인증마다 회원 1건 조회 | 상태 · 현재 역할 확인 | 동작. `MemberJwtAuthenticationConverter.java:32-38` |
| backend → screening | HTTP `/health`, 연결 · 응답 각 2 s | 상태 점검(`/actuator/health` 에 포함) | 동작. 업무 호출(문서 분석)은 **미구현** |
| screening → LLM API | HTTPS(미정) | 문서 종명 추출 | **미정**. 현재 `rules` · `fixture` 만 허용, `api` 는 시작 거부 |
| backend → 외부 | — | — | 없음. `VWORLD_API_KEY` 가 주입되지만 백엔드 코드에 사용처 없음 |
| 적재 스크립트 → 외부 | 브이월드 API, 공공데이터포털, 위키미디어 API, Copernicus 공개 버킷 | 기준 데이터 수집 | 개발 PC 에서 실행. 키는 `.env` |
| 적재 스크립트 → 서버 DB | — | 서버 DB 적재 | **미확인**. 5440 이 서버 localhost 전용이라 외부 PC 에서 직접 접속 불가. SSH 터널 또는 덤프 복원 필요(가정) |
| GitLab → Runner | Runner 가 lab.ssafy.com 을 폴링 | CI job 배정 | docs/02. 서버로 들어오는 포트 불필요 |
| deploy job → compose | 같은 호스트에서 `docker compose up -d --build` | 배포 · 롤백 | `.gitlab-ci.yml:113-142`. 상태 확인은 screening 컨테이너에서 `backend:8080/actuator/health` 호출 |

외부에 열린 포트: **22**(SSH), **8088**(web). 80 · 443 은 방화벽만 열림. 5440 · 6379 는 호스트 안에서만. 8080 · 8000 은 공개 안 함.

## 4. 데이터 저장 · 공유

| 데이터 | 위치 | 공유 | 백업 | 근거 · 상태 |
|---|---|---|---|---|
| DB(업무 · 공간 · 기준표) | 볼륨 `dbdata` | db 만 | `scripts/backup-db.sh` 로 일 1회 덤프 → `~/app/backups`, 7일 보관. **cron 등록 미완료** | docs/05 §DB 백업, README 56행 |
| 로그인 토큰 | 볼륨 `redisdata`(AOF 1 s) | redis 만 | 없음(유실 시 전원 재로그인) | compose 30-33행 |
| 업로드 원본 · 보고서 파일 | 볼륨 `files` → `/data/uploads`, `/data/exports` | **backend · screening 공유**(같은 절대경로) | 없음 | compose 65 · 70 · 85 · 92행, `backend/Dockerfile:11` |
| 고도(DEM) 타일 | 호스트 `${TILES_DIR}` → backend `/tiles:ro` | backend 만(읽기) | 없음. 개발 PC 에서 생성해 복사 | compose 71-72행, docs/05 §EC2 디렉토리 |
| 회사 대조표 엑셀 | backend `terre.company-dir`(기본 `./data/company`) | — | — | **compose 에 마운트 없음** → 컨테이너에서는 빈 폴더 |
| `.env`(비밀값) | 호스트 `~/app/.env`(600) | compose 가 읽음 | 없음 | docs/05 |
| 소스 · 빌드 작업 폴더 | `~/app/repo`(최초 기동), `/home/ubuntu/gitlab-runner/builds/…`(CI) | — | — | docs/05, docs/02 §3 |
| Docker 이미지 | 호스트 Docker, 태그 = 커밋 해시, 최근 5개 보존 | 롤백용 | — | `.gitlab-ci.yml:21, 138-142` |
| 원본 공공 데이터 · 가공물 | **개발 PC** `data/raw`, `data/processed`, `data/tiles` (Git 제외) | — | 없음 | docs/data-load.md |
| 로그 | 컨테이너 stdout(`docker compose logs`) | — | 없음. 보관 정책 미정 | docs/05 §로그 확인 |

## 5. 빌드 · Runner 실행 위치

| 작업 | 어디서 | 무엇으로 | 비고 |
|---|---|---|---|
| 테스트(backend · frontend · screening) | EC2, docker executor Runner(태그 `docker`) | 언어별 컨테이너(temurin 17, node 22, python 3.12) | 바뀐 영역만. gradle · npm · pip 캐시 사용 |
| 이미지 빌드 | **EC2 호스트**, shell executor Runner(태그 `deploy`, `ubuntu`, Protected) | `docker compose up -d --build` (backend Gradle, frontend npm, screening pip 멀티스테이지) | Registry 접속 불가가 이유. 빌드 약 2분 30초, 추가 메모리 1~2 GB(docs/07 §5), **스왑 없음** |
| 배포 · 롤백 | 같은 Runner, `resource_group: server` 로 직렬화 | develop 머지 → 자동(deploy-dev), main → 수동(deploy-prod), rollback 수동 | 파이프라인은 `CI_RUNNER_READY=true` 변수가 있어야 생성. **설정 여부 미확인**(README 55행 미완료). 지금까지 서버 기동은 `~/app/repo` 에서 수동(docs/07 §6) |
| 데이터 적재 · 타일 생성 | **개발 PC** | Python venv + GDAL | 서버에는 Python · GDAL 환경 없음(가정) |

## 6. 미확인 · 가정 요약

- Runner 2개의 서버 실제 설치 · 실행 상태, `CI_RUNNER_READY` 설정 여부 (문서는 완료 · 미완료가 엇갈림: README 52 · 55행, 인프라 구성 현황 26-27행)
- 서버 DB 에 기준 데이터를 넣는 경로(원격 적재 · 덤프 복원) 와 현재 서버 DB 에 데이터가 들어 있는지
- 호스트 nginx · 도메인 · 인증서 일정(-51 · -77)
- 적재 스크립트 실행 환경은 개발 PC 로 가정. 서버에서 돌리려면 Python · GDAL 설치 필요

## 7. 발견한 제약 (짧게)

- 서비스 5개 · 빌드 · 테스트 · Runner 가 **한 서버**에 있다. 빌드 중 CPU · 메모리(1~2 GB)를 서비스와 나눠 쓰고 스왑이 없다.
- 현재 CI 설정은 develop 배포 시 같은 서버에서 이미지를 빌드한 뒤 바뀐 컨테이너만 갈아 끼운다(`up -d --build`, `down` 없음). 최초 수동 빌드 · 기동에 약 2분 30초가 기록됐지만(docs/07 §6) 이는 빌드 · 기동 총시간이고, 실제 요청 실패 구간은 컨테이너 교체 시점에 한정되며 **측정한 적 없다**. 문서만 바꾼 머지도 배포 job 대상이지만, 빌드 컨텍스트 밖이라 이미지가 그대로면 컨테이너가 교체되지 않을 것으로 본다(가정). 배포 실행 여부는 CI 활성화 · Runner 상태 확인이 먼저다.
- 백업은 DB 덤프뿐이다. 업로드 · 보고서 파일(`files`) · 토큰 · 타일은 백업 대상이 아니고, DB 덤프 cron 도 아직 등록되지 않았다.
- 프론트가 기대하는 타일 경로(`/api/v1/tiles/*`)의 서빙 주체가 없고, 대조표 폴더가 컨테이너에 마운트되지 않았다.
