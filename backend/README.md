# Terre 백엔드

현재 Java 코드는 15개 도메인으로 나뉜다. 구조 규칙은 [DDD 안내](../docs/06-backend-ddd.md)를 참고한다.

## 계층 방향

```text
presentation → application → model ← infrastructure
```

## 도메인 간 의존관계

화살표는 출발 도메인이 도착 도메인의 Java 타입을 import한다는 뜻이다.
한 도메인이 여러 그림에 다시 나타날 수 있다. 빨간 선은 상대 도메인의 `model` 또는 `infrastructure`를 직접 가져오는 관계다.
분홍색 `setting`·`species`는 서로를 참조하는 순환 관계다.

### 회원

```mermaid
flowchart LR
  disclosure["공시 기준·지표<br/>disclosure"]
  member["회원(계정)<br/>member"]
  organization["기업<br/>organization"]
  member -->|사용| disclosure
  member -->|model 직접 참조| organization
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class disclosure,member,organization domain
  linkStyle 1 stroke:#C0392B,stroke-width:2px
```

### 사업장·지역

```mermaid
flowchart LR
  organization["기업<br/>organization"]
  reference["기준표<br/>reference"]
  region["행정경계<br/>region"]
  setting["설정<br/>setting"]
  site["사업장<br/>site"]
  species["생물종<br/>species"]
  region -->|사용| species
  site -->|사용| organization
  site -->|사용| reference
  site -->|사용| region
  site -->|사용| setting
  site -->|model 직접 참조| species
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class organization,reference,region,site domain
  class setting,species cycle
  linkStyle 5 stroke:#C0392B,stroke-width:2px
```

### 생물종·설정

```mermaid
flowchart LR
  project["고객 프로젝트<br/>project"]
  setting["설정<br/>setting"]
  species["생물종<br/>species"]
  setting -->|사용| species
  species -->|model 직접 참조| project
  species -->|사용| setting
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class project domain
  class setting,species cycle
  linkStyle 1 stroke:#C0392B,stroke-width:2px
```

### 기준표·근거

```mermaid
flowchart LR
  disclosure["공시 기준·지표<br/>disclosure"]
  evidence["근거<br/>evidence"]
  organization["기업<br/>organization"]
  reference["기준표<br/>reference"]
  site["사업장<br/>site"]
  evidence -->|사용| disclosure
  evidence -->|사용| organization
  evidence -->|사용| site
  reference -->|사용| disclosure
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class disclosure,evidence,organization,reference,site domain
```

### 진단·문의

```mermaid
flowchart LR
  assessment["진단<br/>assessment"]
  evidence["근거<br/>evidence"]
  inquiry["프로젝트 문의<br/>inquiry"]
  reference["기준표<br/>reference"]
  setting["설정<br/>setting"]
  site["사업장<br/>site"]
  species["생물종<br/>species"]
  assessment -->|사용| evidence
  assessment -->|사용| reference
  assessment -->|사용| setting
  assessment -->|사용| site
  assessment -->|사용| species
  inquiry -->|사용| assessment
  inquiry -->|사용| setting
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class assessment,evidence,inquiry,reference,site domain
  class setting,species cycle
```

### 보고서

```mermaid
flowchart LR
  assessment["진단<br/>assessment"]
  disclosure["공시 기준·지표<br/>disclosure"]
  evidence["근거<br/>evidence"]
  organization["기업<br/>organization"]
  reference["기준표<br/>reference"]
  region["행정경계<br/>region"]
  report["보고서<br/>report"]
  setting["설정<br/>setting"]
  site["사업장<br/>site"]
  report -->|사용| assessment
  report -->|사용| disclosure
  report -->|사용| evidence
  report -->|사용| organization
  report -->|사용| reference
  report -->|사용| region
  report -->|사용| setting
  report -->|사용| site
  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337
  class assessment,disclosure,evidence,organization,reference,region,report,site domain
  class setting cycle
```

### 다른 도메인과 직접 import가 없는 곳

`map` · `protectedarea`

### 연결 목록

숫자는 코드의 import 구문 수다. 같은 두 도메인 사이에 여러 계층의 관계가 있으면 각각 표시한다.

| 쓰는 쪽 | 쓰이는 쪽 | 계층 | import 수 |
| --- | --- | --- | ---: |
| `assessment` | `evidence` | `application` | 1 |
| `assessment` | `reference` | `application` | 5 |
| `assessment` | `setting` | `application` | 4 |
| `assessment` | `site` | `application` | 4 |
| `assessment` | `species` | `application` | 2 |
| `evidence` | `disclosure` | `application` | 5 |
| `evidence` | `organization` | `application` | 2 |
| `evidence` | `site` | `application` | 4 |
| `inquiry` | `assessment` | `application` | 2 |
| `inquiry` | `setting` | `application` | 1 |
| `member` | `disclosure` | `application` | 1 |
| `member` | `organization` | `application` | 1 |
| `member` | `organization` | `model` ⚠️ | 1 |
| `reference` | `disclosure` | `application` | 4 |
| `region` | `species` | `application` | 3 |
| `report` | `assessment` | `application` | 4 |
| `report` | `disclosure` | `application` | 6 |
| `report` | `evidence` | `application` | 8 |
| `report` | `organization` | `application` | 3 |
| `report` | `reference` | `application` | 4 |
| `report` | `region` | `application` | 1 |
| `report` | `setting` | `application` | 2 |
| `report` | `site` | `application` | 4 |
| `setting` | `species` | `application` | 1 |
| `site` | `organization` | `application` | 1 |
| `site` | `reference` | `application` | 2 |
| `site` | `region` | `application` | 3 |
| `site` | `setting` | `application` | 1 |
| `site` | `species` | `application` | 1 |
| `site` | `species` | `model` ⚠️ | 1 |
| `species` | `project` | `model` ⚠️ | 1 |
| `species` | `setting` | `application` | 2 |

### 계층 규칙과 다른 직접 참조

| 파일 | 가져오는 계층 |
| --- | --- |
| `member/application/MeService.java` | `organization.model` |
| `site/application/SiteNearbyService.java` | `species.model` |
| `species/application/DocumentCandidateService.java` | `project.model` |

## 도메인별 모델 그림

각 README에는 해당 `model` 패키지의 최상위 타입이 색상별로 표시된다.

| 도메인 | 이름 | Java 파일 |
| --- | --- | ---: |
| [`assessment`](src/main/java/kr/terre/domain/assessment/README.md) | 진단 | 42 |
| [`disclosure`](src/main/java/kr/terre/domain/disclosure/README.md) | 공시 기준·지표 | 46 |
| [`evidence`](src/main/java/kr/terre/domain/evidence/README.md) | 근거 | 75 |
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

## 다시 생성하기

```bash
python scripts/gen_backend_docs.py
```

코드의 타입이나 import가 바뀌면 이 명령을 다시 실행한다.
