# 01. GitLab 레포 생성 및 설정

## 1. 프로젝트 생성
1. lab.ssafy.com 로그인 → 팀 그룹(예: `s15-xxx`)으로 이동
2. **New project → Create blank project**
   - Project name: `S15P31C107`
   - Visibility: Private
   - "Initialize repository with a README" 체크 해제 (이 폴더 내용을 그대로 올릴 것)
3. 생성 후 그룹 경로 메모 (레지스트리 경로 `lab.ssafy.com:5050/<그룹>/S15P31C107` 에 사용)

## 2. 초기 푸시
```bash
cd "infra CI-CD-jira-연동"
git init -b main
git add .
git commit -m "chore: 초기 인프라 구성 (CI/CD, Docker, 문서)"
git remote add origin https://lab.ssafy.com/<그룹경로>/S15P31C107.git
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
- Merge checks: ✅ Pipelines must succeed, ✅ All threads must be resolved
- Approvals: 최소 1명 (Settings → Merge request approvals)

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

## 7. 파이프라인 확인
develop 에 푸시하면 **Build → Pipelines** 에서 test → build → deploy-dev 순으로 실행되는지 확인.
main 은 deploy-prod 가 수동(▶ 버튼) 이다.
