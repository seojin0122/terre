# 04. 브랜치 / 커밋 컨벤션

## 브랜치 전략 (Git Flow 간소화)
```
main      ← 운영 배포 (수동 승인)
develop   ← 통합 브랜치, 자동 배포(dev)
feature/* ← 기능 개발 (develop 에서 분기, develop 으로 MR)
fix/*     ← 버그 수정
hotfix/*  ← 운영 긴급 수정 (main 에서 분기, main + develop 양쪽 머지)
```

## 브랜치 이름
```
<type>/<JIRA-KEY>-<짧은-설명>
feature/S15P31C107-12-login-api
fix/S15P31C107-30-cors-error
```
Jira 이슈 키가 반드시 들어가야 Jira 개발 패널에 연결된다.

## 커밋 메시지 (Conventional Commits 표준)

형식:
```
<type>(<scope>): <subject> (<JIRA-KEY>)

<body>

<footer>
```

예시:
```
feat(auth): 소셜 로그인 API 구현 (S15P31C107-12)
fix(cors): 허용 도메인에 운영 주소 추가 (S15P31C107-30)
docs: 배포 가이드 보강 (S15P31C107-5)
ci: develop 브랜치 자동 배포 job 추가 (S15P31C107-1)
```

### type (필수)
| type | 용도 |
|------|------|
| feat | 새 기능 |
| fix | 버그 수정 |
| docs | 문서만 변경 |
| style | 포맷팅, 세미콜론 등 코드 동작에 영향 없는 변경 |
| refactor | 기능 변경 없는 코드 구조 개선 |
| perf | 성능 개선 |
| test | 테스트 추가·수정 |
| build | 빌드 시스템, 의존성 변경 (gradle, package.json) |
| ci | CI/CD 설정 변경 (.gitlab-ci.yml, Dockerfile) |
| chore | 그 외 잡무 (설정 파일, .gitignore 등) |
| revert | 이전 커밋 되돌리기 |

### 규칙
- type은 소문자, 영문. 위 11개 외 사용 금지
- scope는 선택. 모듈·도메인명 (auth, user, nginx 등), 소문자
- subject는 한글 또는 영문, 50자 이내, 마침표 없음, 명령형·명사형
- subject 끝에 Jira 이슈 키 `(S15P31C107-N)` 필수. Jira 개발 패널 연결용
- body는 선택. 무엇을·왜 바꿨는지, 한 줄 띄우고 작성
- footer는 선택. `BREAKING CHANGE: 설명` 또는 `Closes S15P31C107-N`
- 한 커밋에 한 가지 변경. 여러 type이 섞이면 커밋 분리
- 머지 커밋·revert 커밋은 git 기본 메시지 유지 가능

### 검사 자동화
레포의 `scripts/githooks/commit-msg` 훅이 형식과 이슈 키를 검사. 클론 후 한 번만 설치:
```bash
git config core.hooksPath scripts/githooks
```
커밋 템플릿도 같이 적용하면 편집기에 형식이 미리 채워짐:
```bash
git config commit.template .gitmessage
```

## MR 규칙
1. 제목: `[FE|BE|INFRA] 내용 (S15P31C107-12)`
2. 템플릿(.gitlab/merge_request_templates/Default.md) 채우기
3. 파이프라인 통과 + 리뷰어 1명 승인 후 머지
4. 머지 후 feature 브랜치 삭제 (MR 화면 "Delete source branch" 체크)
