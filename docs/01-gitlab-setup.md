# 01. GitLab 레포 생성 및 설정

## 1. 프로젝트 (SSAFY가 미리 생성해 둠)
- 경로: https://lab.ssafy.com/s15-final/S15P31C107  (Project ID 1456613)
- Container Registry 경로: `lab.ssafy.com:5050/s15-final/s15p31c107`
- 팀원은 Developer 로 자동 등록돼 있는지 Manage → Members 에서 확인

## 2. 초기 푸시
```bash
cd "infra CI-CD-jira-연동"
git init -b main
git add .
git commit -m "chore: 초기 인프라 구성 (CI/CD, Docker, 문서)"
git remote add origin https://lab.ssafy.com/s15-final/S15P31C107.git
git push -u origin main
git checkout -b develop && git push -u origin develop
```

## 3. 기본 브랜치 / 보호 브랜치
**Settings → Repository**
- Default branch: `develop`
- Protected branches:

| Branch   | Allowed to merge         | Allowed to push | Force push |
|----------|--------------------------|-----------------|------------|
| main     | Maintainers              | No one          | 비허용     |
| develop  | Developers + Maintainers | No one          | 비허용     |

## 4. Merge Request 설정
**Settings → Merge requests**
- Merge method: **Merge commit** (히스토리 추적 쉬움) 또는 Squash
- Squash commits: Encourage
- Merge checks: ✅ All threads must be resolved (적용됨)
  - "Pipelines must succeed" 는 Runner 등록 후 켤 것. 켜져 있으면 파이프라인이 없어도 머지가 막힘(ci_must_pass)
- Approvals 규칙은 GitLab 무료 버전이라 사용 불가 → MR 템플릿 체크리스트로 리뷰어 1명 승인 받기 (팀 규칙)

## 5. 팀원 초대
**Manage → Members**: 팀원 전원 Developer, 인프라 담당(본인)과 팀장 Maintainer

## 6. CI/CD Variables
**Settings → CI/CD → Variables** (모두 Masked, Protected 체크 시 main/develop 에서만 사용 가능)

| Key                 | 값                                  | 비고 |
|---------------------|-------------------------------------|------|
| `EC2_HOST`          | EC2 퍼블릭 IP 또는 도메인           |      |
| `EC2_USER`          | `ubuntu`                            |      |
| `EC2_SSH_KEY`       | pem 파일 전체 내용                  | 여러 줄이라 Masked 불가 → Visibility: Hidden |
| `VITE_API_BASE_URL` | `https://도메인/api`                | 프론트 빌드 인자 |

`CI_REGISTRY*` 변수는 GitLab이 자동 제공한다. Container Registry 가 켜져 있어야 한다:
Settings → General → Visibility, project features → Container registry ON

## 7. 현재 적용 상태 (2026-10-12, API로 설정 완료)
- 기본 브랜치 develop, main/develop 보호(직접 push 불가, MR 만 허용)
- main 머지: Maintainers / develop 머지: Developers 이상
- Squash 기본 ON, 머지 후 소스 브랜치 자동 삭제, Container Registry ON
- 미완료: Runner 등록, CI/CD Variables, Jira 통합

## 8. 파이프라인 확인
develop 에 푸시하면 **Build → Pipelines** 에서 test → build → deploy-dev 순으로 실행되는지 확인.
main 은 deploy-prod 가 수동(▶ 버튼) 이다.
