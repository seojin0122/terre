# S15P31C107 인프라 구성 (GitLab CI/CD + Jira)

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
   nginx(443) ─► frontend(React)  /
              └► backend(Spring Boot 8080) ─► mysql, redis
```

## 파일 구조
```
.gitlab-ci.yml                 CI/CD 파이프라인
docker-compose.yml             EC2 운영 compose
.env.example                   EC2 .env 템플릿
backend/Dockerfile             Spring Boot 멀티스테이지 빌드
frontend/Dockerfile, nginx.conf  React(Vite) 빌드 + 정적 서빙
docker/nginx/default.conf      리버스 프록시 (HTTPS)
.gitlab/merge_request_templates/Default.md   MR 템플릿 (Jira 키 포함)
scripts/setup-server.sh        EC2 최초 세팅
scripts/install-runner.sh      GitLab Runner 설치/등록
docs/01~05                     단계별 설정 가이드
```

## 작업 순서 (체크리스트)
- [ ] **GitLab 레포 생성** → [docs/01](docs/01-gitlab-setup.md)
- [ ] 이 폴더 초기 푸시 (main, develop)
- [ ] 보호 브랜치 / MR 승인 규칙 / 팀원 초대
- [ ] **EC2 세팅 + Runner 등록** → [docs/02](docs/02-runner-setup.md)
- [ ] CI/CD Variables 입력 (EC2_HOST, EC2_USER, EC2_SSH_KEY, VITE_API_BASE_URL)
- [ ] EC2 `~/app/.env` 작성, 도메인/인증서
- [ ] **Jira 프로젝트 생성(키 S15P31C107) + GitLab 통합** → [docs/03](docs/03-jira-integration.md)
- [ ] 팀 컨벤션 공유 → [docs/04](docs/04-branch-convention.md)
- [ ] develop 푸시로 파이프라인 end-to-end 확인 → [docs/05](docs/05-deploy-flow.md)

## 가정한 것 (다르면 수정 필요)
| 항목 | 가정 | 바꿀 곳 |
|------|------|---------|
| 백엔드 | Spring Boot 3 / Java 17 / Gradle | backend/Dockerfile, .gitlab-ci.yml backend-* |
| 프론트 | React + Vite (npm), 빌드 산출물 `dist/` | frontend/Dockerfile, .gitlab-ci.yml frontend-* |
| DB | MySQL 8 + Redis | docker-compose.yml, .env.example |
| 레포 구조 | 모노레포 (backend/, frontend/) | 분리 시 레포마다 .gitlab-ci.yml 복사 후 해당 job만 남김 |
| 서버 | EC2 Ubuntu 1대, ubuntu 유저 | CI Variables |
| Jira | Cloud, 프로젝트 키 = 레포명 | docs/03, MR 템플릿 |

## 실제 코드 넣을 때
- `backend/` 에 Spring 프로젝트 루트(gradlew, build.gradle, src) 그대로 복사
- `frontend/` 에 Vite 프로젝트 루트(package.json, src) 그대로 복사
- API 경로를 `/api/**` 로 통일 (nginx 프록시 기준)
