# 생물종 (`species`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 4 |
| `application` | 8 |
| `model` | 17 |
| `infrastructure` | 15 |
| **합계** | **44** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  CandidateDocumentStore["CandidateDocumentStore"]
  NearbySpeciesRepository["NearbySpeciesRepository"]
  NearbySpeciesSummary["NearbySpeciesSummary"]
  ObservedPrecision["ObservedPrecision"]
  RegionSpecies["RegionSpecies"]
  RegionSpeciesRepository["RegionSpeciesRepository"]
  SpeciesCardPolicy["SpeciesCardPolicy"]
  SpeciesDisplayRepository["SpeciesDisplayRepository"]
  SpeciesDisplaySelection["SpeciesDisplaySelection"]
  NearbySpeciesRepository --> NearbySpeciesSummary
  RegionSpecies --> SpeciesCardPolicy
  RegionSpeciesRepository --> RegionSpecies
  SpeciesCardPolicy --> RegionSpecies
  SpeciesDisplayRepository --> SpeciesDisplaySelection
  SpeciesDisplaySelection --> RegionSpecies
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class NearbySpeciesSummary,RegionSpecies,SpeciesCardPolicy,SpeciesDisplaySelection value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CandidateDocumentStore,NearbySpeciesRepository,RegionSpeciesRepository,SpeciesDisplayRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ObservedPrecision state
```

### 모델 묶음 2

```mermaid
flowchart LR
  Candidate["Candidate"]
  CandidateHistory["CandidateHistory"]
  CandidateRepository["CandidateRepository"]
  CandidateReview["CandidateReview"]
  CandidateSourceKind["CandidateSourceKind"]
  CandidateStatus["CandidateStatus"]
  DocumentSpeciesScreener["DocumentSpeciesScreener"]
  Candidate --> CandidateSourceKind
  Candidate --> CandidateStatus
  CandidateHistory --> CandidateStatus
  CandidateRepository --> Candidate
  CandidateRepository --> CandidateHistory
  CandidateRepository --> CandidateReview
  CandidateRepository --> CandidateSourceKind
  CandidateRepository --> CandidateStatus
  CandidateRepository --> DocumentSpeciesScreener
  CandidateReview --> Candidate
  CandidateReview --> CandidateStatus
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class Candidate,CandidateHistory,CandidateReview value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CandidateRepository,DocumentSpeciesScreener port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class CandidateSourceKind,CandidateStatus state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### DocumentCandidateService

```mermaid
flowchart LR
  CandidateRepository["CandidateRepository"]
  DocumentCandidateController["DocumentCandidateController"]
  DocumentCandidateService["DocumentCandidateService"]
  DocumentSpeciesScreener["DocumentSpeciesScreener"]
  HttpDocumentSpeciesScreener["HttpDocumentSpeciesScreener"]
  JdbcCandidateRepository["JdbcCandidateRepository"]
  DocumentCandidateController -->|호출| DocumentCandidateService
  DocumentCandidateService -->|사용| CandidateRepository
  JdbcCandidateRepository -.->|구현| CandidateRepository
  DocumentCandidateService -->|사용| DocumentSpeciesScreener
  HttpDocumentSpeciesScreener -.->|구현| DocumentSpeciesScreener
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class DocumentCandidateController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class DocumentCandidateService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CandidateRepository,DocumentSpeciesScreener port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class HttpDocumentSpeciesScreener,JdbcCandidateRepository infrastructure
```

### CandidateService

```mermaid
flowchart LR
  CandidateController["CandidateController"]
  CandidateDocumentStore["CandidateDocumentStore"]
  CandidateDocumentStoreAdapter["CandidateDocumentStoreAdapter"]
  CandidateRepository["CandidateRepository"]
  CandidateService["CandidateService"]
  JdbcCandidateRepository["JdbcCandidateRepository"]
  CandidateController -->|호출| CandidateService
  CandidateService -->|사용| CandidateDocumentStore
  CandidateDocumentStoreAdapter -.->|구현| CandidateDocumentStore
  CandidateService -->|사용| CandidateRepository
  JdbcCandidateRepository -.->|구현| CandidateRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CandidateController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class CandidateService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CandidateDocumentStore,CandidateRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class CandidateDocumentStoreAdapter,JdbcCandidateRepository infrastructure
```

### RegionSpeciesService

```mermaid
flowchart LR
  JdbcRegionSpeciesRepository["JdbcRegionSpeciesRepository"]
  RegionSpeciesRepository["RegionSpeciesRepository"]
  RegionSpeciesService["RegionSpeciesService"]
  RegionSpeciesService -->|사용| RegionSpeciesRepository
  JdbcRegionSpeciesRepository -.->|구현| RegionSpeciesRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class RegionSpeciesService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class RegionSpeciesRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcRegionSpeciesRepository infrastructure
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `project`의 `model`: import 1개 ⚠️
- `setting`의 `application`: import 2개

이 도메인의 타입을 가져다 쓰는 곳:

- `assessment` → `application`: import 2개
- `region` → `application`: import 3개
- `setting` → `application`: import 1개
- `site` → `application`: import 1개
- `site` → `model`: import 1개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
