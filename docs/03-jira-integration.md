# 03. Jira 연동

전제: Jira Cloud (`ssafy.atlassian.net`), 프로젝트 키 **S15P31C107** (팀 폴더 안에 프로젝트 생성 시 키를 이걸로 지정).
키가 다르면 이 문서와 MR 템플릿의 키를 바꾼다.

## 1. Jira 프로젝트 준비
1. 팀 폴더에서 **프로젝트 만들기 → 스크럼** (팀 관리형)
2. 프로젝트 키: `S15P31C107`
3. 워크플로우 상태: `To Do → In Progress → In Review → Done`
   - 프로젝트 설정 → 보드 → 열 에서 `In Review` 열 추가
4. 에픽/스토리/태스크 구조 정하고, 스토리 포인트 필드 켜기 (SSAFY 기준: 1인 주당 40포인트)

## 2. Jira API 토큰 발급 (연동 담당자 계정)
https://id.atlassian.com/manage-profile/security/api-tokens → **Create API token** → 복사 보관

## 3. GitLab ↔ Jira 연결
GitLab 프로젝트 → **Settings → Integrations → Jira issues**

| 항목 | 값 |
|------|----|
| Enable integration | ✅ |
| Web URL | `https://ssafy.atlassian.net` |
| Jira API URL | 비워둠 |
| Authentication | Basic |
| Email or username | 연동 담당자 이메일 |
| API token | 위에서 발급한 토큰 |
| Trigger: Commit, Merge request | ✅ 둘 다 |
| Enable comments | ✅ (Standard) |
| Enable Jira transitions | ✅ Move to Done (또는 Custom transition ID) |
| Jira issue regex | 비워둠 (기본 `[A-Z][A-Z0-9_]+-\d+`) |
| Issue list: Enable Jira issues | ✅, Project keys: `S15P31C107` |

**Test settings → Save** 가 성공하면 끝. 이후 GitLab 좌측 메뉴 **Plan → Jira issues** 에서 Jira 이슈 목록이 보인다.

## 4. 동작 방식
- 커밋 메시지 / MR 제목·설명 / 브랜치명에 `S15P31C107-12` 가 있으면 Jira 이슈 **개발 패널**에 자동 표시
- MR 설명에 `Closes S15P31C107-12` 또는 `Resolves S15P31C107-12` → MR 머지 시 이슈가 Done 으로 전환
- Jira 이슈에 GitLab 커밋/MR 링크 코멘트 자동 등록

## 5. Jira 자동화 규칙 (선택, 프로젝트 설정 → 자동화)

| 트리거 | 동작 |
|--------|------|
| 브랜치 생성됨 (이슈 키 포함) | 이슈 → In Progress |
| MR(PR) 생성됨 | 이슈 → In Review |
| MR 머지됨 | 이슈 → Done |

> Jira Cloud 의 "브랜치/PR" 트리거는 **GitLab for Jira Cloud 앱**을 설치해야 동작한다.
> lab.ssafy.com 은 자체 호스팅이라 앱 연결이 막혀 있을 수 있다. 안 되면 3번의 GitLab 측 통합(커밋 키워드 기반)만으로 운영한다.

## 6. GitLab for Jira Cloud 앱 (가능하면)
1. Jira → 앱 → 앱 더 찾기 → "GitLab for Jira Cloud" 설치
2. GitLab 인스턴스 URL 에 `https://lab.ssafy.com` 입력 → 그룹 연결
3. 연결되면 Jira 이슈에 브랜치/MR/파이프라인 상태까지 실시간 표시 + 자동화 트리거 사용 가능
