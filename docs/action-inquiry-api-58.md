# 활동 추천·정렬·프로젝트 문의 API

Jira: S15P31C107-58. 기능 구현·자체 검증 범위이며, 배포 환경의 전체 연결 검증은 QA120에서 별도로 수행한다.

## 구현 기준

- 완성본 원격 main `c893701e3a97df524201c342f4a52a82acd377a5`의 `ActionRanking`, `ActionGrouping`, `AssessmentResultService.actions`, `InquiryService`와 프런트 호출을 대조했다.
- 최초 작업 기준 develop은 `ae9a15c662d0748274f7ccdc52a02ffb804e5d32`이다. 리모델 버전의 추가 UI·기능을 함께 옮기는 작업은 아니다.
- 저장된 진단의 입력 버전·추천·출처를 보존하고 기존 `scaleText`, 이슈 판정과 공시 근거 생성 규칙을 유지한다. 금액이나 임의 점수 보정식을 추가하지 않는다.

## 추천 저장과 조회

진단 저장 트랜잭션에서 선택한 ISSUE_ACTIVITY 버전의 활동을 읽는다. 확인 우선 그룹으로 정렬된 이슈를 순회하며, 각 이슈 안에서 기대효과 내림·난이도 오름·활동 코드 순으로 추천한다. 같은 활동은 가장 앞선 이슈에 한 번만 남기며 FIRST/CHECK/REFERENCE만 추천한다. 적합도를 이용해 새로운 종합 점수를 만들지 않는다.

활동 코드·순위는 기존 `action_recommendation`에, 활동 이름·그룹·완화 위계·난이도·기대효과·생태계·설명·실행 가능 여부 및 이슈 이름·그룹은 `assessment.result_snapshot.recommendations`에 고정한다. 기존 pressures/issues/tableVersions를 보존한다. DB 스키마 변경은 없다.

`GET /api/v1/assessments/{id}/actions?sort=priority|effect|difficulty`

- 응답: `{sort, groups, source, lockedGroups, lockedIssues}`. 그룹과 활동 필드 이름은 `frontend/src/lib/actionPanel.ts` 계약을 따른다.
- priority는 그룹 순, effect는 그룹 안 가장 큰 기대효과 순, difficulty는 그룹 안 알려진 가장 낮은 난이도 순이다. 동률은 진단 때 추천 순서를 유지한다.
- 원본처럼 활동 순위를 계산할 때 미상 수준은 0, 그룹 난이도 정렬 시 미상은 마지막으로 취급한다. nullable 속성은 0이나 다른 문구로 덮지 않으며, 모든 속성이 null인 그룹도 예외 없이 표시한다.
- 과거 진단 ID도 저장된 추천은 조회할 수 있다. 사업장 소유권과 서버 이슈 열람 정책을 적용하며 다른 기업은 404다. 잠긴 그룹의 이름·설명·활동은 응답에서 제외하고 수만 보낸다. 무제한이면 잠금 수는 null이다.
- 추천을 보존하지 않던 과거 진단은 현재 활동 표로 복원하지 않는다. 빈 그룹과 재진단 안내를 반환한다.
- 최신 조회·진단 생성 응답의 `actionSnapshotAvailable`은 추천 스냅샷 존재 여부다. 정상 추천 0개는 true, 과거 미보존은 false다.

## 문의 접수

`POST /api/v1/inquiries` → 201 `{id, ticketNo, status}`

기존 요청 필드 `type, activityGroup, siteId, contactName, email, wishPeriod, message, agree`를 유지한다. 선택한 진단·이슈·활동을 검증하기 위해 `assessmentId, issueCode, activityCode`를 선택 필드로 추가한다. 프런트가 실제 선택과 일치하는 값만 보내며, 일반 상담은 이 맥락 필드를 보내지 않는다.

- 기업 담당자만 접수할 수 있고 현재 회원 상태·소속, 명시 동의, 연락처·본문의 형식과 길이를 검사한다. 다른 기업 사업장은 404다.
- 특정 활동 문의는 사업장 입력 버전이 일치하는 최신 진단과 그 진단에서 공개된 이슈·활동으로만 받는다. 입력을 바꿨다 원래 값으로 복원한 경우에도 재진단 전에는 과거 진단이다.
- 사업장·진단 정보가 없는 일반 상담과 과거 진단 상태에서의 일반 상담은 계속 가능하다. 활동 선택이나 문의로 진단·활동 실행 기록·공시 근거를 변경하지 않는다.
- 접수번호는 `TR-yyMMdd-001` 형식이다. DB 트랜잭션 안에서 일별 잠금과 기존 최대 순번을 이용해 동시 접수의 번호 중복을 막는다.
- 답변·메일 발송·문의 목록 화면·프로젝트 자동 생성은 이번 구현에 포함하지 않는다.

## 재현 가능한 검사

단위 검사:

```powershell
cd backend
.\gradlew.bat --no-daemon test
```

DB 검사는 공유·배포 DB를 사용하지 않는다. 별도 로컬 PostGIS·Redis에 `terre_tiles_test` DB를 준비하고 CI와 같은 SPRING_DATASOURCE_URL/USERNAME/PASSWORD 및 REDIS_HOST/PORT를 프로세스 환경 변수로 제공한다. 실제 비밀번호는 문서·Git·로그에 넣지 않는다.

```powershell
.\gradlew.bat --no-daemon integrationTest --tests '*ActionInquiryIntegrationTest'
```

통합 검사는 임의 스키마를 만들고 합성 기업·회원·사업장·대조표만 사용한다. 신규 진단→추천 저장/재조회, 현재 표 변경 후 과거 속성 보존, 정상 0개/미보존, 무료 제한/다른 기업 권한, 입력 변경·복원·재진단, 저장 실패 전체 롤백과 문의 접수를 확인한다.

프런트 검사:

```powershell
cd frontend
npm ci --no-audit --no-fund
npm run typecheck
npm run lint
npm run test:action
npm run test:journey
npm run build
```

실행 결과와 검증한 최종 develop은 작업 결과보고에 기록한다. HTTP 컨트롤러·실제 DB 검사를 통과해도 배포 서버의 화면 연결·운영 자료·실제 사용자 계정 검증까지 통과했다고 간주하지 않는다.
