# S15P31C107 인프라 구성 (GitLab CI/CD + Jira)

프로젝트: 자연자본 기반 해법 **Terre MVP** (땡스카본). 지도 → 진단 → 액션 → 보고서 흐름의 반응형 웹.

## 구성 요약
```
lab.ssafy.com (GitLab)                 ssafy.atlassian.net (Jira)
  S15P31C107 레포  ◄── Jira issues 통합 ──►  S15P31C107 프로젝트
      │  push / MR
      ▼
  GitLab CI (.gitlab-ci.yml)
   test(docker executor) → deploy(shell executor, 서버에서 직접 빌드. Registry 5050 접속 불가)
      │
      ▼
  서버 k15c107.p.ssafy.io (Ubuntu 24.04, GitLab Runner 2개 + Docker Compose, 서비스 5개)
   [호스트 nginx HTTPS(선택)] ─► web(nginx + React 화면, 8088) ─► /api ─► backend(Spring Boot 8080)
                                                                        ├─► db(PostgreSQL 17 + PostGIS 3.5)
                                                                        ├─► redis(Redis 7, 로그인 토큰 캐시)
                                                                        └─► screening(Python FastAPI 8000, 파일 분석)
```

## 파일 구조
```
.gitlab-ci.yml                 CI/CD 파이프라인
docker-compose.yml             db · redis · backend · screening · web (개발: `up -d db redis`, 전체: `--profile app`)
.env.example                   .env 템플릿 (배포용 키 2개 포함)
backend/README.md              백엔드 도메인 구조 · 의존관계 다이어그램 (도메인별 클래스 다이어그램으로 연결)
backend/Dockerfile             Spring Boot 멀티스테이지 빌드
frontend/Dockerfile, nginx.conf  React 빌드 + nginx 서빙, /api 프록시
screening/Dockerfile           Python 3.12 FastAPI 파일 분석
docker/nginx/default.conf      서버 호스트 nginx HTTPS 앞단 설정 예시 (선택)
data/raw, data/company         원본·회사 자료 자리 (Git 제외, README 만)
.gitlab/merge_request_templates/Default.md   MR 템플릿
.gitmessage                    커밋 메시지 템플릿
scripts/githooks/              commit-msg(커밋 형식), pre-push(브랜치 이름) 검사 훅
scripts/setup-server.sh        서버 최초 세팅
scripts/install-runner.sh      GitLab Runner 2개 설치/등록 (docker · shell)
scripts/backup-db.sh           PostgreSQL 일일 백업
docs/01~05, 07                 단계별 설정 가이드 (07: 개인 PC·서버에서 compose 전체 띄우기)
docs/팀원 가이드.md, docs/인프라 구성 현황.md
```

## 팀원은 여기부터
- [docs/팀원 가이드.md](docs/팀원%20가이드.md) — 클론, 처음 설정, 작업 흐름, 로컬 실행
- [backend/README.md](backend/README.md) — **백엔드 구조 지도**. 도메인 15개의 의존관계와 계층 규칙, 도메인별 클래스 다이어그램
- [docs/04-branch-convention.md](docs/04-branch-convention.md) — **협업 규칙 원본** (브랜치 · 커밋 · MR · 그래프)
- AI 도구를 쓴다면 [AGENTS.md](AGENTS.md) (Claude Code 는 CLAUDE.md 로 자동 연결)

## 작업 순서 (체크리스트)
- [x] GitLab 레포 설정 (보호 브랜치, 머지 규칙) → [docs/01](docs/01-gitlab-setup.md)
- [x] Jira 통합 (커밋·MR 연결, 머지 시 자동 완료 검증) → [docs/03](docs/03-jira-integration.md)
- [x] 팀 협업 규칙 정리 → [docs/04](docs/04-branch-convention.md)
- [x] 커밋·브랜치 이름 검사 훅, 로컬 개발 compose
- [x] 서버 세팅 + Runner 2개 등록 (10/22) → [docs/02](docs/02-runner-setup.md)
- [x] 서버 `~/app/.env` 작성, 5개 서비스 기동 확인 → [docs/07](docs/07-local-full-run.md)
- [ ] CI/CD Variables `CI_RUNNER_READY=true`, 파이프라인 end-to-end 확인 → [docs/05](docs/05-deploy-flow.md)
- [ ] 도메인/HTTPS (김주형 -51·-77), DB 백업 cron, "Pipelines must succeed" (팀장 합의)

## 가정한 것 (다르면 수정 필요)
| 항목 | 가정 | 바꿀 곳 |
|------|------|---------|
| 백엔드 | Spring Boot 4 / Java 17 / Gradle / Flyway (확정) | backend/Dockerfile, .gitlab-ci.yml backend-* |
| 프론트 | React 19 + TypeScript + Vite + MapLibre, 빌드 산출물 `dist/` | frontend/Dockerfile, .gitlab-ci.yml frontend-* |
| 파일 분석 | Python 3.12 + FastAPI (screening/) | screening/Dockerfile, .gitlab-ci.yml screening-* |
| DB | PostgreSQL 17 + PostGIS 3.5 + pg_trgm (확장은 Flyway 마이그레이션에서) | docker-compose.yml, .env.example |
| 레포 구조 | 모노레포 (backend/, frontend/, screening/, scripts/, data/) | 위 파일 구조 |
| 서버 | EC2 Ubuntu 1대, ubuntu 유저 | CI Variables |
| Jira | Cloud, 프로젝트 키 = 레포명 | docs/03, MR 템플릿 |

## Terre 요구 스택 ↔ 인프라 매핑
| 요구사항 | 인프라 대응 |
|---|---|
| Maplibre + OpenStreetMap 타일 | 프론트에서 직접 호출, 서버 구성 불필요. 출처 표기만 프론트에서 처리 |
| GeoJSON 레이어, 폴리곤 면적·교차 | PostGIS (ST_Area, ST_Intersection), 초기화 SQL에서 확장 활성화 |
| 행정구역 검색 | pg_trgm 확장 (부분 일치 검색) |
| CSV·PDF·Word·GeoJSON 업로드 | web nginx 32m, backend 30MB. `files` 볼륨(/data/uploads, /data/exports)을 backend·screening 이 공유 |
| 근거 파일 분석 | screening 서비스(FastAPI). 운영은 규칙 파서 또는 승인된 AI API, 개인 구독 금지 |
| PDF·Excel 내보내기, 스냅샷 고정 | backend 가 생성해 `/data/exports` 에 저장, nginx 타임아웃 300s. 비동기 생성은 팀 레포에서 추가 예정 |
| 이메일/비밀번호 + JWT, RBAC | JWT 는 HttpOnly 쿠키, HTTPS 면 COOKIE_SECURE=true. 역할 기업 담당자 / 컨설턴트 / 관리자 |
| Google Earth Engine (선택) | 서비스 계정 JSON 을 서버 secrets 로 마운트 (.env.example 주석) |

## 실제 코드 넣을 때
- `backend/`, `frontend/`, `screening/`, `scripts/` 의 코드는 담당자가 자기 브랜치에서 만들어 MR 로 올림 (Dockerfile·.dockerignore 는 이미 있음)
- API 경로는 `/api/v1/**` (web nginx 가 backend 로 프록시)
- 로컬 DB·Redis 는 `docker compose --env-file .env up -d db redis` (PostGIS 17 5440, Redis 6379)
