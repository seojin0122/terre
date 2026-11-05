# 인프라 문서

인프라 파트의 요구사항 · 설계 · 운영 절차 · 장애 기록을 모아 두는 폴더예요. 담당: 김주형.

- 설정 절차 문서(`docs/01-gitlab-setup.md` ~ `docs/05-deploy-flow.md`, `docs/07-local-full-run.md`)와 `docs/인프라 구성 현황.md` 는 자리를 옮기지 않고 그대로 둬요.
- 시스템 구성 그림은 `docs/architecture/` 에 있어요.
- 브랜치 · 커밋 · MR 규칙은 [docs/04-branch-convention.md](../04-branch-convention.md) 한 곳만 원본이에요. 여기에는 다시 적지 않아요.

## 문서 목록

| 파일 | 내용 | 기준 |
|---|---|---|
| [01-service-flow-analysis.md](01-service-flow-analysis.md) | 인프라 요구사항 정의 (Jira S15P31C107-89): 가용 자원 · 기능 흐름 · 데이터 규모 · 운영 · 보호 요구 · 요구사항 표 | 2026-10-23 |
| [02-current-structure.md](02-current-structure.md) | 현재 구조 · 의존성 분석 (Jira S15P31C107-90): 실행 위치 · 통신 · 저장과 공유 · 빌드와 Runner. 완성 구조(참고 비교)와 현재 상태를 나눠 적음 | 2026-10-23 |
| [10-gms-analysis-handoff.md](10-gms-analysis-handoff.md) | GMS PDF 분석 운영 인계 (Jira S15P31C107-147) · 현재 설정, 합성 자료 검증, 운영 활성화와 복귀 | 2026-11-04 |

## 파일 이름 규칙

- `NN-영문-소문자-하이픈.md` (예: `01-service-flow-analysis.md`). 번호는 만든 순서예요.
- 키 · 비밀번호 · 서버 접속 정보 · 회사 제공 자료는 적지 않아요.
