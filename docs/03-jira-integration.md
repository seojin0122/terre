# 03. Jira 연동

## 확정 정보 (2026-10-12 API로 확인)
| 항목 | 값 |
|------|----|
| Jira | https://ssafy.atlassian.net |
| 프로젝트 | THANKS CARBON (키 `S15P31C107`, ID 23863, 회사 관리형 스크럼) |
| 보드 | S15P31C107 보드 (ID 16645), 추정: Story Points |
| 상태 | 해야 할 일(10000) → 진행 중(3) → 완료(10001) |
| 전환 ID | 11 해야 할 일 / 21 진행 중 / 31 완료 |
| 연동 계정 | feyoun72@naver.com (박한수) |
| GitLab 통합 | **적용 완료** (프로젝트 1456613, 상속 해제, 커밋/MR 트리거, 전환 ID 31) |
| 첫 이슈 | S15P31C107-1 [INFRA] GitLab CI/CD 및 Jira 연동 환경 구성 |

프로젝트 관리자 권한(ADMINISTER_PROJECTS)이 없어 `In Review` 열/상태 추가는 불가. 필요하면 프로젝트 리드(서진)에게 요청.

## 1. Jira 프로젝트 준비
1. 팀 폴더에서 **프로젝트 만들기 → 스크럼** (팀 관리형)
2. 프로젝트 키: `S15P31C107`
3. 워크플로우 상태: 현재 `해야 할 일 → 진행 중 → 완료` 3단계. `In Review` 는 관리자 권한 필요 (선택)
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
| Enable Jira transitions | ✅ Custom transition ID: `31` (완료) |
| Jira issue regex | 비워둠 (기본 `[A-Z][A-Z0-9_]+-\d+`) |
| Issue list: Enable Jira issues | ✅, Project keys: `S15P31C107` |

**Test settings → Save** 가 성공하면 끝. (API 로 이미 적용됨, 화면에서 확인만 하면 된다) 이후 GitLab 좌측 메뉴 **Plan → Jira issues** 에서 Jira 이슈 목록이 보인다.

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
