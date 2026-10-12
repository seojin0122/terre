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

## 커밋 메시지
```
<type>: <내용> (S15P31C107-12)

feat: 소셜 로그인 API 구현 (S15P31C107-12)
fix: CORS 허용 도메인 수정 (S15P31C107-30)
```

| type | 용도 |
|------|------|
| feat | 기능 추가 |
| fix | 버그 수정 |
| refactor | 리팩토링 |
| docs | 문서 |
| test | 테스트 |
| chore | 빌드/설정/인프라 |
| style | 포맷팅 |

## MR 규칙
1. 제목: `[FE|BE|INFRA] 내용 (S15P31C107-12)`
2. 템플릿(.gitlab/merge_request_templates/Default.md) 채우기
3. 파이프라인 통과 + 리뷰어 1명 승인 후 머지
4. 머지 후 feature 브랜치 삭제 (MR 화면 "Delete source branch" 체크)

## 로컬 git 훅으로 커밋 메시지 강제 (선택)
`.git/hooks/commit-msg` 에 아래 저장 후 `chmod +x`:
```bash
#!/bin/sh
grep -qE 'S15P31C107-[0-9]+' "$1" || {
  echo "커밋 메시지에 Jira 이슈 키(S15P31C107-N)가 없습니다."; exit 1; }
```
