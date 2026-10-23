# 04. 협업 규칙 (브랜치 · 커밋 · MR · 그래프)

팀 규칙은 **이 문서 하나만** 원본이에요. 다른 문서에는 규칙을 다시 적지 않고 여기로 링크만 걸어요.
규칙을 바꾸고 싶으면 팀장(하서진)과 먼저 이야기하고, 이 문서를 고치는 MR 로 바꿔요.

## 1. 목표: 읽기 쉬운 그래프

```
main     ●─────────────────────────────●v0.1-mvp──────●v1.0
          \                           /              /
develop    ●──●─────●─────●─────●────●──────●───────●
               \   / \   / \   /       \   /
                ●─●   ●─●   ●─●         ●─●
              (MR 1) (MR 2) (MR 3)     (버그 수정)
```

- develop 은 곧은 한 줄, MR 하나는 develop 옆의 고리 하나예요.
- 고리는 항상 develop 끝에 차례로 붙고, 서로 엇갈리지 않아요.
- main 은 마일스톤에서만 develop 을 받아요.

## 2. 브랜치

| 브랜치 | 용도 |
|---|---|
| `main` | 마일스톤 결과(기능 동결 11/13, 최종 발표 11/18). 태그를 붙여요 |
| `develop` | 통합 브랜치. 모든 작업 MR 의 대상 |
| `feature/*` `fix/*` `refactor/*` `docs/*` `chore/*` `ci/*` `test/*` `infra/*` | 작업 브랜치. develop 에서 만들고 develop 으로 MR |

- `main`·`develop` 에는 직접 push 하지 않아요(GitLab 이 막아요).
- hotfix 브랜치는 쓰지 않아요. 고칠 게 있으면 `fix/*` 로 develop 에 넣고 다음 마일스톤에 main 으로 가요.

### 이름

```
<type>/S15P31C107-<이슈번호>-<짧은-설명>
feature/S15P31C107-12-login-api
fix/S15P31C107-30-cors-error
infra/S15P31C107-37-compose-healthcheck
```

- Jira 이슈 키가 있어야 Jira 개발 패널에 연결돼요.
- 설명은 영어 소문자·숫자·하이픈으로 짧게 써요.

## 3. 그래프를 지키는 규칙 (가장 중요)

1. **Jira 작업 1개 = 브랜치 1개 = MR 1개**
2. **브랜치는 항상 최신 develop 에서 만들어요.** 다른 작업 브랜치 위에 만들지 않아요.
3. **내 브랜치에 develop 이나 다른 브랜치를 merge 하지 않아요.**
   - 최신 develop 을 따라가야 하면 MR 화면의 **Rebase** 버튼을 누르거나 `git pull --rebase origin develop` 후 `git push --force-with-lease` 해요.
   - 브랜치끼리 merge 하면 그래프에 대각선이 생기고, MR 에 다른 사람 변경이 딸려 들어가요.
4. **앞 작업이 꼭 필요하면 그 MR 이 머지된 뒤에** 최신 develop 에서 다음 브랜치를 만들어요. 서로 기대는 MR 을 동시에 여러 개 걸지 않아요.
5. **브랜치는 1~3일 안에 MR 로 올려요.** 오래 살수록 충돌이 커져요. 작업이 크면 Jira 작업을 나눠요.
6. **MR 하나에 커밋은 2~5개, 의미 단위로.** "수정", "wip" 같은 커밋은 MR 전에 정리하고, 정리가 어려우면 머지할 때 Squash 를 체크해요.
   - **이성훈은 Squash 를 쓰지 않아요.** 이성훈의 MR 은 만들 때 Squash 를 켜지 않고, 머지할 때도 체크하지 않아요(머지는 리뷰어가 하므로 MR 설명에 "Squash 하지 말고 머지해 주세요"를 적어요). 그래서 커밋 2~5개 규칙은 **MR 을 올리기 전에** 로컬에서 의미 단위로 정리해(`git rebase` 등) 지켜요. 올리기 전 원래 이력은 백업 브랜치에 남겨요. 이미 머지된 MR 의 이력은 되돌리지 않아요(`develop` 은 강제 push 금지).
7. **main 은 마일스톤에만** develop 을 받고 태그를 붙여요: 11/13 `v0.1-mvp`, 11/18 `v1.0`.

## 4. 커밋 메시지 (Conventional Commits)

```
<type>(<scope>): <subject> (S15P31C107-<번호>)

<body>

<footer>
```

예시:
```
feat(auth): 소셜 로그인 API 구현 (S15P31C107-12)
fix(cors): 허용 도메인에 운영 주소 추가 (S15P31C107-30)
docs: 배포 가이드 보강 (S15P31C107-5)
infra(compose): backend healthcheck 추가 (S15P31C107-37)
```

| type | 용도 |
|------|------|
| feat | 새 기능 |
| fix | 버그 수정 |
| docs | 문서만 변경 |
| style | 포맷팅 등 동작에 영향 없는 변경 |
| refactor | 기능 변경 없는 구조 개선 |
| perf | 성능 개선 |
| test | 테스트 추가·수정 |
| build | 빌드·의존성 변경 (gradle, package.json) |
| ci | CI/CD 설정 변경 (.gitlab-ci.yml, Dockerfile) |
| infra | 서버·배포 구성 변경 (docker-compose, nginx, 서버 스크립트, 백업) |
| chore | 그 외 잡무 (설정 파일, .gitignore 등) |
| revert | 이전 커밋 되돌리기 |

- type 은 위 12개, 소문자 영문. scope 는 선택(소문자)
- subject 는 50자 이내, 마침표 없이, 끝에 Jira 이슈 키
- body 는 선택. 무엇을·왜 바꿨는지
- footer 는 선택. `Closes S15P31C107-N` 또는 `BREAKING CHANGE: 설명`
- 한 커밋에는 한 가지 변경만 담아요.

## 5. MR

1. **제목:** `[FE|BE|AI|DB|INFRA|DOCS] 내용 (S15P31C107-<번호>)`
2. **설명:** 템플릿(`.gitlab/merge_request_templates/Default.md`)을 채우고, 끝에 `Closes S15P31C107-<번호>` 를 넣으면 머지 때 Jira 가 완료로 바뀌어요.
3. **리뷰어:** 하서진(팀장). 팀장이 올린 MR 은 다른 팀원 1명.
4. **머지 조건:** 리뷰어 승인 1명 + 댓글 모두 해결 + 최신 develop 위로 Rebase 된 상태
5. **머지 버튼은 리뷰어가 눌러요.** 내가 올린 MR 을 내가 머지하지 않아요.
6. 머지되면 작업 브랜치는 자동으로 지워져요.

## 6. Jira

| 항목 | 규칙 |
|---|---|
| 업무 유형 | **에픽** = 큰 덩어리(지도 · 진단 · 액션 · 보고서 · 공통 · 인프라) / **작업** = 브랜치 1개 크기(1~3일) / **버그** |
| 요약 | MR 제목과 같은 형식 `[FE|BE|AI|DB|INFRA|DOCS] 내용` |
| 설명 | 아래 세 줄 양식 (목적 · 할 일 · 완료 조건) |
| 담당자 | 1명 필수 |
| 상위 항목 | 작업·버그는 에픽에 연결 |
| 스토리 포인트 | 피보나치 수 **1 · 2 · 3 · 5 · 8 · 13 · 21** 중에서 골라요. 1점 ≈ 1시간으로 어림한 뒤 가까운 큰 수로 올려요(예: 4시간 → 5점, 10시간 → 13점). 21점(약 3일)을 넘으면 작업을 나눠요. 1인 주당 합계 약 40점 |
| 스프린트 | 1주 단위, 이름은 SSAFY 주차로 `N주차 스프린트`(예: 3주차 스프린트). 월요일에 그 주에 할 작업을 넣고 시작. 작업은 백로그에 미리 만들어 둘 수 있고, 시작하기 전에 그 주 스프린트로 옮겨요 |
| 상태 | 해야 할 일 → **진행 중**(브랜치 만들 때 직접 옮기기) → **완료**(MR 머지 때 `Closes` 로 자동) |

### 작업 설명 양식

```
목적: 왜 하는지 (한 줄)
할 일:
- 무엇을 만들거나 바꾸는지
완료 조건:
- 무엇이 되면 끝인지 (리뷰어가 MR 에서 확인할 수 있게)
```

- 리뷰어는 MR 을 볼 때 이슈의 **완료 조건**으로 머지 여부를 판단해요.
- 작업이 3일보다 크면 작업을 나눠요. 그래야 브랜치와 MR 도 작아져요.
- GitLab 과 연결돼 있어서 브랜치·커밋·MR 에 이슈 키를 쓰면 Jira 이슈에 댓글과 링크가 자동으로 남아요. 키가 없으면 아무것도 이어지지 않아요.

## 7. main 반영과 태그

- 마일스톤 때 팀장이 `develop → main` MR 을 만들고 머지해요.
- 머지 뒤 main 에 태그를 붙여요: `v0.1-mvp`(11/13 기능 동결), `v1.0`(11/18 최종 발표).

## 8. 저장소 설정 (참고)

| 설정 | 값 |
|---|---|
| Merge method | Merge commit with semi-linear history (develop 끝에 Rebase 해야 머지 가능) |
| Squash | Allow (기본 꺼짐, 필요할 때만 체크) |
| Merge checks | 댓글 모두 해결 필수. "Pipelines must succeed" 는 Runner 등록 후 켬 |
| 머지 후 작업 브랜치 삭제 | 기본 켬 |
| 보호 브랜치 | main·develop 직접 push 금지, 강제 push 금지 |

- 저장소 설정과 이 규칙은 팀장과 상의한 뒤 팀 채널에 공유하고 바꿔요.

## 9. AI(Claude Code · Codex 등)와 함께 일할 때

- 저장소의 `AGENTS.md` 를 먼저 읽게 해요(Claude Code 는 `CLAUDE.md` 로 자동으로 읽어요).
- AI 도 이 문서의 규칙을 그대로 따라요. 특히 브랜치끼리 merge 하지 않기, 최신 develop 에서 브랜치 만들기.
- commit 까지는 맡겨도 되지만, push 와 MR 머지는 사람이 확인하고 해요.
- 과제 명세서·멘토링 자료 원문과 회사가 준 자료는 AI 에 올리지 않아요(보안서약).

## 10. 처음 한 번 하는 설정

```bash
git config user.name "실명"                          # 예: 하서진 (그래프·기여 통계가 한 사람으로 모여요)
git config user.email "GitLab 계정 이메일"
git config core.hooksPath scripts/githooks          # 커밋 메시지 자동 검사
git config commit.template .gitmessage              # 커밋 형식 템플릿
```

- `scripts/githooks/commit-msg` 훅이 커밋 형식과 Jira 키를 검사해요.
- `scripts/githooks/pre-push` 훅이 push 할 때 브랜치 이름 형식(2절)을 검사해요.
