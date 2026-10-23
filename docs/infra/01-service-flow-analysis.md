# Terre 서비스 기능별 처리 흐름 분석 (인프라 요구사항 정의용)

- 작성일: 2026-10-23 · 작성: 김주형
- 기준 커밋: develop `e2861a5` (2026-10-23). 본문의 코드 줄 번호는 이 커밋 기준이다. 그 뒤 develop에 들어온 변경(-34 공개 기준 데이터 적재 스크립트 추가, -31 업종·국제 업종 연결표 분리(V12), -106 3차 멘토링 결정 반영, -82 보고서 근거 입력 창)은 반영하지 않았다. 특히 §3.5와 §5 #3의 "적재 스크립트가 저장소에 없음"은 -34 이후 사실과 다르다.
- 목적: 인프라 요구사항을 정하기 위해, 저장소의 팀 문서를 중심으로 서비스 기능별 처리 흐름과 데이터 종류·용도를 정리한다.
- 근거: 저장소 안의 팀 문서와 코드만 근거로 한다. 회사 제공 자료 · 과제 명세서 · 멘토링 자료 원문 · Jira 이슈 본문은 범위 밖이다.
- 범위: 기능 흐름과 데이터 종류·용도까지. 데이터 용량·사용자 수·보관 기간은 근거가 있는 것만 기록하고 없으면 "미확인"으로 남겼다. 인프라 서비스 선정과 개선 제안은 제외했다.
- 표기 원칙: 문서와 코드가 다르면 어느 한쪽을 정답으로 삼지 않고 **문서상 계획 / 코드상 현재 상태 / 확인할 질문**으로 나눴다. 코드가 없다는 이유로 계획된 기능을 빼지 않았다. 문서에 없는 API 경로·저장소는 추측해 채우지 않았다. 현재 서버의 컨테이너 구성은 "현재 상태"로만 적고 최종 아키텍처로 보지 않았다.

---

## 0. 한눈에 보기

- **서비스 뼈대**: 기업 담당자가 지도(현황) → 진단 → 액션 → 보고서 네 단계를 같은 지도 위에서 진행한다. 컨설턴트는 고객 프로젝트·종 관측 기록·근거 검토를, 시스템 관리자는 계정·레이어·대조표·업로드 현황을 맡는다. (기능명세서 §사용자 역할, 화면명세서 §화면 구성)
- **판단의 원천은 회사 대조표**: 압력 수준·확인 우선 그룹·추천 활동·공시 지표는 코드가 아니라 컨설팅팀 엑셀 대조표를 읽어 정한다. 지금은 서버 시작 시 엑셀을 읽어 검증만 하고 DB 저장은 다음 작업(-80)이다. (기능명세서 §공통 원칙, docs/company-workbook.md)
- **구현 현황**: 백엔드는 가입·로그인·재발급·로그아웃·내 정보·첫 설정·공시 기준 목록 API와 DB 스키마 전체(표 36개·뷰 1개·트리거 1개)가 있다. 지도·사업장·진단·보고서 API는 프론트가 가짜 API(mockApi.ts)로 화면만 먼저 만든 상태다. 액션·컨설턴트·관리자 화면은 빈 자리(Blank)다. 파일 분석(screening)은 `/health`만 있다.
- **인프라에 바로 영향을 주는 미정 사항**: (1) 지도·고도 타일을 누가 어떻게 내보내는지(프론트는 `/api/v1/tiles/...` 경로를 기대, 백엔드에 구현 없음) (2) 업로드 파일·보고서 파일의 저장소와 보관 기간(지금은 compose 볼륨, 아키텍처 문서는 S3 "미정") (3) 공공 데이터 적재 스크립트(문서에 이름만 있고 저장소에 없음)와 적재 장소 (4) 문서 분석의 AI(LLM) 사용 여부 (5) 도메인·HTTPS.
- **문서 간 우선순위**: 기능명세서(10/21) > 화면명세서(10/21) > 아키텍처 README(10/19) > 백엔드 DDD·screening·대조표 문서 > README·팀원 가이드·인프라 현황(일부 오래됨) > 기획 목업(10/06, 기능명세 이전). 회사 기능명세 원문과 Jira 설명은 저장소 밖이라 읽지 않았고, 기능명세서가 그것을 인용한 부분만 근거로 썼다.

---

## 1. 분석 근거 문서와 기준 상태

### 1.1 기준 브랜치·커밋·작업 트리

| 항목 | 값 | 비고 |
|---|---|---|
| 기준 브랜치 | `develop` | `main`은 10/13 인프라 초기 상태(develop보다 148커밋 뒤)라 기준으로 쓰지 않았다. |
| 기준 커밋 | `e2861a5` `[BE] 회원가입 · 첫 설정 API (S15P31C107-79)` | `origin/develop`과 동일 (앞선 0 · 뒤처진 0) |
| 작업 트리 | 변경 파일 0 · 추적 안 되는 파일 0 · stash 0 | 분석 시점에 저장소 변경 없음 |

### 1.2 분석에 쓴 문서 (우선순위 순)

| 순위 | 경로 | 용도 | 확정·초안 | 최근 변경 | 비고 |
|---|---|---|---|---|---|
| 1 | `docs/기능명세서.md` | 기능 F-01~F-36 정의, 역할, 공통 원칙, 범위 밖 | 1단계(10/6~11/18) 기준. 구분 필수·추가·팀 추가. "미지정"은 Jira 작업 없음 | 2026-10-21 (S15P31C107-88) | **주된 근거.** 회사 기능명세 15·22행, 대조표 01 B65 등을 인용하나 원문은 저장소 밖 |
| 2 | `docs/화면명세서.md` | 화면 S-01~S-28, 주소, 영역별 역할 | "팀이 구현 목표로 삼는 화면". S-18 그림은 현재 구현 화면이고 일부 입력란은 -60에서 추가 | 2026-10-21 | 주소(라우트)의 근거 |
| 3 | `docs/architecture/README.md`, `terre-architecture.png` | 시스템 구성과 외부 데이터 출처 | 범례로 확정(파란 실선)·구현 제안(보라 점선)·미정(회색 점선)을 구분 | 2026-10-19 | 인프라 관점의 "미정" 목록이 여기 있다 |
| 4 | `docs/06-backend-ddd.md` | 백엔드 구조, 인프라별 포트(파일 저장소·스크리닝·DEM·보고서 내보내기·설정) 규칙 | 규칙 문서(확정) | 2026-10-19 | 파일·타일·보고서의 "어댑터" 계획 |
| 5 | `docs/screening.md` | 파일 분석 서비스 현재 범위와 백엔드 연결 | 현재 상태 기록 | 2026-10-20 | "문서 파싱·종 후보 추출·외부 분석 API 호출은 아직 구현하지 않음" |
| 6 | `docs/company-workbook.md` | 회사 대조표 엑셀 읽기·검증 규칙 | 현재 상태 기록 | 2026-10-22 | DB 저장·버전 활성화는 -80 범위 |
| 7 | `docs/07-local-full-run.md` | compose 전체 실행 절차, PC·서버 실행 결과(메모리·시간) | 기록 | 2026-10-23 | 서버 사양·유휴 메모리 수치의 근거 |
| 8 | `docs/05-deploy-flow.md`, `.gitlab-ci.yml`, `docker-compose.yml`, `.env.example` | 배포 흐름, 백업, 인증서, 서비스 묶음, 환경 변수 | 현재 구성 | 2026-10-22 | "현재 컨테이너 구성"으로만 인용 |
| 9 | `README.md` | 구성 요약, "Terre 요구 스택 ↔ 인프라 매핑" 표 | 일부 "가정" 표 포함 | 2026-10-22 | 업로드 상한·내보내기 경로·GEE 언급 |
| 10 | `docs/팀원 가이드.md`, `docs/인프라 구성 현황.md` | 폴더·담당, 규칙 요약, 인프라 진행 현황 | 일부 오래됨(가이드 §6 "서버 미수령", 현황 기준일 10/12) | 2026-10-18 / 10-22 | 담당자·스크립트 이름의 근거. 상태 서술은 07 문서가 더 최신 |
| 11 | `data/raw/README.md`, `data/company/README.md` | 공공 데이터 목록·출처·라이선스, 회사 자료 폴더 규칙 | 목록 | — | 데이터 종류의 근거. 실제 파일은 읽지 않음 |
| 12 | `docs/mockup/README.md` | 기획 단계(10/06) 목업 안내 | 기능명세(10/14) 이후 바뀐 부분 있음 | 2026-10-19 | 참고만. `terre-mockup.html` 본문은 읽지 않음 |

문서 간 우선순위가 불명확한 곳:
- 기능명세서는 "작업 단위와 담당은 Jira를 따른다"고 하고, 목업 README는 "개발은 Jira 작업의 설명과 완료 조건을 따른다"고 한다. Jira는 저장소 밖이라 확인하지 못했다. 기능명세서와 Jira 설명이 다를 때 어느 쪽이 우선인지는 팀 확인이 필요하다.
- 기능명세서가 인용하는 "회사 기능명세 n행", "대조표 01 B65"는 원문을 읽지 않았다(보안서약). 인용된 문장만 근거로 썼다.
- DB 표 정의의 원본은 마이그레이션 주석대로 ERDCloud 'Terre 전체 DB'(저장소 밖)다. 저장소의 Flyway SQL을 현재 상태로 봤다.

### 1.3 코드 근거 (보조 자료)

| 영역 | 파일 | 용도 |
|---|---|---|
| DB 설계 | `backend/src/main/resources/db/migration/V1~V11` | 표·뷰·트리거·제약 (현재 스키마) |
| 백엔드 API | `backend/src/main/java/kr/terre/domain/member/presentation/AuthController.java`, `MeController.java`, `domain/disclosure/presentation/FrameworkController.java` | 실제 구현된 API 7개 |
| 백엔드 보안·토큰 | `global/security/SecurityConfig.java`, `NimbusAccessTokenIssuer.java`, `domain/member/application/LoginSessionService.java`, `domain/member/infrastructure/TokenStoreAdapter.java` | JWT 쿠키·Redis 토큰 저장 |
| 백엔드 설정 | `backend/src/main/resources/application.yml`, `TerreProperties.java`, `build.gradle` | 경로·제한시간·의존성 |
| 대조표 | `domain/reference/infrastructure/workbook/CompanyWorkbookStartupLoader.java`, `PoiCompanyWorkbookReader.java` | 시작 시 엑셀 검증 |
| 스크리닝 | `screening/app/main.py`, `config.py`, `Dockerfile`, `global/screening/ScreeningHealthIndicator.java` | 파일 분석 골격 |
| 프론트 API 계약 | `frontend/src/lib/api.ts`(응답 모양·TODO), `frontend/src/lib/mockApi.ts`(가짜 API 가정) | 백엔드와 "미협의"로 표시된 계약 |
| 프론트 화면·라우트 | `frontend/src/App.tsx`, `layout/Shell.tsx`, `lib/roles.ts`, `analysis/*`, `pages/*`, `copy/*` | 구현된 화면과 빈 자리 |
| 지도 타일 | `frontend/src/lib/map/style.ts`, `MapCtl.ts` | 바탕 지도·벡터 타일·고도 타일 경로 |

### 1.4 읽지 않은 것

- 회사 제공 자료(`data/company/*`), 원본 데이터(`data/raw/*`), 실제 `.env`, 인증키: 규칙에 따라 읽지 않았다. 디렉터리 이름만 확인했다(README만 있음).
- 과제 명세서·멘토링 자료 원문, Jira 이슈 본문, ERDCloud: 저장소 밖이라 접근하지 않았다.
- `docs/01~03`(GitLab·Runner·Jira 설정 절차), `docs/screens/*.jpg`(화면 그림은 화면명세서 표로 대체), `docs/mockup/terre-mockup.html` 본문: 기능 흐름 근거로 쓰지 않았다.

---

## 2. 사용자 역할과 주요 기능 요약

### 2.1 사용자 역할

| 역할 | 코드 값 | 주요 업무 (기능명세서 §사용자 역할) | 로그인 후 첫 화면 | 왼쪽 메뉴 (코드) | 근거 |
|---|---|---|---|---|---|
| 기업 담당자 | `CORP` | 사업장 주변 자연 현황 확인, 진단·활동 추천·공시 보고서 이용 | `/map` (첫 설정 전이면 `/welcome`) | 지도 · 진단 · 액션 · 보고서 (+계정 메뉴의 "사업장 · 공시 기준 설정" `/settings`) | `MemberRole.java`, `roles.ts:11-23`, `Shell.tsx:20-28,158-162` |
| 컨설턴트 | `CONSULTANT` | 실행 계약 고객의 프로젝트 담당, 종 관측 기록 등록, 근거 검토 | `/map` | 위 4개 + 고객 프로젝트 · 근거 검토 | `Shell.tsx:29` (문서의 "모니터링" 메뉴는 코드에 없음, §5 #6) |
| 시스템 관리자 | `ADMIN` | 계정·지도 레이어·대조표 관리 | `/admin/accounts` | 계정 · 지도 레이어 · 대조표 · 업로드 현황 · 공시 기준 | `Shell.tsx:30-36`, `SecurityConfig.java:66` (`/api/v1/admin/**`는 ADMIN만) |

역할 밖의 구분 값:
- 기업(organization) **플랜** `FREE`·`PRO`, **실행 계약 상태** `NONE`·`ACTIVE`·`ENDED`. 계약 중인 기업만 고객 프로젝트를 만들 수 있다. (`V1:9,11`, `V9:107`, `OrganizationPlan.java`, `ContractStatus.java`)
- 회원 **상태** `ACTIVE`·`DISABLED`. 승인 대기(PENDING)는 V11에서 없앴다(가입 즉시 사용). (`V11`, `MemberStatus.java`)
- 회원 **사용자 유형** `ESG`·`ENV`·`PLANNING`·`OTHER` (첫 설정에서 선택, 선택 사항). (`UserType.java`, `api.ts:431-436`)

### 2.2 기능 묶음과 구현 상태 요약

구현 상태 표기 (이 문서 전체 공통):
- ✅ **연결**: 화면과 실제 백엔드 API가 연결됨
- 🟡 **화면+가짜 API**: 화면은 있고 백엔드는 없음. 개발 서버에서만 `VITE_MOCK_API=true`로 가짜 응답 사용 (`api.ts:14`)
- 🔵 **백엔드 일부**: 백엔드에 일부 처리만 있음
- 🟠 **스키마만**: DB 표·엔티티·enum만 있음
- ⚪ **없음**: 화면도 코드도 없음 (빈 자리 `Blank` 포함)

| 묶음 | 기능 | 역할 | 구분 | 구현 상태 |
|---|---|---|---|---|
| 공통 | F-01 로그인, F-02 가입·첫 설정, F-03 역할별 메뉴, F-04 로그아웃 | 공통 | 필수 | ✅ |
| 지도(현황) | F-05 지역 검색·탐색, F-06 레이어, F-07 지역 요약, F-08 사업장 등록·관리, F-09 민감지역 판정, F-10 보호종 카드 | 기업 담당자 | 필수 | 🟡 (DB 🟠) |
| 진단 | F-11 사업 활동 정보, F-12 잠재 압력 13개 | 기업 담당자 | 필수 | 🟡 (DB 🟠, 대조표 읽기 🔵) |
| 진단 | F-13 의존도 | 기업 담당자 | 추가 | ⚪ (자료 확보 후) |
| 진단 | F-14 확인 우선 항목, F-16 유료 잠금 | 기업 담당자 | 필수 | 🟠 (화면에 "#83 자리"만) |
| 진단 | F-15 공시 대응률 | 기업 담당자 | 필수 | 🟡 (보고서 화면에서) |
| 액션 | F-17 활동 추천, F-18 정렬·문의 | 기업 담당자 | 필수 | 🟠 (`/action`은 Blank) |
| 보고서 | F-19 공시 기준 선택·준비도, F-23 이해상충 고지 | 기업 담당자 | 필수 | 🟡 / ✅(F-23은 화면 문구만 필요) |
| 보고서 | F-20 LEAP 요약, F-24 내보내기(유료) | 기업 담당자 | 필수 | 🟠 ("#66 자리") |
| 보고서 | F-21 미충족 사유, F-22 지표 대응표 | 기업 담당자 | 추가 | 🟠 (목록에 설명 표시는 🟡) |
| 컨설턴트 | F-25 고객 프로젝트, F-26 종 관측 CSV, F-30 근거 검토 | 컨설턴트 | 필수·필수·추가 | 🟠 (`/projects`·`/review`는 Blank) |
| 컨설턴트 | F-27 KPI, F-28 월별 측정값, F-29 중간 보고서 | 컨설턴트 | 추가 | 🟠 (`/monitoring` 라우트 없음) |
| 관리자 | F-31 계정, F-32 레이어 등록, F-33 대조표 관리, F-34 업로드 현황 | 관리자 | 추가 | 🟠 (F-33 읽기·검증만 🔵) |
| 팀 추가 | F-35 3D 지도, F-36 단계 흐름 연결 | 기업 담당자 | 팀 추가 | ⚪ (h3-js 미설치) / 🟡 |

### 2.3 현재 배포본에서 실제로 동작하는 범위

빌드 결과에는 가짜 API가 들어가지 않으므로(`api.ts:11-14`), 서버에 올린 화면은 실제 백엔드 API만 쓴다. 현재 백엔드에 있는 API는 다음 7개뿐이다.

| 방법·경로 | 용도 | 근거 |
|---|---|---|
| `POST /api/v1/auth/signup` | 가입(기업 생성 + 회원 + 세션) → 201 + 쿠키 2개 | `AuthController.java:47-61` |
| `POST /api/v1/auth/login` | 로그인 → 200 + 쿠키 2개 | `AuthController.java:63-73` |
| `POST /api/v1/auth/refresh` | 재발급 쿠키로 새 쿠키 2개 → 204 | `AuthController.java:76-99` |
| `POST /api/v1/auth/logout` | 서버 토큰 폐기 + 쿠키 삭제 → 204 | `AuthController.java:119-136` |
| `GET /api/v1/me` | 내 정보 | `MeController.java:25-28` |
| `PUT /api/v1/me/onboarding` | 첫 설정 저장·건너뛰기 | `MeController.java:31-41` |
| `GET /api/v1/frameworks` | 공시 기준 목록 | `FrameworkController.java:18-22` |
| `GET /actuator/health` | DB·screening 상태 | `application.yml:35-39`, `ScreeningHealthIndicator.java` |

그 밖의 경로(`/regions`, `/layers`, `/sites`, `/sites/{id}/assessments`, `/report/*`, `/reference/*`, `/tiles/*`)는 백엔드에 없다. 따라서 배포본에서는 가입·로그인·첫 설정·보고서 탭 목록까지 동작하고, 지도·사업장·진단·보고서 본문은 오류로 보인다. (서버 실행 기록도 `/api/v1/ping` 401까지만 확인했다. `docs/07-local-full-run.md:102`)

---

## 3. 기능별 흐름 표

열 설명: **입력** = 사용자가 넣는 값, **처리 흐름** = 사용자 행동 → 처리 주체 → 외부 연계, **관련 데이터** = 읽거나 저장하는 표·파일, **문서상 확정 여부** = 기능명세서 구분(필수=확정, 추가, 팀 추가)과 문서에 적힌 미정 표시, **근거 위치** = 문서 절·코드 줄.

### 3.1 로그인·권한

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-01 로그인 | 공통 | 이메일, 비밀번호 | 화면 → `POST /auth/login` → Spring Security(DaoAuthenticationProvider, BCrypt) → 회원 상태 확인 → 접속 토큰(JWT HS256, 30분) 발급 → jti·리프레시 해시를 Redis에 저장 → HttpOnly 쿠키 2개 응답. 외부 연계 없음 | 읽기 `member`, `organization`(이름). 쓰기 Redis `access:{jti}`, `refresh:{해시}`, `member-access:{id}`, `member-refresh:{id}` | 역할별 첫 화면으로 이동(CORP·CONSULTANT `/map`, ADMIN `/admin/accounts`). 쿠키 `terre_token`(Path `/`, Lax)·`terre_refresh`(Path `/api/v1/auth`, Strict) | 필수. "브라우저 저장소에 보관하지 않고 쿠키로만" | ✅ | 기능명세 F-01; `AuthController.java:63-73,102-116`; `LoginService.java:17-25`; `LoginSessionService.java:99-114`; `TokenStoreAdapter.java:16-22`; `application.yml:42-45`; `roles.ts:11-15` |
| 접속 토큰 재발급 (F-01 보조) | 공통 | 없음(쿠키) | 화면이 401을 받으면 `POST /auth/refresh` 한 번만 호출(동시 요청은 하나로 합침) → 서버가 리프레시 해시를 Redis에서 원자적으로 소비(GETDEL) → 재사용이면 그 회원 토큰 전부 폐기 → 새 토큰 2개 | Redis 위 키 + `refresh-used:{해시}` | 204 + 새 쿠키. 실패하면 로그인 화면 | 문서 없음(화면명세·기능명세에 재발급 언급 없음). 코드 주석 "반영(!32)" | ✅ | `api.ts:75-121`; `AuthController.java:76-99`; `LoginSessionService.java:41-78`; `TokenStoreAdapter.java:64-81`; `application.yml:44`(14일) |
| F-04 로그아웃 | 공통 | 없음 | `POST /auth/logout` → 접속 jti·리프레시를 Redis에서 삭제 → 쿠키 삭제(Max-Age=0). 정지 회원도 쿠키를 지울 수 있게 토큰 없이도 204 | Redis | 로그인 화면으로 | 필수 | ✅ | 기능명세 F-04; `AuthController.java:119-136`; `SecurityConfig.java:50,61-62`; `auth.tsx:57-62` |
| 권한 확인(공통) | 공통 | — | 쿠키의 JWT를 디코더가 검증(서명·만료·Redis 허용목록) → `role` 클레임 → `/api/v1/admin/**`는 ADMIN만, 그 외 로그인 필수. 화면은 `RequireRole`로 역할 밖 화면을 첫 화면으로 돌림 | Redis `access:{jti}` 존재 확인 | 401/403 | 06-backend-ddd §5 "다른 기업 데이터는 404, 무료 잠금은 서버가 뺀다" | ✅ (역할 검사) / ⚪ (기업별 404·잠금은 대상 API가 없음) | `SecurityConfig.java:57-70`; `AccessTokenActiveValidator.java`; `App.tsx:81-96`; `RoleAccessTest.java` |
| 첫 관리자 계정 | 관리자 | — | 문서: "관리자 자동 생성이 들어가면 사용". 지금은 `ADMIN_EMAIL`·`ADMIN_PASSWORD`를 읽기만 함. 테스트 계정은 SQL로 직접 넣음 | `member` | — | 미정(문서가 "아직 쓰지 않음") | ⚪ | `.env.example:19-21`; `application.yml:46-48`; `docs/07-local-full-run.md:43-58` |

### 3.2 기업·사업장 관리

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-02 회원가입 | 공통(가입하면 CORP) | 회사명, 이름, 이메일, 비밀번호(8자 이상·72바이트 이하), 약관 동의 | `POST /auth/signup` → 이메일 소문자 정규화·중복 검사 → BCrypt 해시 → **새 기업 생성(같은 이름이어도 묶지 않음)** → 회원 CORP·ACTIVE·onboarded=false 저장 → 같은 트랜잭션에서 로그인 세션 시작(Redis 실패 시 가입 취소) | 쓰기 `organization`(plan 기본 FREE, contract_status 기본 NONE), `member`, Redis | 201 + 쿠키 + 내 정보 → `/welcome` | 필수 | ✅ | 기능명세 F-02; 화면명세 S-02; `SignupService.java:35-69`; `SignupRequest.java:14-46`; `V9:73-75`; `V10`; `V11` |
| F-02 처음 설정 | 기업 담당자 | 사용자 유형(선택), 공시 기준 1개 이상(TNFD·GRI101·ESRS_E4·CDSB), 또는 건너뛰기 | `PUT /me/onboarding` → 회원 행 잠금(동시 요청 방지) → CORP·기업 있음·미완료 확인 → 공시 기준 코드가 `framework`에 있는지 확인 → `org_framework` 저장 → 회원 onboarded 처리. 건너뛰면 공시 기준 저장 없음 | 읽기 `framework`. 쓰기 `org_framework`, `member.user_type`, `member.onboarded_at` | 200 내 정보(onboarded=true) → `/map`. 건너뛰면 보고서에서 모든 공시 기준 표시(화면이 `/frameworks`로 채움) | 필수. 가입 직후 1회만 | ✅ | 기능명세 F-02; 화면명세 S-03; `OnboardingService.java:25-63`; `OrgFrameworkService.java:27-50`; `Welcome.tsx:17`; `Report.tsx:69-72` |
| F-08 사업장 등록·수정·삭제 | 기업 담당자 (컨설턴트·관리자는 `orgId` 지정) | 이름, 위치(점 찍기 / 영역 그리기 / 원 그리기→다각형), 면적 ha(비우면 영역 면적), 업종 KSIC 5자리(검색), 발전원(필요 업종만), 활동 내용·공정·규모·원료 | 화면: 지역 찾기(검색 또는 시도→시군구→읍면동 차례) → 지도에서 위치 지정 → `POST/PUT/DELETE /sites`. 문서: 서버가 영역 면적·대표 위치·읍면동 코드를 계산(PostGIS). 업종 검색 `GET /reference/industries?q=`, 발전원 목록 `GET /reference/diagnosis` | 쓰기 `site`(geom Point, boundary MultiPolygon, region_code, industry_code, energy_source, area_ha, 활동 텍스트). 읽기 `industry`, `energy_source`, `admin_region`. 트리거: 진단 입력이 바뀌면 `input_revision` +1, 예전 민감도·이슈 수 초기화 | 사업장 목록·카드. 등록 시 지도에 점·영역 표시 | 필수 | 🟡 (DB·트리거 🟠, 백엔드 API ⚪) | 기능명세 F-08; 화면명세 S-06·S-08; `V5`; `V9:122-150`; `api.ts:257-302`; `mockApi.ts:716-773`; `SiteForm.tsx:53`; `SiteSection.tsx:36`; `IndustryPicker.tsx:24,45` |
| 기업·실행 계약·플랜 설정 (F-31 일부) | 관리자 | 기업별 실행 계약 여부, 플랜 | 문서: 계정 관리 화면(S-25)에서 설정 | `organization.plan`, `organization.contract_status` | 고객 프로젝트·모니터링 사용 가능 여부, 유료 잠금 | 추가(Jira 미지정) | 🟠 | 기능명세 F-31; 화면명세 S-25; `V1:9,11`; `App.tsx:62`(Blank) |
| 사업장·공시 기준 설정 화면 | 기업 담당자 | — | 계정 메뉴 → `/settings` | — | Blank | **문서 없음** (화면명세에 해당 화면 없음) | ⚪ | `Shell.tsx:158-162`; `App.tsx:50-52` |

### 3.3 지도·타일 조회

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| 바탕 지도 | 기업 담당자·컨설턴트 | — | 브라우저(MapLibre)가 **OpenStreetMap 타일 서버를 직접 호출** (`https://tile.openstreetmap.org/{z}/{x}/{y}.png`). 서버 구성 불필요, 출처 표기만 | 외부: OSM | 지도 표시 | 확정(공통 원칙 "OSM 한 종류만") | ✅ (프론트) | 기능명세 §공통 원칙; `style.ts:36-37`; README:72 |
| 행정경계·보호지역 벡터 타일 | 기업 담당자·컨설턴트 | — | 프론트가 같은 출처(`location.origin`)의 `/api/v1/tiles/{sgg,emd,protected}/{z}/{x}/{y}.mvt`를 요청. `protected`는 레이어 목록의 `revision`이 바뀌면 다시 받음. 문서: "지도·고도 타일을 Nginx에서 바로 내보내는 것은 제안"(보라 점선). 생성 주체·방식(DB에서 동적 생성인지 미리 만든 파일인지)은 문서에 없음 | `admin_region.geom`, `active_protected_area` 뷰(공개 레이어만) | 지도에 경계·보호지역 표시 | 구현 제안(미확정) | ⚪ (백엔드에 타일 코드 없음) | 아키텍처 README:16; `style.ts:21,26-30`; `MapCtl.ts:143-145`; `V9:114-120` |
| 고도(음영기복) 타일 | 기업 담당자·컨설턴트 | 레이어 켜기 | 프론트가 `/api/v1/tiles/dem/{z}/{x}/{y}.png`(terrarium 인코딩, 줌 5~12)를 요청해 hillshade로만 사용(3D 지형 아님). 문서: 타일은 `scripts/build_dem_tiles.py`가 Copernicus DEM(AWS 공개 버킷)에서 만들어 `data/tiles/dem/`에 두고, compose가 백엔드에 `/tiles:ro`로 연결. 백엔드는 `terre.dem-dir`를 읽고 "없는 칸은 평평한 타일"(ElevationSource 포트) | 파일: `data/tiles/dem/**` (Git 제외). 설정 `DEM_DIR`, `TILES_DIR` | 지도 그림자 | 구현 제안. 타일 호스팅·도메인은 회사와 정할 것(회색) | ⚪ (타일 생성 스크립트·서빙 코드 모두 없음. 설정·볼륨만 있음) | `style.ts:76-80`; `MapCtl.ts:178-184`; `application.yml:52-53`; `docker-compose.yml:67,71-72`; `.env.example:44-45`; 06-backend-ddd §4 "고도 타일(DEM)"; `data/raw/README.md:15,19` |
| F-05 지역 검색·탐색 | 기업 담당자 | 시군구·읍면동 이름(낱말), 지도 클릭, 여러 읍면동 함께 고르기(토글·Shift) | `GET /regions?q=`(부분 일치, 문서: pg_trgm) · `GET /regions/list?parent=`(차례 고르기) → 선택 지역 경계 굵게·이름표. 복수 선택은 읍면동끼리 20곳까지(가짜 API 가정) | `admin_region`(code, level SIDO/SGG/EMD, geom, bbox) | 지도 이동·강조 | 필수 | 🟡 | 기능명세 F-05; 화면명세 S-04 ①②; `api.ts:222-229`; `mockApi.ts:662-680`; `RegionSearchBox.tsx:53`; `RegionSteps.tsx:9`; README:74 |
| F-06 레이어 켜고 끄기 | 기업 담당자 | 레이어 토글 | `GET /layers` → 공개 레이어 목록(코드·이름·색·기본 켜기·민감지역 여부·유형·출처·기준일)+`revision` → 화면이 레이어별 표시·범례(켜진 것만) | `protected_kind`(is_public, default_on, sensitive_area, sensitive_type, color, source, ref_date) | 레이어·범례 | 필수. 목록·색·순서는 관리자(F-32)가 정함 | 🟡 | 기능명세 F-06; `api.ts:231-248`; `mockApi.ts:87-102,685`; `scene.tsx:122`; `V4:5-23` |
| F-07 지역 자연 현황 요약 | 기업 담당자 | 선택 지역(1곳 또는 복수) | `GET /regions/{code}` 또는 `GET /regions/summary?codes=` → 면적, 고도(최저·최고·평균), 겹치는 보호지역(건별 겹친 면적·비율, 합집합 면적은 겹침 한 번만), 보호종 기록 수(종 수·등급별). 문서: 공간 연산은 DB(ST_Area, ST_Intersection). 자료 없으면 null→'데이터 없음' | `admin_region`, `region_elevation`, `active_protected_area`, `species_observation`/`species` | 오른쪽 패널 요약 | 필수 | 🟡 | 기능명세 F-07; 화면명세 S-04 ④⑤; `api.ts:446-486`; `mockApi.ts:144-187`; `scene.tsx:70`; `V3`; 팀원 가이드 §5 DB |
| F-10 보호종 사진 카드 | 기업 담당자 | 선택 지역 | `GET /regions/species?codes=` → 멸종위기 등급 순 5종(종명·등급·사진 URL·저작자·원본 페이지). **좌표는 응답에 없음** | `species`(photo_url, photo_credit, photo_page, endangered_grade), `species_observation` | 카드 + 접힌 사진 출처 목록 | 필수. "관측 위치는 표시하지 않음" | 🟡 | 기능명세 F-10; 화면명세 S-05; `api.ts:488-499`; `mockApi.ts:189-195`; `V4:50-64` |
| F-09 민감지역 내·근접 판정, 반경별 집계 | 기업 담당자 | 고른 사업장 | `GET /sites/{id}/nearby` → 반경 1·5·10 km별 보호지역 건수·겹친 면적(합집합)·보호종 수(작은 반경은 숨김), 민감지역 판정(안/근처/해당 없음, 거리, 적용 반경). 민감지역 판정은 `sensitive_area=true` 레이어만. 반경·최소 반경은 설정값(`app_setting`, 예 `analysis.radii_km`) | `site`, `active_protected_area`, `protected_kind`, `species_observation`, `app_setting` | S-07 지도 원 + S-08 집계 표 | 필수. 반경 1·5·10 km. 가짜 API는 판정 반경 5 km·보호종 5 km부터(2차 멘토링 메모) | 🟡 | 기능명세 F-09; 화면명세 S-07·S-08; `api.ts:501-539`; `mockApi.ts:197-234,749-756`; `sites.ts:39`; `V2:239-244`; `V9:24` |
| F-36 단계 흐름 연결 | 기업 담당자 | 단계 버튼 | 같은 지도 위에서 오른쪽 패널만 바뀜. 고른 사업장·고객사는 `?site=&org=`로 이어짐 | — | — | 팀 추가 | 🟡 (✅ 화면만으로 충족) | 기능명세 F-36; `AnalysisPage.tsx:14-23,65-84`; `Shell.tsx:17-25` |
| F-35 3D 지도 | 기업 담당자 | 3D 켜기 | 사업장 주변을 육각형 칸(h3)으로 나눠 보호지역까지 거리로 색·높이. 멸종위기종은 6 km 칸 단위 | 보호지역·종 기록 | S-13 | 팀 추가. 아키텍처 "칸 크기 잠정" | ⚪ (`h3-js` 의존성 없음) | 기능명세 F-35; 화면명세 S-13; 아키텍처 README:15; `frontend/package.json:14-18` |

### 3.4 자연자본 진단

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-11 사업 활동 정보 입력 | 기업 담당자 | 업종(KSIC 검색), 주요 공정, 사업장 규모, 주요 원료, 발전원(필요 업종) | 화면이 `PUT /sites/{id}`로 저장한 뒤 `POST /sites/{id}/assessments` 호출. 업종은 ISIC를 거쳐 압력 대조표와 연결 | `site`(industry_code, energy_source, process_text, scale_text, material_text), `industry`(isic_codes, multi_isic, encore_rows, energy_mode) | 저장 후 진단 실행 | 필수. 단, 공정·규모·원료의 계산 반영 기준은 "회사가 내부 검토 후 공유"(화면 문구) | 🟡 | 기능명세 F-11; 화면명세 S-10; `DiagnosisActivity.tsx:35,46`; `copy/diagnosis.ts:34-35`; `V2:76-91` |
| F-12 잠재 압력 추정 | 기업 담당자 | 저장된 사업장 정보 | 서버가 업종(·발전원)으로 **활성 대조표 버전**의 `industry_pressure`를 조회 → 압력 13개(P01~P13)의 수준(VH·H·M·L·VL, NA 연관 없음, ND 데이터 없음) → 업종이 여러 활동이면 압력별 최댓값. 결과를 진단 1건으로 저장(입력·대조표 버전·설정·`site_input_revision` 포함). 이후 사업장 정보가 바뀌면 `stale` | 읽기 `table_version`(active), `industry_pressure`, `energy_source_pressure`, `pressure_type`, `pressure_level`. 쓰기 `assessment`, `pressure_result` | S-11 압력 13개 묶음별 표시, 복수 업종·복수 활동 표시 | 필수 | 🟡 (DB 🟠. 대조표 엑셀 읽기·검증만 🔵, DB 적재는 -80) | 기능명세 F-12; 화면명세 S-11; `api.ts:561-601`; `mockApi.ts:236-315`; `Diagnosis.tsx:63`; `V6:5-23,45-55`; `docs/company-workbook.md:3-4` |
| 대조표 읽기·검증 (F-33 일부) | 서버 | `COMPANY_DIR`의 `*대조표*.xlsx` 중 최신 1개(10 MiB 이하) | 서버 시작 시 ApplicationRunner가 POI로 읽음 → 시트 01(압력·점수·매트릭스), 02(업종-압력, 필수), 04(KSIC-ISIC), 05(발전원), 06(이슈-활동, 필수), 07(공시 근거항목) → 형식·중복·연결 코드 검증 → 시트별 행 수·오류 위치를 로그에 기록(원본 값·파일명·경로는 남기지 않음). 실패해도 서버는 뜸 | 파일: `data/company/*.xlsx`(Git 제외). DB 저장 없음(아직) | 로그 | 확정(-32 완료). DB 저장·버전 활성화는 -80 | 🔵 | `docs/company-workbook.md`; `CompanyWorkbookStartupLoader.java:24,34-51,71-83`; `PoiCompanyWorkbookReader.java:36-41`; `application.yml:50-51` |
| F-14 확인 우선 항목 | 기업 담당자 | 진단 결과 | 압력 수준 × 위치 민감도 → `priority_matrix`로 그룹(우선 확인·확인·참고). 이슈마다 연결 압력·위치 근거·신뢰도(Potential/Verified). 위치 판정 불가면 "위치 미반영". 컨설턴트가 KEEP(승인)한 종 후보가 있으면 보호종 근거가 Verified | 읽기 `issue_type`, `priority_matrix`, `location_level`, `species_candidate(status=KEEP)`. 쓰기 `issue_result`, `spatial_finding`, `site.location_level/priority_*` | S-09 요약, S-12 이슈 카드 | 필수 (-83, -81) | 🟠 (`Diagnosis.tsx:103` "#83 자리") | 기능명세 F-14, F-30; 화면명세 S-09·S-12; `V6:26-73`; `V2:35-64` |
| F-16 세부 이슈·원자료 열람(유료) | 기업 담당자 | — | 무료는 확인 우선 상위 3건. 잠금은 **설정값으로 켜고 끔**. 문서: 서버가 응답에서 내용을 뺀다. 현재 팀 결정(10/18)으로 잠금을 꺼 둠 | `app_setting`(키 이름 미정), `organization.plan`, `issue_result.locked`(안 씀) | 잠금 표시+문의 버튼 | 필수. 무료 범위는 회사 결정 대기(미정) | ⚪ | 기능명세 F-16; 06-backend-ddd §5; `V6:64` |
| F-13 업종 기반 의존도 | 기업 담당자 | 업종 | 생태계 서비스 25개 수준 표시 | 자료 없음 | — | 추가. "의존도 자료가 확보되면" | ⚪ | 기능명세 F-13 |

### 3.5 문서 업로드·분석

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-26 종 관측 기록 CSV 업로드 | 컨설턴트 | CSV(종명·위도·경도·관측일), 파일당 최대 5만 행 | 업로드 → 서버가 전 행 형식 검사(한 행이라도 틀리면 저장 안 함, 틀린 행 안내) → 종명이 멸종위기종 국명과 일치하면 등급 부여 → 좌표 없는 행은 표에만. 업로드 기록은 실패도 남김 | 쓰기 `species_observation`(project_id, upload_no, row_no, ktsn, grade, observed_on, precision, geom), `upload_log`(kind OBSERVATION_CSV, saved, rows_saved, message). 읽기 `species` | S-22 기록 수·관측 지점(컨설턴트만 지도 표시) | 필수 | 🟠 (`/projects` Blank, `/projects/:id` 라우트 없음) | 기능명세 F-26; 화면명세 S-22; `V7:22-40,134-150`; `V9:112` |
| F-30 조사 보고서 업로드 → 종 후보 찾기 → 근거 검토 | 컨설턴트 | PDF·DOCX | 문서: 백엔드가 파일을 `UPLOAD_DIR`(backend·screening이 같은 볼륨 `/data/uploads`)에 저장 → screening(FastAPI)에 절대경로를 넘겨 멸종위기종 이름이 나온 쪽·문장을 **규칙으로** 찾음(LLM 사용은 미정) → 미검토 후보로 등록 → 사람이 상태 지정(미검토·후보유지·추가근거필요·제외), 이력 저장 → KEEP이면 해당 읍면동 진단의 보호종 근거가 Verified | 파일 `/data/uploads/**`. 쓰기 `species_candidate`(source_kind DOCUMENT, quote, mention_count, file_path, status), `candidate_review_log`, `upload_log`(EVIDENCE_DOC). 백엔드→screening HTTP(`terre.screening-url`, 제한시간 2초는 health 기준) | S-24 후보 목록·상태·이력 | 추가(-61·-48). AI 사용 여부·제공자는 회사 확인(회색) | 🔵 (screening `/health`와 백엔드 상태 점검만) / 🟠 | 기능명세 F-30; 화면명세 S-24; 아키텍처 README:19,31; `docs/screening.md:3,41-51`; `screening/app/main.py:17-19`; `config.py:13-15`; `docker-compose.yml:65-66,85-92`; `V7:43-92` |
| F-21 근거 파일 첨부 (S-17) | 기업 담당자 | 글·숫자 값, 선택 파일 CSV·XLSX·PDF·Word 30 MB 이하 | 근거 입력 → 파일은 **자동으로 읽지 않음**, Potential로 표시 | 쓰기 `upload`(storage_path, sha256, mime, size), `evidence`(value_text/num, source_kind MANUAL, upload_id, class) | 항목 "충족" | 추가(-82) | 🟠 (목록 조회·표시 🟡) | 화면명세 S-17; `V8:5-51`; `V9:20`; `application.yml:28-30`(30MB); `frontend/nginx.conf:5`(32m) |
| F-32 GeoJSON 레이어 등록 | 관리자 | GeoJSON 20 MB 이하, 이름·색·순서·처음에 켜기·공개 여부·민감지역 판정 사용·유형(GRI 101 Table 1)·출처·기준일 | 업로드 → `protected_kind` 1행 + `protected_area` 다수(MultiPolygon). 공개한 레이어만 뷰 `active_protected_area`로 지도·진단에 쓰임 | `protected_kind`, `protected_area`, `upload_log`(LAYER_GEOJSON) | S-26 | 추가(Jira 미지정). 아키텍처: "보호지역 레이어는 관리자가 등록·공개한 뒤 서비스에 씀" | 🟠 (`/admin/layers` Blank) | 기능명세 F-32; 화면명세 S-26; `V4:5-38`; `V9:116-120`; 아키텍처 README:20 |
| F-33 대조표 업로드·버전 | 관리자 | 대조표 엑셀 | 업로드 → 검증 → "적용하기"로 새 버전(`table_version.active`) → 이전 버전으로 되돌리기 가능. 진단에는 당시 버전을 함께 저장 | `table_version`(kind, label, file_sha256, data_version, ref_date), `industry_pressure`, `issue_activity`, `indicator`, `upload_log`(COMPANY_TABLES), `assessment.table_versions` | S-27 버전 이력, 버전별 진단 수 | 추가(-47·-32·-80) | 🔵 (읽기·검증은 시작 시에만, 업로드 API·DB 저장 없음) | 기능명세 F-33; 화면명세 S-27; `V2:94-108`; `docs/company-workbook.md:4` |
| F-28 월별 측정값 CSV | 컨설턴트 | CSV 또는 표 직접 입력 | 업로드/입력 → 기준선 대비 변화율·목표 달성률 계산 | `monitoring_value`(source DIRECT/CSV), `monitoring_kpi`, `upload_log`(MONITORING_CSV) | S-23 | 추가(미지정) | 🟠 | 기능명세 F-28; `V7:95-131` |
| F-34 업로드 현황 | 관리자 | — | 모든 업로드 기록(저장 실패 포함) 조회 | `upload_log` | S-28 | 추가(미지정) | 🟠 | 기능명세 F-34; `V7:134-150` |
| 공공 데이터 적재 (서비스 밖 배치) | 운영(박한수) | `data/raw/*` 원본 파일, 브이월드·공공데이터포털 키 | 문서: Python·GDAL 스크립트(`scripts/load_data.py all`, `load_gbif.py`, `load_photos.py`, `build_region_elevation.py`, `build_dem_tiles.py`)가 받아 둔 파일을 DB와 타일로 넣음. 브이월드 보호지역은 API로 받음. GBIF·위키미디어는 받아 둔 JSON만 읽음 | 쓰기 `admin_region`, `region_elevation`, `coastline`, `protected_kind`/`protected_area`, `wetland_name`, `species`(사진 URL 포함), `data_source`; 파일 `data/tiles/dem/**` | 기준 데이터 준비 | 아키텍처 "확정"(데이터 적재 스크립트) | ⚪ (**저장소에 스크립트 없음.** `scripts/`에는 shell 4개와 훅만) | 아키텍처 README:20,23; `data/raw/README.md:4-19`; 팀원 가이드 §2·§4; `.env.example:4-8`; `scripts/` 목록 |

### 3.6 액션 추천

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-17 활동 유형 추천 | 기업 담당자 | 진단에서 고른 이슈 | 이슈 코드로 활성 대조표의 `issue_activity`(적합도) 조회 → 활동 그룹·완화 위계(회피·저감·복원·재생·전환)·난이도·기대효과 표시. 금액 없음 | 읽기 `issue_activity`, `activity_type`. 쓰기 `action_recommendation`(진단별 순위) | S-14 활동 카드 | 필수(-69·-58) | 🟠 (`/action` Blank) | 기능명세 F-17; 화면명세 S-14; `V2:157-190`; `V6:77-88`; `App.tsx:21-23,42-44` |
| F-18 정렬·프로젝트 문의 | 기업 담당자 | 정렬 기준; 문의 유형·관심 활동·담당자·희망 시기·내용·개인정보 동의 | 정렬은 화면. 문의는 저장 후 접수 번호 발급, "담당 컨설턴트에게 전달"(전달 방법은 문서에 없음. 06-backend-ddd의 `Notifier` 포트가 후보) | 쓰기 `inquiry`(type, activity_group, contact_name, email, wish_period, message, status 기본 NEW, ticket_no 유일) | S-15 | 필수 | 🟠 | 기능명세 F-18; 화면명세 S-15; `V8:77-98`; `V9:10,59-60`; 06-backend-ddd §4 "알림" |

### 3.7 보고서 생성·다운로드

| 기능 | 사용자 | 입력 | 처리 흐름 | 관련 데이터 | 결과 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|---|---|
| F-19 공시 기준 탭·준비도 | 기업 담당자·컨설턴트(`?org=`) | 공시 기준 탭 | `GET /report/frameworks`(기업이 고른 기준, 없으면 화면이 `/frameworks`로 전체) → `GET /report/summary?framework=` → 전체·충족·설명 완료·미충족 근거항목 수, 대응률(0개면 null), 근거 3분류(확보완료·확보가능·기업입력) 비율. "공시 통과 확률이 아닌 근거 준비 수준" 문구 | 읽기 `org_framework`, `indicator`(active, evidence_class, site_scoped), `evidence`, `indicator_explanation` | S-16 ②③ | 필수 | 🟡 | 기능명세 F-15·F-19; 화면명세 S-16; `api.ts:169-178,348-370`; `mockApi.ts:798-820`; `Report.tsx:24,69-72`; `ReportReadiness.tsx:15` |
| F-15 공시 대응률 | 기업 담당자 | — | 대응률 = 충족 근거항목 ÷ 전체 근거항목. 설명 완료는 분자 제외·분모 포함. 사업장별 계산 후 기업 합산 | 위와 같음 | % 표시 | 필수. 세는 단위 "근거항목(대조표 01 B65)" | 🟡 (기업 전체 한 가지만) | 기능명세 F-15; `api.ts:351-352,172` |
| 공시 항목별 근거 목록 (F-19·F-21 표시) | 기업 담당자 | 상태·분류 거르기 | `GET /report/items?framework=` → 근거항목(지표)마다 상태(met/explained/unmet), 근거(값·출처·시각), 설명(종류·사유·계획). 화면이 `disclosureCode`로 묶음 | `indicator`, `evidence`, `indicator_explanation` | S-16 ④ | 필수 | 🟡 | 화면명세 S-16 ④; `api.ts:384-428`; `mockApi.ts:395-430,822-831`; `ReportEvidenceList.tsx:44` |
| F-21 추정값·미충족 사유 입력 | 기업 담당자 | 종류(해당 없음/측정 불가/추정값)와 종류별 필수 항목 | 저장 → "설명 완료"(대응률 충족에 불포함) | 쓰기 `indicator_explanation`(kind, reason, plan, estimate_value; 기업·지표·사업장당 1행) | S-18 | 추가(-60·-82). S-18 그림은 사유 입력란만 있는 현재 화면 | 🟠 (입력 창 없음, 표시만 🟡) | 기능명세 F-21; 화면명세 S-18; `V8:54-75`; `V9:21` |
| F-20 TNFD LEAP 요약 | 기업 담당자 | — | 결과를 L·E·A·P 단계로 묶어 표. "TNFD 권고안 기준 요약" 표시 | `indicator.leap_stage` | S-20 ① | 필수(-66·-71) | 🟠 (`Report.tsx:56` "#66 자리") | 기능명세 F-20; `V2:209` |
| F-22 지표 대응표 | 기업 담당자 | — | 공식 대응표(TNFD–GRI, TNFD–ESRS)로 한 근거를 여러 기준 항목에 재사용 | `indicator.crosswalk_tnfd`, `crosswalk_esrs` | S-19 | 추가(-66) | 🟠 | 기능명세 F-22; `V2:214-215` |
| F-23 이해상충 고지 | 기업 담당자 | — | 보고서 화면과 이용약관에 상시 표시(문구는 `copy/legal.ts`, 초안 배지) | — | S-20 ② | 필수. 문구는 "회사·팀 확인 전 초안" | ✅ (화면) | 기능명세 F-23; `Report.tsx:61-62`; `copy/legal.ts:19,27-34,89-92` |
| F-24 보고서 내보내기(유료) | 기업 담당자 | PDF / Excel 선택 | 문서: 내보내는 시점 값을 **고정 저장**(스냅샷) → 백엔드가 POI(Excel)·OpenPDF(PDF, 나눔고딕)로 생성 → `/data/exports`에 저장 → 내려받기. 상태 QUEUED→RUNNING→DONE/FAILED. README: "비동기 생성은 팀 레포에서 추가 예정". nginx 읽기 제한시간 300초는 이 생성 대기용 | 쓰기 `report_snapshot`(framework_code, format PDF/XLSX, status, data JSONB, file_path, site_id, finished_at). 파일 `/data/exports/**` | S-16 ① 파일 다운로드 | 필수(-66·-71·-85). 동기/비동기·저장소는 미정 | 🟠 (의존성·Dockerfile 폴더·DB만) | 기능명세 F-24; 화면명세 S-16 ①; `V8:101-123`; `build.gradle:35-37`; `backend/Dockerfile:11`; `frontend/nginx.conf:16`; `docker/nginx/default.conf:26`; README:76; 06-backend-ddd §4 "보고서 내보내기" |
| F-29 중간 보고서 | 컨설턴트 | 기간 | KPI 성과를 서식에 채워 인쇄·PDF | `monitoring_kpi`, `monitoring_value` | S-23 ③ | 추가(미지정) | 🟠 | 기능명세 F-29 |

### 3.8 그 밖에 문서에서 확인되는 기능

| 기능 | 사용자 | 처리 흐름 요약 | 관련 데이터 | 문서상 확정 | 코드상 구현 | 근거 위치 |
|---|---|---|---|---|---|---|
| F-25 고객 프로젝트 목록·생성 | 컨설턴트 | 실행 계약(ACTIVE) 고객사와 대상지(읍면동)를 골라 생성. 목록: 고객사·대상지·시작월·마지막 기록월·기록 수 | `customer_project`(org_id, region_code, start_month yyyy-MM) | 필수(-67) | 🟠 | 기능명세 F-25; `V7:5-19`; `V9:102` |
| F-27 KPI·기준선 | 컨설턴트 | 활동별 KPI·단위·기준선(월)·목표(월), 채우는 공시 지표 | `monitoring_kpi` | 추가 | 🟠 | 기능명세 F-27; `V7:95-114` |
| F-31 계정 관리 | 관리자 | 역할 변경, 계정 정지(DISABLED) | `member.role/status` | 추가 | 🟠 | 기능명세 F-31; `V1:23-24`; `V11` |
| 이용약관·개인정보 처리방침 | 전체 | `/terms`, `/privacy` 로그인 없이 열람. 문구 초안, "[회사 확인 필요]" 자리 있음(자료 보관 기간 등) | — | 초안 | ✅ | `App.tsx:31-32`; `copy/legal.ts:1-3,97` |
| 서비스 상태 점검 | 운영 | `/actuator/health`가 DB와 screening `/health`를 함께 봄. screening이 꺼지면 503 | — | 확정 | ✅ | `docs/screening.md:41-51`; `.gitlab-ci.yml:127-135` |

---

## 4. 주요 기능의 단계별 설명과 전체 흐름도

### 4.1 전체 흐름 (기업 담당자 기준, 문서상 계획)

```
[가입 S-02] ──▶ [처음 설정 S-03: 사용자 유형 · 공시 기준] ──▶ [01 지도 S-04]
                                                                  │  지역 검색 · 레이어 · 지역 요약 · 보호종 카드
                                                                  │  사업장 등록(S-06) → 사업장 선택(S-07) → 주변 집계 · 민감지역 판정(S-08)
                                                                  ▼
                                                           [02 진단 S-09~S-12]
                                                                  │  사업 활동 정보(S-10) → 압력 13개(S-11, 대조표 02·05)
                                                                  │  × 위치 민감도 → 확인 우선 그룹 · 이슈(S-12, 대조표 01 매트릭스)
                                                                  │  (유료 잠금: 상위 3건 외 가림, 지금은 꺼 둠)   [3D 지도 S-13]
                                                                  ▼
                                                           [03 액션 S-14~S-15]
                                                                  │  이슈 → 활동 추천(대조표 06) · 정렬 → 프로젝트 문의 접수
                                                                  ▼
                                                           [04 보고서 S-16~S-20]
                                                                     공시 기준 탭 · 대응률 · 근거 3분류(대조표 07)
                                                                     항목별 근거 입력(S-17, 파일 첨부) · 못 채운 이유(S-18)
                                                                     지표 대응표(S-19) · LEAP 요약 · 이해상충 고지(S-20)
                                                                     PDF · Excel 내보내기(스냅샷 고정, 유료)

[컨설턴트]  고객 프로젝트(S-21) → 종 관측 CSV(S-22) ─┐
            조사 보고서 PDF·DOCX → screening 종 후보 → 근거 검토(S-24) ──▶ KEEP 이면 해당 읍면동 진단의 보호종 근거 = Verified
            KPI · 월별 측정값 · 중간 보고서(S-23)                       ──▶ 보고서의 "확보 가능" 근거를 채움
[관리자]    계정 · 플랜 · 실행 계약(S-25) · 레이어 GeoJSON(S-26) · 대조표 버전(S-27) · 업로드 현황(S-28)
[배치]      공공 데이터 적재 스크립트(행정경계 · 고도 · 보호지역 · 종 · 사진 · DEM 타일) → DB · 타일 폴더
```

근거: 화면명세서 §화면 구성("지도·진단·액션·보고서는 화면 전체를 채운 지도 위에서 오른쪽 패널만 바뀌는 하나의 화면"), 기능명세서 F-36, `AnalysisPage.tsx:14-23`.

### 4.2 현재 코드상 요청 경로 (배포 구성 기준, 최종 아키텍처 아님)

```
브라우저 ──(HTTPS, 호스트 nginx: 선택·미설정)──▶ web(nginx:80 → 호스트 8088)
   │  정적 파일 · SPA                              │  /api/ → backend:8080 (proxy_read_timeout 300s, body 32m)
   │  바탕 지도: tile.openstreetmap.org 직접 호출   │
   │  벡터 · 고도 타일: /api/v1/tiles/... 기대     ▼
   │                                    backend(Spring Boot, JVM MaxRAM 60%)
   │                                      ├─ db(PostgreSQL 17 + PostGIS 3.5)   volume dbdata
   │                                      ├─ redis(7, AOF everysec)            volume redisdata  ← 로그인 토큰
   │                                      ├─ screening(FastAPI:8000, 비공개)   volume files(/data) 공유 ← /data/uploads · /data/exports
   │                                      ├─ /tiles:ro  ← 호스트 ${TILES_DIR}(DEM 타일, 없으면 평평)
   │                                      └─ ${COMPANY_DIR}(대조표 엑셀, 시작 시 검증. compose 에는 마운트 없음)
   └─ GitLab CI: MR·develop·main → test(docker executor) → deploy(shell executor, 서버에서 compose --build, 태그=커밋) · rollback(최근 5태그)
```

근거: `docker-compose.yml`, `frontend/nginx.conf`, `docker/nginx/default.conf`, `.gitlab-ci.yml:13-15,113-181`, `backend/Dockerfile:11,15`, `style.ts:21,36`, `docs/05-deploy-flow.md`. 대조표 폴더는 `docs/company-workbook.md:12` "컨테이너 경로 연결은 인프라 담당자와 맞춘다".

### 4.3 로그인·권한·토큰 (구현됨)

1. 화면 로드 시 `GET /me`로 로그인 여부 확인. 401이면 로그인 화면. (`auth.tsx:28-37`)
2. 로그인: 이메일·비밀번호 → BCrypt 비교 → 상태 ACTIVE 확인. 실패는 한 가지 메시지로 통일(계정 존재 여부 숨김). (`LoginService.java:17-25`)
3. 세션 시작: 접속 토큰(JWT, `sub`=회원 번호, `role`, `jti`, 30분) 발급 → Redis 허용목록 `access:{jti}`; 리프레시 원문 32바이트 난수 → **해시만** Redis `refresh:{해시}`(14일, 값 "회원번호:접속jti"). (`NimbusAccessTokenIssuer.java:45-51`, `LoginSessionService.java:99-114`)
4. 쿠키 2개: `terre_token`(HttpOnly, SameSite=Lax, Path=/), `terre_refresh`(HttpOnly, Strict, Path=/api/v1/auth). `Secure`는 `COOKIE_SECURE` 설정(HTTPS 되면 true). (`AuthController.java:102-116,174-182`)
5. 요청마다: 쿠키에서 토큰 → 서명·만료 → Redis 허용목록 존재 → 회원 상태 → 역할. 세션 없음(STATELESS), CSRF 끔(JSON+SameSite). (`SecurityConfig.java:57-70`)
6. 만료: 401 → 화면이 `/auth/refresh` 1회(동시 요청 합침) → 리프레시 GETDEL 소비, 재사용이면 회원 토큰 전부 폐기(탈취 대응) → 새 쿠키 2개 → 원래 요청 재시도. (`api.ts:75-121`, `TokenStoreAdapter.java:64-81`)
7. 로그아웃: jti·리프레시 삭제, 쿠키 Max-Age=0. 정지 회원도 가능.

인프라 관련 데이터: Redis는 **로그인 상태의 원천**이라 재시작 시 사라지면 전원 로그아웃. 그래서 AOF 디스크 저장. (`docker-compose.yml:30-33`) Redis 응답 없으면 2초 안에 실패. (`application.yml:9-14`)

### 4.4 기업·사업장 관리

1. 가입이 곧 기업 생성이다. 같은 회사명이라도 새 기업을 만든다(기능명세 F-02). 기업 플랜·계약 상태는 관리자가 바꾼다(F-31, 미구현).
2. 사업장 등록(F-08): 지역 찾기 → 지도에서 점/영역/원 → 업종(KSIC) 검색 → 저장. 문서상 서버가 PostGIS로 면적(ha)·대표 위치·읍면동 코드를 계산한다. 현재는 가짜 API가 평면 근사로 흉내 낸다. (`mockApi.ts:516-553`)
3. 저장되는 공간 데이터: `site.geom`(Point 4326), `site.boundary`(MultiPolygon 4326). 원은 다각형으로 변환해 저장.
4. 진단과의 연결: 업종·발전원·면적·활동 텍스트·위치·영역이 바뀌면 DB 트리거가 `input_revision`을 올리고 예전 진단의 민감도·이슈 수를 지운다. 진단은 그때의 번호를 저장해 "지금 정보로 한 진단인지"(`stale`) 비교한다. (`V9:122-150`, `V6:16`, `api.ts:581-583`)
5. 다른 기업 사업장은 404로 숨긴다(06-backend-ddd §5). 컨설턴트·관리자는 `orgId`를 지정해 다른 기업 사업장을 다룬다(`api.ts:287-301`).

### 4.5 지도·타일·지역 요약

1. 바탕 지도는 브라우저가 OSM 타일 서버를 직접 부른다. 서버를 거치지 않는다.
2. 행정경계(`sgg`, `emd`)·보호지역(`protected`) 벡터 타일과 고도(`dem`) 래스터 타일은 프론트가 **같은 출처의 `/api/v1/tiles/...`** 로 요청한다. 즉 현재 프론트 설계는 web nginx가 `/api/`를 backend로 넘기므로 **타일 요청이 backend로 간다**. 아키텍처 문서는 "Nginx에서 바로 내보내는 것"을 제안으로 두었고, 백엔드에는 타일 코드가 없다. 보호지역 타일은 레이어 목록의 `revision`으로 캐시를 무효화한다(관리자가 레이어를 바꾸면 다시 받음). (`style.ts:21-30`, `MapCtl.ts:143-145`, 아키텍처 README:16)
3. 고도 타일 원본은 Copernicus DEM 30 m(AWS 공개 버킷)에서 스크립트로 만들어 `data/tiles/dem/`에 두고, 서버는 `.env`의 `TILES_DIR` 절대경로를 backend에 읽기 전용으로 붙인다. 없는 칸은 평평한 타일. 줌 5~12만 쓴다. (`data/raw/README.md:15,19`, `docker-compose.yml:71-72`, `style.ts:79`)
4. 지역 요약(F-07)은 DB 공간 연산(면적·교차)으로 계산한다. 여러 읍면동은 합친 구역으로 다시 계산. 보호지역 합집합 면적은 겹침을 한 번만 센다. 보호종은 종 수·등급만(좌표 없음).
5. 레이어 목록(F-06)은 `protected_kind` 중 공개된 것만. 지도·진단은 뷰 `active_protected_area`만 읽어, 관리자가 비공개로 돌리면 한꺼번에 빠진다. (`V9:114-120`)

### 4.6 자연자본 진단 (압력 → 이슈 → 그룹)

```
[사업장: 업종 KSIC(·발전원), 위치·영역]
   │ KSIC → ISIC 연결(industry.isic_codes, 대조표 04)
   ▼
[대조표 02 업종-압력 / 05 발전원-압력, 활성 버전]  → 압력 13개 수준 (VH·H·M·L·VL / NA / ND), 복수 활동이면 최댓값
   │                                                   → pressure_result
   ▼
[위치 민감도]  ← 사업장 주변 민감지역(sensitive_area 레이어) 거리 · 반경(app_setting) → location_level
   │           ← 보호종 근거: species_candidate KEEP 이면 Verified, 아니면 Potential → spatial_finding
   ▼
[대조표 01 그룹 매트릭스: 압력 수준 × 위치 민감도 → 우선 확인 · 확인 · 참고]  → issue_result (이슈마다 연결 압력 · 근거 · 신뢰도)
   │  위치 판정 불가 → 압력만으로, "위치 미반영"(no_location)
   ▼
[assessment 1건 저장: input · spatial · summary · table_versions · settings · site_input_revision · result_snapshot]
   → 유료 잠금(설정값)이 켜지면 서버가 상위 3건 외 내용을 응답에서 뺌
```

근거: 기능명세 F-11·F-12·F-14·F-16, `V2:13-64,110-140`, `V6`, `docs/company-workbook.md:20-28`, 06-backend-ddd §5. 공정·규모·원료는 지금 "기록만 하고 계산에 쓰지 않음"(`copy/diagnosis.ts:34-35`).

### 4.7 문서 업로드·분석 (5가지 파일 종류)

| 파일 종류 (`upload_log.kind`) | 올리는 사람 | 형식·상한(문서) | 처리 주체 | 저장 위치(문서·코드) | 결과 데이터 |
|---|---|---|---|---|---|
| OBSERVATION_CSV 종 관측 기록 | 컨설턴트 | CSV, 파일당 5만 행 | backend 검증·적재 | 행만 DB (`species_observation`), 파일 보관 여부 미기재 | 좌표·등급 붙은 관측 기록 |
| EVIDENCE_DOC 근거 문서(조사 보고서) | 컨설턴트 | PDF·DOCX | backend 저장 → screening 규칙 분석(LLM 미정) | `/data/uploads`(backend·screening 공유 볼륨), `species_candidate.file_path` | 종 후보(쪽·문장·횟수) |
| 근거 첨부 파일 (`upload` 표) | 기업 담당자 | CSV·XLSX·PDF·Word, 30 MB | backend 저장만, 내용 자동 읽기 없음 | `upload.storage_path`(`terre.upload-dir`) | `evidence.upload_id` |
| LAYER_GEOJSON 레이어 | 관리자 | GeoJSON 20 MB | backend 파싱 → PostGIS | DB (`protected_area.geom`); 파일 이름만 `protected_kind.file_name` | 공개 레이어 |
| COMPANY_TABLES 대조표 | 관리자(지금은 서버 시작 시 폴더) | XLSX 10 MiB, 시트당 5,000행 | backend POI 읽기·검증 → (예정) 버전 저장 | `COMPANY_DIR`(현재); `table_version.file_name/sha256` | 기준표 새 버전 |
| MONITORING_CSV 월별 측정값 | 컨설턴트 | CSV | backend | DB (`monitoring_value`) | 성과 계산 |

업로드 상한은 web nginx 32m · 호스트 nginx 32m · backend multipart 30MB로 맞춰져 있다. (`frontend/nginx.conf:5`, `docker/nginx/default.conf:18`, `application.yml:28-30`) 업로드 폴더는 backend 컨테이너의 `/data/uploads`, 내보내기는 `/data/exports`이며 둘 다 compose 볼륨 `files`다. (`backend/Dockerfile:11`, `docker-compose.yml:70,92,105-108`) 파일 저장소·백업(S3 등)은 아키텍처 문서에서 "회사와 정할 것"이다.

screening 서비스의 현재 상태: `GET /health`만 있고, `LLM_PROVIDER`는 `rules`·`fixture`만 허용(다른 값이면 시작 실패). `UPLOAD_DIR`는 읽기만 하고 접근하지 않는다. 백엔드 쪽 호출 포트(`XxxScreener`)와 업무 API 연결은 후속 티켓. (`screening/app/config.py:13-15`, `docs/screening.md:3,7-12,88`, 06-backend-ddd §4)

### 4.8 액션 추천·문의

1. 진단에서 고른 이슈 → 활성 대조표 06(이슈-활동)의 적합도 순으로 활동 추천 → `action_recommendation`에 진단별 순위 저장. 활동마다 완화 위계·난이도·기대효과·근거. 금액 없음.
2. 정렬(확인 우선 그룹순·기대효과순·난이도순)은 화면.
3. 프로젝트 문의 → `inquiry` 저장(접수 번호 유일, 상태 NEW). "담당 컨설턴트에게 전달"의 전달 수단(알림·메일 등)은 문서에 없다. 06-backend-ddd는 `Notifier` 포트를 예시로 둔다.
4. 이해상충 고지: 추천과 실행 프로젝트 판매를 함께 한다는 사실을 보고서·약관에 상시 표시(구현됨).

### 4.9 보고서 생성·다운로드

```
[org_framework: 기업이 고른 공시 기준]  (없으면 전체)
   ▼
[indicator (대조표 07, active): 근거항목 · 근거 3분류 · 입력 방식 · LEAP 단계 · 대응표 · site_scoped]
   ├─ evidence (MAP 지도 / DIAG 진단 / MANUAL 직접 입력 + 첨부 upload)  → 충족
   ├─ indicator_explanation (해당 없음 / 측정 불가 / 추정값)              → 설명 완료 (분모 포함 · 분자 제외)
   └─ 둘 다 없음                                                          → 미충족
   ▼
[요약: 대응률 = 충족 ÷ 전체, 3분류 비율, 마지막 변경 시각]  → 화면 S-16
   ▼
[내보내기(유료)] → report_snapshot(data JSONB 고정, status QUEUED→RUNNING→DONE/FAILED) → POI/OpenPDF → /data/exports/<파일> → 다운로드
                   (동기/비동기, 보관 기간, 저장소 미정. nginx 300초 대기는 이 용도)
```

근거: 기능명세 F-15·F-19~F-24, `V2:193-223`, `V8`, `V9:20-21`, `api.ts:348-428`, README:76, `build.gradle:35-37`.

### 4.10 데이터 종류와 용도 (저장소별)

#### DB (PostgreSQL + PostGIS, Flyway V1~V11, 표 36개 · 뷰 1개)

| 묶음 | 표 | 용도 | 공간 열 | 만들어지는 때 |
|---|---|---|---|---|
| 계정 | `organization`, `member`, `org_framework` | 기업·회원·기업별 공시 기준 | — | 가입·첫 설정·관리자 |
| 기준표(코드) | `framework`, `pressure_type`, `pressure_level`, `location_level`, `priority_group`, `priority_matrix`, `energy_source`, `industry`, `issue_type`, `activity_type`, `indicator`, `data_source`, `app_setting` | 대조표에서 오는 분류·판정 규칙·설정값(반경 등) | — | 대조표 적용(-80)·적재 |
| 대조표 버전 | `table_version`, `industry_pressure`, `energy_source_pressure`, `issue_activity` | 버전별 업종-압력·발전원-압력·이슈-활동 | — | 관리자 대조표 적용 |
| 공간 기준 데이터 | `admin_region`(MultiPolygon 4326, GIST), `region_elevation`, `coastline`(MultiLineString 5179) | 행정구역 검색·경계·고도 요약·해안 근접 조건 | 있음 | 적재 스크립트 |
| 보호지역·종 | `protected_kind`, `protected_area`(MultiPolygon, GIST), 뷰 `active_protected_area`, `wetland_name`, `species`(사진 URL·저작자) | 레이어·민감지역 판정·보호종 카드 | 있음 | 적재 스크립트·관리자 레이어 등록 |
| 사업장 | `site`(Point·MultiPolygon, GIST, 트리거) | 사업장 위치·업종·활동, 최근 진단 요약 | 있음 | 기업 담당자 |
| 진단 | `assessment`(JSONB 다수), `spatial_finding`, `pressure_result`, `issue_result`, `action_recommendation` | 진단 1건과 결과 상세, 스냅샷 | — | 진단 실행 |
| 컨설턴트 프로젝트 | `customer_project`, `species_observation`(Point, GIST), `species_candidate`, `candidate_review_log`, `monitoring_kpi`, `monitoring_value`, `upload_log` | 고객 프로젝트·관측 기록·종 후보 검토·KPI·업로드 기록 | 있음 | 컨설턴트·관리자 |
| 근거·문의·보고서 | `upload`, `evidence`, `indicator_explanation`, `inquiry`, `report_snapshot`(JSONB) | 근거·첨부·미충족 사유·문의·내보내기 스냅샷 | — | 기업 담당자 |

#### DB 밖

| 저장소 | 내용 | 용도 | 근거 |
|---|---|---|---|
| Redis (AOF) | `access:{jti}`, `refresh:{해시}`, `refresh-used:{해시}`, `member-access:{id}`, `member-refresh:{id}` | 로그인 허용목록·리프레시(원문 없음). TTL 30분·14일 | `TokenStoreAdapter.java:16-22`, `application.yml:43-44` |
| 파일 볼륨 `files` | `/data/uploads/**`(업로드 원본), `/data/exports/**`(보고서 PDF·Excel) | backend·screening 공유 | `docker-compose.yml:70,92`, `backend/Dockerfile:11` |
| 타일 폴더(호스트 `TILES_DIR`) | `dem/{z}/{x}/{y}.png` (Copernicus DEM 가공) | backend에 읽기 전용 | `docker-compose.yml:71-72`, `.env.example:44-45` |
| 회사 자료 폴더(`COMPANY_DIR`) | 대조표 엑셀 | 시작 시 검증(향후 업로드로 대체 가능) | `application.yml:50-51`, `docs/company-workbook.md:8-13` |
| 원본 데이터(`data/raw`, Git 제외) | 국립공원 경계 SHP(3 km 버퍼), 멸종위기종 CSV, 국가생물종목록 XLSX, 행정동 GeoJSON, GBIF JSON, 위키미디어 JSON, Copernicus DEM TIF, 습지 위키 텍스트 | 적재 스크립트 입력. 라이선스별 사용 제한(CC0·CC BY만 서비스에, GBIF 정확 좌표는 밖으로 안 냄) | `data/raw/README.md:6-19` |
| DB 백업(`~/app/backups`) | `pg_dump` gzip, 일 1회, 7일 보관 | 서버 cron(등록은 남은 일) | `scripts/backup-db.sh`, `docs/05-deploy-flow.md:50-56`, README:56 |

#### 외부 서비스 연계

| 외부 | 누가 부르나 | 언제 | 비밀값 | 문서상 상태 | 근거 |
|---|---|---|---|---|---|
| OpenStreetMap 타일 | 브라우저 | 지도 볼 때마다 | 없음 | 확정 | `style.ts:36` |
| 브이월드 API(보호지역) | 적재 스크립트 | 적재 때 | `VWORLD_API_KEY`(백엔드 컨테이너에도 주입) | 운영 키는 회사 확인 | `.env.example:7-8`, `docker-compose.yml:63`, 아키텍처 README:30 |
| 공공데이터포털 | 적재 스크립트 | 적재 때 | `DATA_GO_KR_SERVICE_KEY` | — | `.env.example:4-5` |
| GBIF·위키데이터·위키미디어 | 적재 스크립트(받아 둔 JSON만 읽음) | 적재 때 | 없음 | 출처·라이선스 표기 | `data/raw/README.md:13-14` |
| Copernicus DEM(AWS 공개 버킷) | 타일 생성 스크립트 | 타일 만들 때 | 없음 | — | `data/raw/README.md:15` |
| LLM API | screening | 문서 분석 때(미정) | `LLM_API_BASE/KEY/MODEL` | 사용 여부·제공자 미정. 개인 구독 금지 | `.env.example:23-31`, 아키텍처 README:31, 팀원 가이드 §5 |
| Amazon S3 | — | — | — | 파일 저장소·백업 후보, 미정 | 아키텍처 README:29 |
| Google Earth Engine | — | — | 서비스 계정 JSON | README 표에 "선택"으로만 언급, 다른 문서·코드에 없음 | README:78 |
| GitLab·Jira | CI·팀 | 배포·작업 관리 | 배포 토큰(12/1 만료) | 확정 | `docs/07-local-full-run.md:98` |

### 4.11 용량·사용자 수·보관 기간 (근거 있는 것만)

| 항목 | 값 | 근거 | 비고 |
|---|---|---|---|
| 종 관측 CSV | 파일당 최대 5만 행 | 기능명세 F-26 | |
| GeoJSON 레이어 | 20 MB 이하 | 기능명세 F-32 | |
| 근거 첨부 파일 | 30 MB 이하 (CSV·XLSX·PDF·Word) | 화면명세 S-17; `application.yml:28-30`; nginx 32m | |
| 대조표 엑셀 | 10 MiB 이하, 시트당 5,000행 | `docs/company-workbook.md:11,43`; `CompanyWorkbookStartupLoader.java:24` | |
| 여러 읍면동 함께 고르기 | 20곳까지 | `mockApi.ts:149` | 가짜 API 가정, 백엔드 미협의 |
| 접속 토큰 / 리프레시 보관 | 30분 / 14일 (Redis TTL) | `application.yml:43-44` | |
| DB 백업 | 일 1회, 7일 보관 | `scripts/backup-db.sh:12`; `docs/05-deploy-flow.md:51` | cron 등록은 남은 일(README:56) |
| 롤백용 이미지 | 최근 5태그 | `.gitlab-ci.yml:21` | |
| 배포 서버 | Ubuntu 24.04, CPU 4, 메모리 15 GB, 디스크 309 GB | `docs/07-local-full-run.md:94` | SSAFY EC2 |
| 유휴 메모리(서버, 10/22) | backend 475 MB · db 52 · screening 34 · redis 4 · web 5 | `docs/07-local-full-run.md:103` | 빌드 시 별도 1~2 GB(§5) |
| 이미지 크기 | backend 611 MB · screening 204 · web 76 | `docs/07-local-full-run.md:100` | |
| 회사 자료 | 프로젝트 끝나면 지움 | `data/company/README.md` | |
| 사용자 수·기업 수·사업장 수·동시 접속 | **미확인** | — | 문서·코드에 없음 |
| 업로드 파일·보고서 파일 보관 기간 | **미확인** | `copy/legal.ts:97` "[회사 확인 필요]" | 약관 초안도 비워 둠 |
| 공공 데이터(행정경계·보호지역·GBIF·DEM) 용량 | **미확인** | `data/raw/README.md`는 목록만 | DEM 타일은 줌 5~12 범위(`style.ts:79`) |
| 진단·문의·스냅샷 보관 기간 | **미확인** | — | |

---

## 5. 문서·코드 간 차이와 팀에 확인할 질문

인프라 결정에 직접 닿는 항목(#1~#7)을 앞에 두었다.

| # | 주제 | 문서상 계획 | 코드상 현재 상태 | 확인할 질문 | 근거 |
|---|---|---|---|---|---|
| 1 | 벡터·고도 타일 서빙 | 아키텍처: "지도·고도 타일을 Nginx에서 바로 내보내는 것은 **제안**", "타일 호스팅·도메인은 회사와 정할 것". 06-backend-ddd: `ElevationSource` 포트로 DEM 타일 파일 읽기, 경로 `terre.dem-dir` | 프론트는 `/api/v1/tiles/{sgg,emd,protected}/{z}/{x}/{y}.mvt`, `/api/v1/tiles/dem/{z}/{x}/{y}.png`를 같은 출처로 요청(= web nginx → backend). 백엔드에 타일 컨트롤러 없음. compose는 DEM 폴더만 backend에 마운트 | 벡터 타일(행정경계·보호지역)은 백엔드가 PostGIS에서 동적으로 만드나, 미리 만든 파일을 nginx가 주나? DEM 타일 서빙 주체는 backend(현재 설정)인가 nginx인가? 캐시(`revision`) 전략은? | `style.ts:21-30,79`; `MapCtl.ts:145`; 아키텍처 README:16,28; `docker-compose.yml:67,72`; 06-backend-ddd §4 |
| 2 | 업로드·내보내기 파일 저장소와 보관 | 06-backend-ddd: 파일은 `XxxStorage` 포트의 "로컬 파일 구현", 경로 `terre.upload-dir`. 아키텍처: "파일 저장소·백업(예: S3) 미정". README: PDF·Excel은 `/data/exports`에 저장, 비동기 생성은 추가 예정 | compose 볼륨 `files`를 backend·screening이 `/data`로 공유. `report_snapshot.status`에 QUEUED·RUNNING 있음. 약관 초안의 보관 기간 "[회사 확인 필요]" | 업로드 원본(CSV·PDF·DOCX·GeoJSON·대조표)과 보고서 파일의 보관 기간·삭제 규칙은? 보고서는 동기 생성인가 큐 기반 비동기인가? 파일 백업 범위는? | `docker-compose.yml:70,92`; `V8:101-123`; README:76; `copy/legal.ts:97` |
| 3 | 공공 데이터 적재 스크립트와 장소 | 팀원 가이드·README·data/raw: `scripts/load_data.py all`, `load_gbif.py`, `load_photos.py`, `build_region_elevation.py`, `build_dem_tiles.py`, `seed_sample.py`, `smoke_test.py`, `compare_api.py`, `run-backend.sh`. 아키텍처: 적재 스크립트(Python·GDAL)는 확정. 05: 고도 타일은 "개발 PC에서 복사" | `scripts/`에는 `backup-db.sh`, `install-runner.sh`, `setup-server.sh`, githooks만 있음. compose의 db 포트 5440은 "개발 PC에서 스크립트로 데이터 넣을 때만" | 적재 스크립트는 어느 브랜치·저장소에 있나? 서버 DB에 기준 데이터를 넣는 방식(개발 PC에서 원격 적재 / 서버에서 실행 / 덤프 복원)은? GDAL 실행 환경은 어디인가? | 팀원 가이드 §2·§4; `data/raw/README.md:4`; `.env.example:47-50`; `docker-compose.yml:18-19`; `backend/AGENTS.md:28-29` |
| 4 | 문서 분석(screening)의 AI 사용 | 아키텍처: 종명 찾기는 규칙, LLM 사용은 미정. `.env.example`: `LLM_PROVIDER` rules·api·cli·fixture, 운영은 `rules` 또는 승인된 `api` | `config.py`는 `rules`·`fixture`만 허용, `api`면 시작 실패. compose는 `LLM_API_*`를 screening에 주입. 파싱·추출 기능 없음 | LLM을 쓸지, 쓴다면 제공자·키 관리 주체는? PDF·DOCX 파싱 라이브러리와 메모리 요구는? 분석을 동기 HTTP로 할지 비동기로 할지? | `.env.example:23-32`; `screening/app/config.py:13-15`; `docker-compose.yml:85-90`; 아키텍처 README:19,31 |
| 5 | 도메인·HTTPS·쿠키 Secure | 05: 호스트 nginx + certbot, `COOKIE_SECURE=true`. README: 도메인/HTTPS는 -51·-77 | `COOKIE_SECURE` 기본 false. 서버는 `http://k15c107.p.ssafy.io:8088` | 도메인 확정 시점과 인증서 발급 주체는? HTTPS 전까지 Secure 없는 쿠키로 운영해도 되는가? | `docs/05-deploy-flow.md:24-31`; `.env.example:41-43`; `docs/07-local-full-run.md:102` |
| 6 | 대조표 파일의 서버 전달 | company-workbook: `COMPANY_DIR` 폴더의 최신 `*대조표*.xlsx`를 시작 시 읽음, "컨테이너 경로 연결은 인프라 담당자와 맞춘다". 기능명세 F-33: 관리자가 업로드해 버전 적용 | compose에 `COMPANY_DIR` 마운트 없음(기본 `./data/company`는 컨테이너 안 빈 경로). 업로드 API 없음 | 운영에서 대조표를 폴더로 둘지 업로드로 받을지? 폴더면 어느 볼륨에, 누가 넣나? | `docs/company-workbook.md:8-13`; `application.yml:50-51`; `docker-compose.yml:46-78` |
| 7 | 첫 관리자 계정 | `.env.example`·07: "관리자 자동 생성이 들어가면 사용". 테스트 계정은 SQL로 직접 넣고 운영에는 넣지 않음 | `ADMIN_EMAIL`·`ADMIN_PASSWORD`를 읽기만 함 | 운영 서버의 첫 관리자·컨설턴트 계정은 누가 어떻게 만드나? | `.env.example:19-21`; `application.yml:46-48`; `docs/07-local-full-run.md:43-58` |
| 8 | 관리자 메뉴 구성 | 기능명세 §사용자 역할: 계정 관리 · 레이어 설정 · **활동유형** · 대조표 관리 · 업로드 현황. 화면명세: S-25~S-28(활동유형 없음) | Shell: 계정 · 지도 레이어 · 대조표 · 업로드 현황 · **공시 기준**(`/admin/frameworks`). 활동유형 없음 | "활동유형" 관리 화면이 필요한가(대조표 06에 포함되나)? "공시 기준" 관리 화면은 문서에 추가할 것인가? | 기능명세 §사용자 역할; `Shell.tsx:30-36`; `App.tsx:62-66` |
| 9 | 관리자 첫 화면 주소 | 화면명세 S-25: `/admin/users` | `HOME_PATH.ADMIN = '/admin/accounts'`, 라우트 `admin/accounts` | 주소를 어느 쪽으로 맞출지 | 화면명세 §화면 목록; `roles.ts:14`; `App.tsx:61-62` |
| 10 | 기업 담당자 "사업장 · 공시 기준 설정" 화면 | 문서에 없음(첫 설정은 가입 직후 1회만) | 계정 메뉴에 `/settings` 링크, Blank | 첫 설정 이후 공시 기준을 바꾸는 화면을 둘 것인가? 두면 `org_framework` 갱신 API가 필요 | `Shell.tsx:158-162`; `App.tsx:50-52`; 화면명세 S-03 ③ |
| 11 | 컨설턴트 메뉴·고객사 선택 | 기능명세: 고객 프로젝트 · 모니터링 · 근거 검토. 화면명세 S-07·S-09·S-16은 컨설턴트도 봄 | 메뉴에 모니터링 없음. 진단 화면: "고객사 고르기는 아직 준비 중". 보고서는 `?org=` 임시. 가짜 API는 org 없으면 예시 기업 | 컨설턴트가 고객사를 고르는 UI·API(기업 목록)는 어디에 두나? 모니터링(F-27~29, 추가)을 1단계에 넣나? | `Shell.tsx:29`; `Diagnosis.tsx:25`; `Report.tsx:23-24`; `mockApi.ts:802-803` |
| 12 | 브이월드 "주소 검색" | 기능명세 공통 원칙: 지오코딩 사용 안 함 | `.env.example`: 브이월드 키 용도에 "주소 검색" 포함 | 브이월드 키는 보호지역 받기 전용인가? "주소 검색"은 지워도 되는 옛 표현인가? | 기능명세 §공통 원칙; `.env.example:7-8` |
| 13 | 첫 설정 사용자 유형 | 화면명세 S-03: 공시 담당자 · ESG·환경 담당자 · 경영 기획 · 기타 | 코드: ESG·지속가능경영 / 환경·안전 / 경영기획·재무 / 기타 (`ESG`·`ENV`·`PLANNING`·`OTHER`). 가짜 API는 저장 시 유형 필수, 백엔드는 선택 | 선택지 이름과 필수 여부를 어느 쪽으로 맞출지 | 화면명세 S-03 ①; `api.ts:431-436`; `UserType.java`; `mockApi.ts:787`; `OnboardingRequest.java` |
| 14 | 약관 동의 기록 | 기능명세 F-02: 약관에 동의하면 가입 | 요청에 `agreedTerms`가 있으나 저장 칸 없음("DB 칸은 아직 없음") | 동의 일시·약관 버전을 보관해야 하는가(개인정보 처리 근거)? | `api.ts:320`; `SignupRequest.java:33-35`; `V1:16-30` |
| 15 | 공정·규모·원료의 진단 반영 | 기능명세 F-11: 입력 받음 | 화면 문구: "지금은 기록만 하고 진단 계산에 쓰지 않음. 회사가 반영 방식을 정하면" | 회사 결정 시점은? 반영되면 대조표 열이 늘어나는가? | `copy/diagnosis.ts:34-35`; `mockApi.ts:282-283` |
| 16 | 대응률 세는 단위 | 기능명세 F-15: "근거항목"(대조표 01 B65) | DB·화면은 `indicator` 1행 = 근거항목 1개로 가정. api.ts에 "지표 하나에 근거항목 여러 개면 따로 받아야" TODO | 대조표 07의 근거항목이 `indicator` 1행과 1:1인가? | `api.ts:351-352,381-390`; `V2:193-223` |
| 17 | 보고서 범위(사업장별/기업 전체) | 기능명세 F-15: 사업장별 계산 후 기업 합산. `indicator.site_scoped` 열 있음 | 화면·가짜 API는 "이번에는 기업 전체 한 가지"(사업장별은 나중에 `site` 쿼리) | 1단계에서 사업장별 보고서가 필요한가? 내보내기(F-24) 단위는? | `api.ts:172`; `V2:219`; `V8:112` |
| 18 | 유료 잠금 설정 | 기능명세 F-16: 설정값으로 켜고 끔, 지금은 팀 결정으로 꺼 둠. 06-backend-ddd: 서버가 응답에서 뺌 | `app_setting`에 키 정의 없음. `issue_result.locked`는 "안 씀" | 설정 키 이름과 기본값, 플랜(`FREE`/`PRO`)과의 관계는? | 기능명세 F-16; `V2:239-244`; `V6:64` |
| 19 | 보호지역 초기 레이어 | 기능명세 F-06·F-32: 레이어 목록·색·순서는 관리자가 정함(F-32는 추가). 아키텍처: 적재 → 관리자 등록·공개 뒤 서비스에 씀 | 가짜 API 레이어 7종(국립공원·습지·해양·백두대간·도립공원·상수원·국립공원 주변 3 km). 적재 스크립트 없음 | 1단계 레이어 목록과 출처(브이월드·국립공원공단)는? 관리자 업로드(F-32)가 미구현이면 초기 레이어는 적재 스크립트로 넣는가? | `mockApi.ts:87-102`; `data/raw/README.md:8`; 아키텍처 README:20 |
| 20 | 보호종 사진 호스팅 | 아키텍처: 사진은 위키미디어 공용에서 받음 | `species.photo_url`(외부 URL로 보임), `photo_page` | 사진을 외부 URL로 직접 보여 주나, 서버에 복사해 두나(라이선스·장애 대응)? | `V4:59-62`; `data/raw/README.md:14` |
| 21 | 분석 반경·최소 반경 설정값 | 기능명세 F-09: 1·5·10 km, 보호종은 작은 반경 숨김 | 가짜 API: 판정 반경 5 km, 보호종 5 km부터("2차 멘토링: 5 km로 시작"). `app_setting` 초기값 없음 | 설정 초기값과 바꾸는 주체(관리자 화면?)는? | `mockApi.ts:197-200`; `V9:24` |
| 22 | 문의 전달 수단 | 화면명세 S-15: "담당 컨설턴트에게 전달" | `inquiry` 저장만. 알림 포트(`Notifier`) 구현 없음 | 메일·메신저 등 외부 알림이 필요한가? | 화면명세 S-15 ④; 06-backend-ddd §4 |
| 23 | Google Earth Engine | README 매핑표: "선택, 서비스 계정 JSON을 secrets로 마운트(.env.example 주석)" | `.env.example`에 GEE 항목 없음. 다른 문서·코드에 없음 | 아직 후보인가, 지운 항목인가? | README:78 |
| 24 | 문서 상태 서술의 시점 차이 | 팀원 가이드 §6 "서버 미수령, 자동 배포 없음". 인프라 현황 "기준일 10/12", "CI를 서버 빌드 방식으로 변경" 미완료 | 07 §6: 10/22 서버 기동 완료. `.gitlab-ci.yml`은 이미 서버 빌드 방식 | 오래된 문서를 어느 시점에 갱신할지(인프라 요구사항 문서의 기준으로 07·README를 쓰는 것이 맞는지) | 팀원 가이드:78-81; 인프라 현황:3,25-30; 07:92-105 |
| 25 | Jira 미지정 기능 | F-13, F-16(잠금 자체), F-27, F-28, F-29, F-31, F-32, F-34 | 모두 스키마만 또는 없음 | 1단계에 포함할지, 포함하면 담당·순서는? | 기능명세 §기능 목록 |
| 26 | 프론트 API 계약 "미협의" | — | `mockApi.ts` 상단 표의 모든 주소가 "미협의"(refresh만 반영). `api.ts`에 TODO(API 협의) 14곳 | 백엔드 구현 전에 계약을 확정하는 자리(문서)는 어디인가? | `mockApi.ts:8-29`; `api.ts` TODO |

### 이미 맞춰진 항목 (차이 없음, 참고)
- 가입 즉시 사용(승인 대기 없음): 기능명세 F-02·화면명세 S-02 ↔ V11에서 PENDING 제거, `MemberStatus`에 ACTIVE·DISABLED만. 
- 이메일 대소문자 무시 중복 방지: V10 `lower(email)` 유일 인덱스, `SignupService`가 소문자 정규화.
- 토큰을 브라우저 저장소에 두지 않음: 기능명세 F-01 ↔ HttpOnly 쿠키, `api.ts:3`.
- 이해상충 고지 상시 표시: 기능명세 F-23 ↔ `Report.tsx:62`, 약관 제8조.
- "0이 아니라 데이터 없음": 공통 원칙 ↔ `api.ts`의 `null` 처리(`responseRate: null`, `elevation: null`, `protectedLayer=false`).
- 보호종 좌표 비공개: F-10·F-26 ↔ `SpeciesCard`에 좌표 없음, `SiteNearby.speciesMinRadiusM`.

---

## 부록 A. 화면 주소 ↔ 라우트 대조

| 화면 | 문서 주소 | 코드 라우트 | 상태 |
|---|---|---|---|
| S-01 로그인 / S-02 가입 | `/login`, `/signup` | `Login` 공용 | ✅ |
| S-03 처음 설정 | `/welcome` | `Welcome` | ✅ |
| S-04~S-08 지도 | `/map`, `/map?site=` | `AnalysisPage` + `MapPanel` | 🟡 |
| S-09~S-13 진단 | `/diagnosis` | `Diagnosis` (압력까지) | 🟡 / 이슈·3D ⚪ |
| S-14~S-15 액션 | `/action` | `Blank` | ⚪ |
| S-16~S-20 보고서 | `/report` | `Report` (탭·준비도·목록·고지) | 🟡 / LEAP·내보내기 ⚪ |
| S-21 고객 프로젝트 | `/projects` | `Blank` | ⚪ |
| S-22 프로젝트 상세 | `/projects/:id` | 라우트 없음 | ⚪ |
| S-23 모니터링 | `/monitoring` | 라우트 없음 | ⚪ |
| S-24 근거 검토 | `/review` | `Blank` | ⚪ |
| S-25 계정 관리 | `/admin/users` | `/admin/accounts` `Blank` | ⚪ (주소 차이 #9) |
| S-26 레이어 | `/admin/layers` | `Blank` | ⚪ |
| S-27 대조표 | `/admin/tables` | `Blank` | ⚪ |
| S-28 업로드 현황 | `/admin/uploads` | `Blank` | ⚪ |
| (문서 없음) | — | `/admin/frameworks`, `/settings` `Blank` | ⚪ (#8, #10) |
| 약관·처리방침 | — | `/terms`, `/privacy` | ✅ |

근거: 화면명세서 §화면 목록, `App.tsx:27-73`.

## 부록 B. 담당 (팀원 가이드 §2 기준)

| 폴더 | 담당 |
|---|---|
| `backend/` | 이성훈 (DB·마이그레이션 박한수) |
| `frontend/` | 하서진(분석 화면), 정민규(메뉴 화면) |
| `screening/` | 백승학 |
| `scripts/` (데이터 적재·타일 생성·점검) | 박한수 |
| `docker-compose.yml`, `.gitlab-ci.yml`, `docker/`, `scripts/*.sh` | 김주형·박한수 |

## 부록 C. 이 분석의 한계

- Jira 이슈 본문, 회사 기능명세·대조표 원문, ERDCloud를 보지 않았으므로 "문서상 계획"은 저장소 문서에 적힌 범위다.
- 코드 줄 번호는 커밋 `e2861a5` 기준이다. 이후 커밋에서 바뀔 수 있다.
- 가짜 API(`mockApi.ts`)의 수치·상한(20곳, 5 km 등)은 백엔드와 미협의 상태의 가정이며 확정값이 아니다.
