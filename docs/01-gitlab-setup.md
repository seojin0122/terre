# 01. GitLab 레포 생성 및 설정

## 1. 프로젝트 (SSAFY가 미리 생성해 둠)
- 경로: https://lab.ssafy.com/s15-final/S15P31C107  (Project ID 1456613)
- Container Registry 경로: `lab.ssafy.com:5050/s15-final/s15p31c107`
- 팀원 6명은 SSAFY 연구팀이 Maintainer 로 등록해 둠 (Manage → Members). 권한은 바꾸지 않고, 머지는 [04. 협업 규칙](04-branch-convention.md)대로 리뷰어가 해요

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
- Merge method: **Merge commit with semi-linear history** (develop 끝에 Rebase 된 MR 만 머지 → 그래프가 엇갈리지 않음)
- Squash commits: **Allow** (기본 꺼짐, 필요할 때만 체크 → 각자 커밋 기록 유지)
- Merge checks: ✅ All threads must be resolved
  - "Pipelines must succeed" 는 Runner 등록 후 켤 것. 켜져 있으면 파이프라인이 없어도 머지가 막힘(ci_must_pass)
- Approvals 규칙은 GitLab 무료 버전이라 강제 불가 → 리뷰어 1명 승인 후 리뷰어가 머지 (팀 규칙, [04](04-branch-convention.md))
- Merge commit message template: 첫 줄을 MR 제목으로 (그래프에 기능 이름이 보이게)
  ```
  %{title}

  Merge branch '%{source_branch}' into '%{target_branch}'
  See merge request %{reference}
  ```

## 5. 팀원 초대
**Manage → Members**: SSAFY 연구팀이 팀원 전원을 Maintainer 로 등록해 둠 (그대로 둠)

## 6. CI/CD Variables
**Settings → CI/CD → Variables** (모두 Masked, Protected 체크 시 main/develop 에서만 사용 가능)

| Key                 | 값                                  | 비고 |
|---------------------|-------------------------------------|------|
| `EC2_HOST`          | EC2 퍼블릭 IP 또는 도메인           |      |
| `EC2_USER`          | `ubuntu`                            |      |
| `EC2_SSH_KEY`       | **CI 전용 개인키** 전체 내용 (아래 생성 절차) | 여러 줄이라 Masked 불가 → Visibility: Hidden |
| `CI_RUNNER_READY`   | `true`                              | Runner 등록 후에만 추가. 없으면 파이프라인 미생성 |
| `VITE_API_BASE_URL` | `https://도메인/api`                | 프론트 빌드 인자 |

### CI 전용 SSH 키 (개인 pem 대신)
로컬에서 키를 만들고 공개키만 서버에 등록한다. 개인 pem 을 GitLab 에 올리지 않기 위함.
```bash
ssh-keygen -t ed25519 -C "gitlab-ci-deploy" -f ci_deploy_key -N ""
ssh -i key.pem ubuntu@<EC2_IP> 'mkdir -p ~/.ssh && cat >> ~/.ssh/authorized_keys' < ci_deploy_key.pub
# ci_deploy_key (개인키) 내용을 EC2_SSH_KEY 변수에 붙여넣고 로컬 파일은 삭제
```

`CI_REGISTRY*` 변수는 GitLab이 자동 제공한다. Container Registry 가 켜져 있어야 한다:
Settings → General → Visibility, project features → Container registry ON

## 7. 현재 적용 상태 (2026-10-12, API로 설정 완료)
- 기본 브랜치 develop, main/develop 보호(직접 push 불가, MR 만 허용)
- main 머지: Maintainers / develop 머지: Developers 이상
- 머지 후 소스 브랜치 자동 삭제, Container Registry ON (이미지 정리: 최신 10개 유지, 30일 지난 것 삭제)
- (2026-10-13 팀장 변경) Merge method semi-linear(rebase_merge), Squash Allow(기본 꺼짐)
- Squash 커밋 메시지 템플릿: 첫 커밋 메시지 사용 (`%{first_multiline_commit}`) → MR 제목이 커밋 이력에 들어가지 않음
- Jira 통합 적용 완료 ([03](03-jira-integration.md))
- 미완료: Runner 등록, CI/CD Variables, "Pipelines must succeed" 재활성화

## 8. 파이프라인 확인
develop 에 푸시하면 **Build → Pipelines** 에서 test → build → deploy-dev 순으로 실행되는지 확인.
main 은 deploy-prod 가 수동(▶ 버튼) 이다.
