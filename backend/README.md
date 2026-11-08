# Terre 백엔드

Spring Boot · Java 17 · PostgreSQL(PostGIS) · Flyway. 도메인 15개로 나뉜다.

규칙의 원본은 [docs/06-backend-ddd.md](../docs/06-backend-ddd.md)다.
이 문서는 **지금 코드가 실제로 어떤 모양인지**를 보여 준다 — 그래야 규칙과 현실이 갈릴 때 보인다.

## 계층

```
presentation → application → model ← infrastructure
```

| 계층 | 두는 것 | 두지 않는 것 |
| --- | --- | --- |
| presentation | 요청 검증 · 응답 변환 · HTTP 상태 | 업무 규칙 · 권한 판단 · 저장소 직접 호출 |
| application | 유스케이스 · 트랜잭션 경계 · 권한 판단 | 업무 규칙의 세부 계산 |
| model | 업무 규칙 · 값 객체 · 포트(interface) | Spring · JPA · Jackson · HTTP |
| infrastructure | 포트 구현 · SQL · 외부 연동 | 업무 판단 |

`model` 은 아무것도 모른다. `infrastructure` 와 `presentation` 은 안쪽을 향해서만 의존하고 서로는 모른다.

**다른 도메인은 그 도메인의 `application` 공개 서비스로만 부른다.**

## 도메인 의존관계

빨간 선은 규칙을 어기고 다른 도메인의 안쪽 계층을 직접 부르는 연결이다.

```mermaid
flowchart TD
  subgraph knot["서로 물고 도는 묶음 — 층을 세울 수 없다"]
    evidence["근거<br/><code>evidence</code>"]
    region["행정경계<br/><code>region</code>"]
    setting["설정<br/><code>setting</code>"]
    site["사업장<br/><code>site</code>"]
    species["생물종<br/><code>species</code>"]
  end
  assessment["진단<br/><code>assessment</code>"]
  disclosure["공시 기준·지표<br/><code>disclosure</code>"]
  inquiry["프로젝트 문의<br/><code>inquiry</code>"]
  map["지도 레이어<br/><code>map</code>"]
  member["회원(계정)<br/><code>member</code>"]
  organization["기업<br/><code>organization</code>"]
  project["고객 프로젝트<br/><code>project</code>"]
  protectedarea["보호지역<br/><code>protectedarea</code>"]
  reference["기준표<br/><code>reference</code>"]
  report["보고서<br/><code>report</code>"]
  assessment --> evidence
  assessment --> reference
  assessment --> setting
  assessment --> site
  assessment --> species
  evidence --> disclosure
  evidence --> organization
  evidence --> site
  inquiry --> assessment
  inquiry --> setting
  member --> disclosure
  member --> organization
  reference --> disclosure
  region --> species
  report --> assessment
  report --> disclosure
  report --> evidence
  report --> organization
  report --> reference
  report --> region
  report --> setting
  report --> site
  setting --> species
  site --> organization
  site --> reference
  site --> region
  site --> setting
  site --> species
  species --> evidence
  species --> project
  species --> setting
  linkStyle 11,27,28,29 stroke:#c0392b,stroke-width:2px
```

### 서로 물고 도는 묶음

`evidence` · `region` · `setting` · `site` · `species` 가 서로를 부른다. 한 묶음 안에서는 누가 먼저인지 정할 수 없어 층으로 세울 수 없고, 하나를 고치면 나머지가 같이 흔들린다.

아래 층은 이 묶음을 한 덩어리로 접고 센 것이다.

| 층 | 도메인 |
| --- | --- |
| 4 | `inquiry` · `report` |
| 3 | `assessment` |
| 2 | `evidence` · `region` · `setting` · `site` · `species` |
| 1 | `member` · `reference` |
| 0 | `disclosure` · `map` · `organization` · `project` · `protectedarea` |

### 연결 목록

| 쓰는 쪽 | 쓰이는 쪽 | 거쳐 가는 계층 | 곳 |
| --- | --- | --- | --- |
| `report` | `evidence` | `application` | 8 |
| `assessment` | `reference` | `application` | 6 |
| `report` | `disclosure` | `application` | 6 |
| `evidence` | `disclosure` | `application` | 5 |
| `assessment` | `setting` | `application` | 4 |
| `assessment` | `site` | `application` | 4 |
| `evidence` | `site` | `application` | 4 |
| `reference` | `disclosure` | `application` | 4 |
| `report` | `assessment` | `application` | 4 |
| `report` | `reference` | `application` | 4 |
| `report` | `site` | `application` | 4 |
| `region` | `species` | `application` | 3 |
| `report` | `organization` | `application` | 3 |
| `site` | `region` | `application` | 3 |
| `assessment` | `species` | `application` | 2 |
| `evidence` | `organization` | `application` | 2 |
| `inquiry` | `assessment` | `application` | 2 |
| `report` | `setting` | `application` | 2 |
| `site` | `reference` | `application` | 2 |
| `species` | `setting` | `application` | 2 |
| `assessment` | `evidence` | `application` | 1 |
| `inquiry` | `setting` | `application` | 1 |
| `member` | `disclosure` | `application` | 1 |
| `member` | `organization` | `application` | 1 |
| `member` | `organization` | `model` ⚠️ | 1 |
| `report` | `region` | `application` | 1 |
| `setting` | `species` | `application` | 1 |
| `site` | `organization` | `application` | 1 |
| `site` | `setting` | `application` | 1 |
| `site` | `species` | `application` | 1 |
| `site` | `species` | `model` ⚠️ | 1 |
| `species` | `evidence` | `model` ⚠️ | 1 |
| `species` | `project` | `model` ⚠️ | 1 |

### 지금 규칙을 어기는 곳

| 어기는 파일 | 가져다 쓰는 것 |
| --- | --- |
| `member/application/MeService.java` | `organization` 의 `model` |
| `site/application/SiteNearbyService.java` | `species` 의 `model` |
| `species/application/DocumentCandidateService.java` | `evidence` 의 `model` |
| `species/application/DocumentCandidateService.java` | `project` 의 `model` |

## 도메인 목록

| 도메인 | 이름 | 파일 |
| --- | --- | --- |
| [`assessment`](src/main/java/kr/terre/domain/assessment/README.md) | 진단 | 47 |
| [`disclosure`](src/main/java/kr/terre/domain/disclosure/README.md) | 공시 기준·지표 | 46 |
| [`evidence`](src/main/java/kr/terre/domain/evidence/README.md) | 근거 | 76 |
| [`inquiry`](src/main/java/kr/terre/domain/inquiry/README.md) | 프로젝트 문의 | 17 |
| [`map`](src/main/java/kr/terre/domain/map/README.md) | 지도 레이어 | 19 |
| [`member`](src/main/java/kr/terre/domain/member/README.md) | 회원(계정) | 38 |
| [`organization`](src/main/java/kr/terre/domain/organization/README.md) | 기업 | 11 |
| [`project`](src/main/java/kr/terre/domain/project/README.md) | 고객 프로젝트 | 31 |
| [`protectedarea`](src/main/java/kr/terre/domain/protectedarea/README.md) | 보호지역 | 10 |
| [`reference`](src/main/java/kr/terre/domain/reference/README.md) | 기준표 | 110 |
| [`region`](src/main/java/kr/terre/domain/region/README.md) | 행정경계 | 32 |
| [`report`](src/main/java/kr/terre/domain/report/README.md) | 보고서 | 37 |
| [`setting`](src/main/java/kr/terre/domain/setting/README.md) | 설정 | 17 |
| [`site`](src/main/java/kr/terre/domain/site/README.md) | 사업장 | 45 |
| [`species`](src/main/java/kr/terre/domain/species/README.md) | 생물종 | 44 |

## 이 문서 다시 만들기

```bash
python scripts/gen_backend_docs.py
```

손으로 고치지 않는다. 구조를 바꾸면 이 명령을 다시 돌려 코드와 맞춘다.
