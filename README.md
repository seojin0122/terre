<div align="center">

<img src="frontend/public/brand/terre_app_icon.svg" width="88" alt="Terre" />

# Terre

**공장 주소만 넣으면, 주변 자연이 한눈에.**

기업 사업장 위치를 기준으로 주변 보호지역 · 멸종위기종 · 지형을 보여 주고,
업종과 위치로 자연 관련 이슈를 진단해 공시(TNFD 등) 보고서 준비까지 잇는 웹 서비스입니다.

SSAFY 15기 자율 프로젝트 · 기업연계 · 2026.10.12 ~ 2026.11.18 · 6인

`React 19` `TypeScript` `MapLibre GL` `Spring Boot 4` `PostgreSQL 17 + PostGIS 3.5` `FastAPI` `PaddleOCR` `Docker Compose` `GitLab CI`

</div>

<br />

![기업 담당자 홈: 지도 → 진단 → 액션 → 보고서 4단계와 사업장 요약](exec/verification/01_복원_기업홈.jpg)

> 화면의 회사 · 사업장 · 수치는 모두 시연용 합성 자료입니다.

<br />

## 목차

1. [왜 만들었나](#왜-만들었나)
2. [주요 기능](#주요-기능)
3. [진단은 이렇게 계산합니다](#진단은-이렇게-계산합니다)
4. [아키텍처](#아키텍처)
5. [기술 스택](#기술-스택)
6. [데이터와 출처](#데이터와-출처)
7. [성능 측정과 개선](#성능-측정과-개선)
8. [테스트 · 배포](#테스트--배포)
9. [실행 방법](#실행-방법)
10. [저장소 구조](#저장소-구조)
11. [팀과 역할](#팀과-역할)
12. [내가 맡은 일](#내가-맡은-일)
13. [한계와 다음 단계](#한계와-다음-단계)

<br />

## 왜 만들었나

자연 관련 공시는 "당신의 사업장 주변에 어떤 자연이 있고, 사업이 그 자연에 어떤 압력을 주는가"를 묻습니다.
그런데 답에 필요한 자료는 기관마다 흩어져 있습니다. 보호지역 경계, 국가생물종목록, 멸종위기종 목록, 고도 자료가 모두 다른 곳에, 다른 형식으로 있습니다.

Terre는 이 자료를 미리 모아 두고, 담당자가 **사업장 위치와 업종만 넣으면** 다음 순서로 진행하게 합니다.

```
지도(주변 자연 확인) → 진단(우선 확인할 이슈) → 액션(대응 활동 · 문의) → 보고서(공시 항목별 근거 · PDF/Excel)
```

이 순서는 TNFD의 LEAP 접근(Locate → Evaluate → Assess → Prepare)을 따릅니다.

<br />

## 주요 기능

### 역할 3개

| 역할 | 하는 일 |
|---|---|
| **기업 담당자** | 사업장 등록, 지도 · 진단 · 액션 · 보고서, 사업장 문서 등록과 AI 근거 찾기 |
| **컨설턴트** | 담당 고객 프로젝트, 현장 관측 기록(CSV) 등록 · 모니터링, 종 후보 근거 검토 |
| **시스템 관리자** | 고객사를 골라 그 기업 화면 그대로 보기, 계정 · 권한, 공시 기준, 활동유형 · 대조표, 지도 레이어, 기준 자료 관리 |

### 지도 — 사업장 주변 자연 확인

![지도: 사업장 반경과 보호지역](exec/verification/02_복원_지도.jpg)

- 행정구역 검색, 읍면동을 눌러 그 지역의 보호지역 겹침 · 면적 · 고도 · 기록된 보호종 요약 보기(여러 곳 함께 고르기 가능)
- 사업장을 고르면 반경 1 · 5 · 10 km 안 보호지역 거리 · 겹친 면적 집계
- 레이어 켜고 끄기: 보호지역 종류별, 행정경계, 고도 음영(Copernicus DEM), 반경
- **일반지도 · 위성지도 선택**: 위성 영상은 서버가 브이월드에서 그때그때 받아 넘기고 저장하지 않습니다(로그인한 사용자만)
- 보호종 카드는 사진 저작자 · 라이선스를 함께 보여 주고, 기업 담당자 화면에는 정확한 관측 좌표를 표시하지 않습니다

### 진단 — 우선 확인할 이슈

![진단: 우선 확인 이슈와 3D 거리 지도](exec/verification/03_복원_진단.jpg)

- 업종(KSIC) · 공정 · 규모 · 원료를 넣고 저장하면 진단
- 우선 확인 · 확인 · 참고 그룹으로 이슈를 나누어 보여 줍니다(하나의 위험 점수로 줄이지 않습니다)
- 압력별로 "압력 점수 × 위치 점수" 계산 근거를 펼쳐 볼 수 있습니다
- 사업장 둘레를 육각형 칸으로 나눈 **3D 거리 지도**(가까운 보호지역일수록 붉고 높게)
- 다시 진단해도 이전 결과는 이력으로 남습니다

### 액션 · 보고서

| 액션 | 보고서 |
|---|---|
| ![액션](exec/verification/04_복원_액션.jpg) | ![보고서](exec/verification/05_복원_기업전체_보고서.jpg) |

- **액션**: 진단 이슈에 맞는 보전 · 저감 활동 추천, 활동별 문의 접수
- **보고서**: 기업이 따르는 공시 기준(TNFD 권고 공시 · GRI 101 · ESRS E4)의 항목마다 근거 입력 · 파일 첨부 · 못 채운 이유 기록, 대응률 표시, 기업 전체 · 사업장별 **PDF · Excel 내보내기**

### AI 문서 분석 — 사업장 문서에서 공시 근거 후보 찾기

- 사후환경영향조사서 같은 문서(PDF · PNG · JPG)를 사업장에 올리면 근거 후보를 찾습니다
- 스캔본은 **PaddleOCR(PP-OCRv5, 한국어)** 작업자가 글자와 위치를 읽고, **SSAFY GMS(LLM)** 가 공시 항목과 연결한 후보를 만듭니다
- 후보마다 원문 쪽 · 인용 · 수치를 보여 주고, **사람이 확인해 저장할 때만 근거가 됩니다**(AI 결과가 곧바로 공시 충족이 되지 않습니다)
- 담당 컨설턴트도 열람 권한이 있는 문서의 분석을 요청 · 확인할 수 있습니다

### 관리자 작업 공간

| 고객사 조회 | 컨설턴트 프로젝트 |
|---|---|
| ![관리자 고객사 조회](exec/verification/08_복원_관리자_고객사.jpg) | ![컨설턴트 프로젝트](exec/verification/10_복원_컨설턴트_프로젝트.jpg) |

- 관리자가 고객사를 고르면 그 기업의 지도 · 진단 · 액션 · 보고서를 그대로 봅니다(실제 로그인 역할은 바뀌지 않습니다)
- 메뉴를 오가도 고객사 · 사업장 선택과 화면별 지도 위치를 기억하고, 저장하지 않은 입력이 있으면 이동 전에 묻습니다

<br />

## 진단은 이렇게 계산합니다

```mermaid
flowchart LR
    A[업종 KSIC] -->|ISIC Rev.5 연계| B[업종별<br/>잠재 압력 13개<br/>대조표]
    C[사업장 위치] -->|반경 안 보호지역<br/>거리 · 겹침| D[위치 민감도]
    B --> E["압력 점수 × 위치 점수"]
    D --> E
    E --> F[우선 확인<br/>확인<br/>참고]
```

- 업종을 국제 분류(ISIC Rev.5)로 연결하고, 업종이 자연에 주는 잠재 압력(토지 이용 면적, 물 사용량, 소음 · 빛 교란, 오염물질 배출 등 13개)을 대조표에서 읽습니다
- 사업장 주변 보호지역과의 거리 · 겹침으로 위치 민감도를 정합니다
- 둘을 곱한 값으로 이슈를 세 그룹으로 나눕니다
- 결과는 업종과 위치로 산정한 **잠재 값(Potential)** 이라서, 화면마다 "공시에 쓰기 전 담당 컨설턴트 확인"을 함께 안내합니다

<br />

## 아키텍처

```mermaid
flowchart TB
    U([사용자 브라우저])
    OSM[(OpenStreetMap<br/>일반지도 타일)]
    OCR["OCR 작업자<br/>PaddleOCR<br/>CPU"]
    U -.-> OSM
    U -->|HTTPS<br/>호스트 nginx| W["web · nginx<br/>React 화면<br/>/api 프록시<br/>타일 캐시"]
    OCR -->|HTTPS 임대 API로<br/>파일만 받아 판독| W
    W -->|/api| B["backend<br/>Spring Boot 4<br/>도메인 15개<br/>JWT 쿠키 인증"]
    subgraph compose [EC2 · Docker Compose]
        W
        B
        DB[("PostgreSQL 17<br/>PostGIS 3.5")]
        R[("Redis 7")]
        S3[("RustFS<br/>첨부 원본")]
        SC["screening<br/>FastAPI<br/>문서 분석"]
    end
    B --> DB
    B --> R
    B --> S3
    B --> SC
    SC -->|Responses API| GMS[(SSAFY GMS)]
    B -.->|위성 타일 중계<br/>저장 안 함| VW[(브이월드<br/>WMTS)]
```

- **자체 지도 타일**: 보호지역 · 행정경계는 적재한 DB에서 PostGIS `ST_AsMVT`로 벡터 타일을 만들고, 고도는 미리 만든 Terrarium PNG를 제공합니다
- **OCR 작업자 분리**: OCR은 메인 서버와 떨어진 별도 프로세스로, DB · 파일 저장소에 직접 접속하지 않고 임대받은 파일만 HTTPS로 받아 처리합니다
- **백엔드 구조**: `presentation → application → model ← infrastructure` 계층, 도메인 15개(회원 · 조직 · 사업장 · 지역 · 보호지역 · 생물종 · 지도 · 기준표 · 진단 · 근거 · 공시 기준 · 문의 · 보고서 · 프로젝트 · 설정). 도메인 간 의존 그림은 [backend/README.md](backend/README.md)
- DB 스키마는 Flyway 마이그레이션(V1 ~ V37)으로 관리합니다

<br />

## 기술 스택

| 영역 | 기술 |
|---|---|
| Frontend | React 19, TypeScript, Vite, React Router 7, MapLibre GL JS 6, h3-js |
| Backend | Java 17, Spring Boot 4.1, Spring Security(OAuth2 Resource Server · JWT), Spring Data JPA · JDBC, Flyway, Apache POI(Excel), OpenPDF(PDF), AWS SDK S3 |
| Data | PostgreSQL 17, PostGIS 3.5, pg_trgm, Redis 7, RustFS(S3 호환) |
| AI · 문서 | Python 3.12, FastAPI, PaddleOCR 3.7(PP-OCRv5 한국어), SSAFY GMS(Responses API) |
| Infra | AWS EC2(Ubuntu 24.04), Docker Compose, nginx, GitLab CI/CD(Runner: docker · shell), Jira |
| Test | JUnit 5 · MockMvc, Node test runner(+ Vite SSR), pytest, k6(부하) |

<br />

## 데이터와 출처

| 자료 | 제공처 |
|---|---|
| 보호지역 | 국토교통부(브이월드 제공) · 국립공원공단 |
| 행정경계 | 통계청 SGIS(공공누리 1유형), vuski/admdongkor |
| 국가생물종목록 | 국가생물다양성 정보공유체계(2025 v1.0) |
| 멸종위기종 | 공공데이터포털 멸종위기 야생생물 목록 |
| 관측 후보 | GBIF 다운로드(라이선스 · 좌표 오차 기준으로 걸러 후보로만 적재) |
| 종 사진 | Wikidata → Wikimedia Commons(사진별 저작자 · 라이선스 · 원본 페이지 보관, NC · ND 제외) |
| 고도 | Copernicus DEM GLO-30 |
| 일반지도 | © OpenStreetMap 기여자 |
| 위성지도 | 국토교통부(브이월드 제공), 실시간 표출만 · 서버 저장 없음 |

- 출처와 기준일은 화면의 지도 아래 · "데이터 출처"에 늘 표시합니다
- 협력 기업이 제공한 원본 자료 · 대조표 값과 실제 회원 정보는 이 저장소에 없습니다. 시연 DB는 기능 재현용 합성 자료입니다

<br />

## 성능 측정과 개선

배포 서버(EC2 t3.xlarge)에 k6로 동시 사용자 50 · 100 · 200명 부하를 걸어 **조회 흐름 두 가지**(지도 열기, 사업장 분석)를 측정했습니다.

**1차 측정(11/05)에서 찾은 병목**
- 사업장 주변 분석 쿼리 하나가 DB 연결을 수십 초씩 잡아, 연결 10개가 모두 묶이면서 목록 · 상세 · 타일 요청까지 연쇄 실패
- 벡터 타일을 요청마다 DB에서 새로 만들어 DB CPU가 4코어를 모두 사용(최고 398%)

**조치**: 행정경계 · 고도 타일 nginx 캐시, 헬스체크와 DB 핑 분리 등

| 항목 | 1차(11/05) | 재측정(11/09) |
|---|---:|---:|
| 사업장 분석 50명 오류율 | 2.8% | **0.0%** |
| 주변 분석 p95(50명) | 17 ~ 60초 구간 | **3.46초** |
| 사업장 목록 · 상세 p95(50명) | 18 ~ 50초 구간 | **4.05초 · 4.01초** |
| 컨테이너 재시작 · OOM | 없음 | 없음 |

> 두 측정은 배포 버전 · 유지 시간 · 캐시 조건이 달라 엄밀한 개선율로 보지 않습니다. 동시 50명 기준 응답 목표(1 ~ 3초)는 아직 다 충족하지 못했습니다. 자세한 기록: [docs/09-load-test.md](docs/09-load-test.md)

**지역 요약 보호지역 계산**: 시군구별 보호지역 겹침을 자료 적재 때 미리 계산해 두고, 요청 때는 더하기만 하도록 바꿨습니다. 시군구를 한 번 누를 때 평균 **0.89초 → 0.065초(약 14배)**, 요청 경로의 공간 연산 0개(개발 PC · 운영 자료 사본 기준). [docs/region-protected-overlap-165.md](docs/region-protected-overlap-165.md)

<br />

## 테스트 · 배포

```
push(feature) → MR(리뷰어 승인 1명 · 최신 develop 위 Rebase) → develop 머지
   └→ GitLab CI: docs-check · nginx-proxy-test · backend-test · backend-integration-test
                 · frontend-test · screening-test · scripts-test → deploy-dev(자동) · rollback(수동)
```

- 테스트는 docker Runner에서, 배포는 서버의 shell Runner가 이미지를 직접 빌드해 Compose로 올립니다
- 브랜치 이름 · 커밋 형식은 Git 훅으로 검사하고, 커밋 · MR은 Jira 이슈와 연결합니다
- 제출 전에는 새 빈 DB에 시연 DB를 실제로 복원해, 세 역할 로그인 · 주요 흐름, 복원 후 API 57건, PDF · Excel 6개를 확인했습니다([exec/verification](exec/verification/검증결과.md))

<br />

## 실행 방법

### A. 시연 DB로 바로 보기(권장)

합성 자료가 든 시연 DB를 새 Compose 프로젝트에 복원합니다. Docker · Compose와 Python 3.12가 필요합니다.

```bash
# 1) 소스 · 제출 폴더 밖에 환경 파일을 만든다(변수 예시: exec/runtime/README.md)
# 2) 사전 검사 → 실제 복원
bash exec/runtime/restore-submission.sh \
  --source-dir /path/to/terre --env-file /path/to/private/restore.env \
  --project-name terre-demo --preflight-only
bash exec/runtime/restore-submission.sh \
  --source-dir /path/to/terre --env-file /path/to/private/restore.env \
  --project-name terre-demo
```

Windows는 `exec/runtime/Restore-Submission.ps1`을 같은 순서로 실행합니다. 복원 중 정한 연습용 암호로 아래 계정에 로그인합니다.

| 역할 | 계정 |
|---|---|
| 시스템 관리자 | `admin@demo.terre.test` |
| 컨설턴트 | `consultant@demo.terre.test` |
| 기업 담당자 | `corp@demo.terre.test` |

### B. 빈 환경에서 직접 띄우기

```bash
cp .env.example .env          # DB · JWT · 저장소 값 채우기
docker compose --env-file .env --profile app up -d --build
# http://localhost:8088
```

빈 DB에는 공공 자료 적재(`scripts/download_public_data.py`, `scripts/load_data.py`)와 첫 관리자 지정이 필요합니다. 위성지도는 `VWORLD_API_KEY`, AI 문서 분석은 GMS 키 · OCR 작업자가 있어야 켜집니다.

- 빌드 · 배포 전체 안내: [exec/01_빌드_배포_포팅매뉴얼.md](exec/01_빌드_배포_포팅매뉴얼.md)
- 외부 서비스 설정: [exec/02_외부서비스_설정.md](exec/02_외부서비스_설정.md)
- 시연 순서: [exec/04_시연_시나리오.md](exec/04_시연_시나리오.md)

<br />

## 저장소 구조

```
backend/      Spring Boot API (domain/ 15개 도메인, renewal/ 화면 API, Flyway 마이그레이션)
frontend/     React 화면 (src/renewal: 지도 · 진단 · 액션 · 보고서 · 관리자, lib/map: MapLibre 제어)
screening/    FastAPI 문서 분석 · OCR 작업자
scripts/      공공 자료 내려받기 · 적재, DEM 타일 생성, 부하 테스트(k6), 서버 설정
docker/       호스트 nginx 설정 예시
docs/         설계 · 기능별 구현 · 검증 기록
exec/         제출용 빌드 · 배포 설명서, 시연 DB 복원 도구, 검증 결과
```

<br />

## 팀과 역할

| 이름 | 역할 |
|---|---|
| **하서진** | 팀장 · PM, Frontend(분석 화면: 지도 · 진단 · 액션 · 보고서), 통합 QA |
| 정민규 | Frontend(메뉴 화면) |
| 이성훈 | Backend |
| 백승학 | AI(문서 분석 · OCR), Backend |
| 박한수 | DB · 마이그레이션, 데이터 적재 스크립트, 부하 테스트, 배포 |
| 김주형 | Infra(서버 · HTTPS · OCR 배포) |

<br />

## 내가 맡은 일

> Claude Code · Codex 같은 AI 코딩 도구로 구현하고, 결과는 테스트 · 코드 리뷰 · 실제 브라우저 확인으로 검증했습니다.

**팀장 · PM**
- 협력 기업과 정기 멘토링을 준비하고, 기능 명세 · 멘토 요청을 반영 범위와 일정으로 정리해 회신
- 협업 규칙(브랜치 · 커밋 · MR) 합의, 팀원 MR 리뷰, 전체 업무 흐름 최종 통합 QA

**Frontend — 분석 화면**
- 지도: 행정구역 검색, 여러 읍면동 함께 고르기와 지역 요약, 사업장 점 · 영역 · 분석 반경, 보호종 사진 카드, 레이어 · 고도 음영, 지도 · 진단 카드 접기
- 진단: 사업 활동 정보 입력 · 저장 후 진단, 잠재 압력 13개와 이슈 그룹 표시, **육각형 3D 거리 지도**
- 액션 · 보고서: 활동 추천 · 문의, 공시 기준별 근거 입력 · 대응률, 지도부터 보고서까지 선택 사업장을 잇는 흐름
- 관리자 작업 공간: 고객사 선택으로 기업 화면 조회, 메뉴 이동 간 상태 유지, 저장하지 않은 입력 보호(라우터 단에서 모든 이동 차단)

**Backend · 연결**
- 보고서 스냅샷 · PDF · Excel 생성, 근거 입력 · 첨부 API, 공시 기준 바꾸기, 진단 기반 문의 접수
- 육각 지도 거리 · 종 격자 API, 문서 분석 작업과 OCR 검증 경로 연결
- **위성지도**: 브이월드 WMTS를 인증키를 숨긴 채 저장 없이 중계하는 타일 API와 화면 전환
- 제출용 빌드 · 복원 설명서와 시연 DB 복원 검증(`exec/`)

<br />

## 한계와 다음 단계

- 진단 값은 업종 · 위치 기반 잠재 값입니다. 사업장의 실측 자료(현장 소음 · 수질 등)를 진단 항목에 연결하는 기능은 다음 단계로 남겼습니다
- 외부 AI로 문서를 보내기 전 개인정보(이름 · 연락처 등)를 서비스 안에서 먼저 가리는 처리가 필요합니다
- 부하 측정에서 동시 50명 응답 목표를 아직 다 충족하지 못했습니다. 지역 요약 · 공간 조회 쿼리와 DB 연결 사용을 더 다듬은 뒤 같은 조건으로 재측정할 계획입니다
- 위성지도 인증키는 서버 설정으로 분리해 운영 때 기업 명의 키로 바꿀 수 있습니다. 일반지도 배경(OpenStreetMap 공개 타일)은 운영 규모에 맞춰 상용 지도 API로 바꾸는 것을 검토해야 합니다
