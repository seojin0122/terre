# S15P31C107 인프라 구성 (GitLab CI/CD + Jira)

프로젝트: 자연자본 기반 해법 **Terre MVP** (땡스카본). 지도 → 진단 → 액션 → 보고서 흐름의 반응형 웹.

## 구성 요약
```
lab.ssafy.com (GitLab)                 ssafy.atlassian.net (Jira)
  S15P31C107 레포  ◄── Jira issues 통합 ──►  S15P31C107 프로젝트
      │  push / MR
      ▼
  GitLab CI (.gitlab-ci.yml)
   test → build(Docker 이미지 → GitLab Registry) → deploy(SSH)
      │
      ▼
  EC2 (Ubuntu, GitLab Runner + Docker Compose)
   nginx(443) ─► frontend(React + Maplibre, OSM 타일)
              └► backend(REST API 8080, JWT/RBAC, 업로드, PDF·Excel) ─► postgres(PostGIS), redis
```

## 파일 구조
```
.gitlab-ci.yml                 CI/CD 파이프라인
docker-compose.yml             서버 운영 compose (nginx, frontend, backend, PostGIS, Redis)
docker-compose.local.yml       로컬 개발용 (PostGIS, Redis만)
.env.example                   서버 .env 템플릿
backend/Dockerfile             Spring Boot 멀티스테이지 빌드
frontend/Dockerfile, nginx.conf  React(Vite) 빌드 + 정적 서빙
docker/nginx/default.conf      리버스 프록시 (HTTPS, 업로드 100MB)
docker/postgres/init/          PostGIS 확장 초기화 SQL
.gitlab/merge_request_templates/Default.md   MR 템플릿
.gitmessage                    커밋 메시지 템플릿
scripts/githooks/              commit-msg(커밋 형식), pre-push(브랜치 이름) 검사 훅
scripts/setup-server.sh        서버 최초 세팅
scripts/install-runner.sh      GitLab Runner 설치/등록
scripts/backup-db.sh           PostgreSQL 일일 백업
docs/01~05                     단계별 설정 가이드
docs/팀원 가이드.md, docs/인프라 구성 현황.md
```

## 팀원은 여기부터
- [docs/팀원 가이드.md](docs/팀원%20가이드.md) — 클론, 처음 설정, 작업 흐름, 로컬 실행
- [docs/04-branch-convention.md](docs/04-branch-convention.md) — **협업 규칙 원본** (브랜치 · 커밋 · MR · 그래프)
- AI 도구를 쓴다면 [AGENTS.md](AGENTS.md) (Claude Code 는 CLAUDE.md 로 자동 연결)

## 작업 순서 (체크리스트)
- [x] GitLab 레포 설정 (보호 브랜치, 머지 규칙) → [docs/01](docs/01-gitlab-setup.md)
- [x] Jira 통합 (커밋·MR 연결, 머지 시 자동 완료 검증) → [docs/03](docs/03-jira-integration.md)
- [x] 팀 협업 규칙 정리 → [docs/04](docs/04-branch-convention.md)
- [x] 커밋·브랜치 이름 검사 훅, 로컬 개발 compose
- [ ] **서버 세팅 + Runner 등록** → [docs/02](docs/02-runner-setup.md)
- [ ] CI/CD Variables 입력 (EC2_HOST, EC2_USER, EC2_SSH_KEY, VITE_API_BASE_URL, CI_RUNNER_READY)
- [ ] 서버 `~/app/.env` 작성, 도메인/인증서, DB 백업 cron
- [ ] "Pipelines must succeed" 재활성화 후 파이프라인 end-to-end 확인 → [docs/05](docs/05-deploy-flow.md)

## 가정한 것 (다르면 수정 필요)
| 항목 | 가정 | 바꿀 곳 |
|------|------|---------|
| 백엔드 | Spring Boot 3 / Java 17 / Gradle (명세상 언어 자율. Node/Python 선택 시 Dockerfile·CI test job만 교체) | backend/Dockerfile, .gitlab-ci.yml backend-* |
| 프론트 | React + Vite (npm) + Maplibre, 빌드 산출물 `dist/` | frontend/Dockerfile, .gitlab-ci.yml frontend-* |
| DB | PostgreSQL 16 + PostGIS 3.4 (확정, 명세 요구) + Redis 7 | docker-compose.yml, .env.example, docker/postgres/init |
| 레포 구조 | 모노레포 (backend/, frontend/) | 분리 시 레포마다 .gitlab-ci.yml 복사 후 해당 job만 남김 |
| 서버 | EC2 Ubuntu 1대, ubuntu 유저 | CI Variables |
| Jira | Cloud, 프로젝트 키 = 레포명 | docs/03, MR 템플릿 |

## Terre 요구 스택 ↔ 인프라 매핑
| 요구사항 | 인프라 대응 |
|---|---|
| Maplibre + OpenStreetMap 타일 | 프론트에서 직접 호출, 서버 구성 불필요. 출처 표기만 프론트에서 처리 |
| GeoJSON 레이어, 폴리곤 면적·교차 | PostGIS (ST_Area, ST_Intersection), 초기화 SQL에서 확장 활성화 |
| 행정구역 검색 | pg_trgm 확장 (부분 일치 검색) |
| CSV·PDF·Word·GeoJSON 업로드 | nginx 100MB 허용, backend `uploads` 볼륨 |
| PDF·Excel 비동기 생성, 스냅샷 고정 | Redis 작업 큐 + `exports` 볼륨, nginx 타임아웃 300s |
| 이메일/비밀번호 + JWT, RBAC | 환경변수 JWT_SECRET 등, 역할 COMPANY / CONSULTANT / ADMIN |
| Google Earth Engine (선택) | 서비스 계정 JSON 을 서버 secrets 로 마운트 (.env.example 주석) |

## 실제 코드 넣을 때
- `backend/` 에 Spring 프로젝트 루트(gradlew, build.gradle, src) 그대로 복사
- `frontend/` 에 Vite 프로젝트 루트(package.json, src) 그대로 복사
- API 경로를 `/api/**` 로 통일 (nginx 프록시 기준)
- 로컬 DB 는 `docker compose -f docker-compose.local.yml up -d` (PostGIS 5432, Redis 6379)
