---
name: mr
description: 백엔드 작업 브랜치의 GitLab MR 제목과 설명을 팀 템플릿에 맞춰 만들어 develop 으로 올려요. 사용자가 "MR 올려줘", "/mr" 처럼 요청할 때 써요.
---

# MR 만들기

규칙 원본은 팀 저장소 `docs/04-branch-convention.md` (3·5·6절). 템플릿은 `.gitlab/merge_request_templates/Default.md`.

## 순서

1. **위치 확인**: 팀 저장소의 자기 작업 브랜치(`<type>/S15P31C107-<번호>-...`)에서만 해요. `main`·`develop` 이면 멈춰요. 대상은 항상 `develop`.
2. **이슈 키**: 브랜치 이름에서 `S15P31C107-<번호>` 를 찾아요. 없으면 사용자에게 물어요. Jira 작업 1개 = 브랜치 1개 = MR 1개.
3. **정리 확인**:
   - `git fetch origin` 후 `git log origin/develop..HEAD --oneline` 로 커밋이 2~5개, 의미 단위인지 봐요. "수정"·"wip" 같은 커밋이 있으면 정리(또는 머지 때 Squash)를 제안해요.
   - `git merge-base --is-ancestor origin/develop HEAD` 로 최신 develop 위인지 확인해요. 아니면 `git pull --rebase origin develop` 후 `git push --force-with-lease` 가 필요하다고 알려요(merge 금지).
   - 남의 담당 폴더 변경이 섞여 있으면 알려요.
4. **테스트**: `cd backend && ./gradlew test` (DB 가 켜져 있으면 `integrationTest` 도). 돌리지 못한 건 "못 돌림"이라고 사실대로 적어요.
5. **제목**: `[FE|BE|AI|DB|INFRA|DOCS] 내용 (S15P31C107-<번호>)` — 백엔드는 `[BE]`.
6. **설명**: `.gitlab/merge_request_templates/Default.md` 양식을 채워요.
   - 관련 이슈: `- S15P31C107-<번호>`
   - 변경 내용: 요약. API 가 바뀌면 주소·요청·응답 변화(프론트가 맞춰야 하면 명시), 새 마이그레이션이 있으면 번호와 기존 데이터 영향
   - 테스트 방법: 실행한 명령과 결과
   - 체크리스트 항목을 실제 상태대로 체크
   - 끝에 `Closes S15P31C107-<번호>` (주석 해제) — 머지 때 Jira 가 완료로 바뀌어요
   - 리뷰어가 볼 곳(권한·SQL·트랜잭션)을 적어요. 키·비밀번호·회사 자료 내용은 넣지 않아요.
7. **리뷰어**: 하서진(팀장). 팀장이 올린 MR 이면 다른 팀원 1명.
8. **올리기**: push 와 MR 생성은 바깥에 보이는 동작이라 **제목·설명을 보여 주고 사용자 확인을 받은 뒤에** 해요. `glab` 이 없으면 제목·설명 텍스트를 줘서 GitLab 에서 만들게 해요. 만든 MR 링크를 알려 줘요.

## 하지 않는 것

- 머지 버튼은 리뷰어가 눌러요. 내 MR 을 내가 머지하지 않아요.
- `develop`·다른 브랜치를 작업 브랜치에 merge 하지 않아요.
- 머지 조건: 리뷰어 승인 1명 + 댓글 모두 해결 + 최신 develop 위로 Rebase 된 상태.
