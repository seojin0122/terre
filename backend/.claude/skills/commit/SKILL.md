---
name: commit
description: 백엔드 변경을 팀 커밋 규칙(Conventional Commits + Jira 키)에 맞춰 커밋해요. 사용자가 "커밋해줘", "/commit" 처럼 커밋을 요청할 때 써요.
---

# 커밋

규칙 원본은 팀 저장소 `docs/04-branch-convention.md` (3·4절). 규칙이 바뀌었을 수 있으니 의심되면 다시 읽어요.

## 순서

1. **위치·브랜치 확인**: 팀 저장소(S15P31C107)에서만 해요. `git branch --show-current` 가 `main`·`develop` 이면 멈춰요(직접 push 금지, 브랜치부터).
   - 브랜치 이름: `<type>/S15P31C107-<번호>-<짧은-설명>` (설명은 영어 소문자·숫자·하이픈)
   - 브랜치는 최신 `develop` 에서 만들고, 다른 작업 브랜치 위에 만들지 않아요.
2. **Jira 이슈 키 확인**: 브랜치 이름에서 `S15P31C107-<번호>` 를 찾아요. 없으면 추측하지 말고 사용자에게 물어요. 이슈가 아직 없으면 Jira 규칙(04 의 6절)대로 만들자고 제안해요(요약 `[BE] 내용`, 설명은 목적·할 일·완료 조건).
3. **테스트**: `cd backend && ./gradlew test` 통과. 실패하면 커밋하지 않고 내용을 보여 줘요. 하네스·문서만 바꿨으면 생략하고 그렇게 말해요.
4. **변경 보기**: `git status`, `git diff`. 아래는 스테이징하지 않고 사용자에게 알려요.
   - `.env`, 키·비밀번호가 든 파일, `data/company`, `data/raw`, `data/tiles`, `uploads`, `exports`
   - 이미 적용된 `db/migration/V*.sql` 수정 (새 파일은 괜찮아요)
   - 남의 담당 폴더(`frontend`, `screening`, `infra` 등) 변경
5. **쪼개기**: 한 커밋은 한 가지 변경만. 파일을 지정해 `git add` (`-A` 금지). 커밋 개수는 제한하지 않아요(의미 단위로 나눠요).
6. **메시지**:
   ```
   <type>(<scope>): <subject> (S15P31C107-<번호>)

   <body: 무엇을·왜 (선택)>

   <footer: Closes S15P31C107-N / BREAKING CHANGE: (선택)>
   ```
   - type: feat fix docs style refactor perf test build ci chore revert infra (소문자)
   - scope 는 선택(소문자, 예: `auth`, `map`, `backend`), subject 는 한국어 50자 이내·마침표 없음·끝에 이슈 키
   - "수정", "wip" 같은 메시지 금지
   - 저장소에 `core.hooksPath=scripts/githooks` 가 설정돼 있으면 `commit-msg` 훅이 형식을 검사해요. 실패하면 `--no-verify` 로 넘기지 말고 메시지를 고쳐요.
7. **결과 보이기**: `git log -1 --stat`.

## 하지 않는 것

- push·MR 생성·머지·저장소 설정 변경은 사용자가 명시적으로 시킬 때만 해요(commit 까지가 기본).
- `develop` 이나 다른 브랜치를 작업 브랜치에 merge 하지 않아요. 최신화는 `git pull --rebase origin develop`.
- `git config user.name` 이 실명인지 확인해요(기여 통계가 한 사람으로 모이도록). 아니면 사용자에게 알려요.
