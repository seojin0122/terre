# 사업장 (`site`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 10 |
| `application` | 8 |
| `model` | 19 |
| `infrastructure` | 8 |
| **합계** | **45** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  AreaHit["AreaHit"]
  AreaLayerSummary["AreaLayerSummary"]
  GeometryMetrics["GeometryMetrics"]
  Position["Position"]
  Site["Site"]
  SiteBoundary["SiteBoundary"]
  SiteGeometryCalculator["SiteGeometryCalculator"]
  SiteNearbySpatialRepository["SiteNearbySpatialRepository"]
  SiteRepository["SiteRepository"]
  Site --> SiteBoundary
  SiteBoundary --> Position
  SiteGeometryCalculator --> GeometryMetrics
  SiteGeometryCalculator --> SiteBoundary
  SiteNearbySpatialRepository --> AreaHit
  SiteNearbySpatialRepository --> AreaLayerSummary
  SiteNearbySpatialRepository --> Site
  SiteRepository --> Site
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AreaHit,AreaLayerSummary,GeometryMetrics,Position,Site,SiteBoundary value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class SiteGeometryCalculator,SiteNearbySpatialRepository,SiteRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

### 모델 묶음 2

```mermaid
flowchart LR
  EnergyMode["EnergyMode"]
  EnergySourceCatalog["EnergySourceCatalog"]
  IndustryCatalog["IndustryCatalog"]
  IndustryClassification["IndustryClassification"]
  IndustryIsic["IndustryIsic"]
  IndustryMapping["IndustryMapping"]
  SensitiveAreaJudgement["SensitiveAreaJudgement"]
  SiteNearbyRadii["SiteNearbyRadii"]
  IndustryCatalog --> EnergyMode
  IndustryCatalog --> IndustryClassification
  IndustryClassification --> IndustryIsic
  IndustryClassification --> IndustryMapping
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class IndustryClassification,IndustryIsic,IndustryMapping,SensitiveAreaJudgement,SiteNearbyRadii value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class EnergySourceCatalog,IndustryCatalog port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class EnergyMode state
```

### 모델 묶음 3

```mermaid
flowchart LR
  AreaHit["AreaHit"]
  SiteProtectedAreaCandidate["SiteProtectedAreaCandidate"]
  AreaHit --> SiteProtectedAreaCandidate
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AreaHit,SiteProtectedAreaCandidate value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### SiteService

```mermaid
flowchart LR
  EnergySourceCatalog["EnergySourceCatalog"]
  IndustryCatalog["IndustryCatalog"]
  PostgisSiteGeometryCalculator["PostgisSiteGeometryCalculator"]
  ReferenceEnergySourceCatalog["ReferenceEnergySourceCatalog"]
  ReferenceIndustryCatalog["ReferenceIndustryCatalog"]
  SiteController["SiteController"]
  SiteGeometryCalculator["SiteGeometryCalculator"]
  SiteService["SiteService"]
  SiteController -->|호출| SiteService
  SiteService -->|사용| EnergySourceCatalog
  ReferenceEnergySourceCatalog -.->|구현| EnergySourceCatalog
  SiteService -->|사용| IndustryCatalog
  ReferenceIndustryCatalog -.->|구현| IndustryCatalog
  SiteService -->|사용| SiteGeometryCalculator
  PostgisSiteGeometryCalculator -.->|구현| SiteGeometryCalculator
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class SiteController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class SiteService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class EnergySourceCatalog,IndustryCatalog,SiteGeometryCalculator port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class PostgisSiteGeometryCalculator,ReferenceEnergySourceCatalog,ReferenceIndustryCatalog infrastructure
```

### SiteNearbyService

```mermaid
flowchart LR
  JdbcSiteNearbySpatialRepository["JdbcSiteNearbySpatialRepository"]
  SiteNearbyController["SiteNearbyController"]
  SiteNearbyService["SiteNearbyService"]
  SiteNearbySpatialRepository["SiteNearbySpatialRepository"]
  SiteRepository["SiteRepository"]
  SiteRepositoryAdapter["SiteRepositoryAdapter"]
  SiteNearbyController -->|호출| SiteNearbyService
  SiteNearbyService -->|사용| SiteNearbySpatialRepository
  JdbcSiteNearbySpatialRepository -.->|구현| SiteNearbySpatialRepository
  SiteNearbyService -->|사용| SiteRepository
  SiteRepositoryAdapter -.->|구현| SiteRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class SiteNearbyController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class SiteNearbyService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class SiteNearbySpatialRepository,SiteRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcSiteNearbySpatialRepository,SiteRepositoryAdapter infrastructure
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `organization`의 `application`: import 1개
- `reference`의 `application`: import 2개
- `region`의 `application`: import 3개
- `setting`의 `application`: import 1개
- `species`의 `application`: import 1개
- `species`의 `model`: import 1개 ⚠️

이 도메인의 타입을 가져다 쓰는 곳:

- `assessment` → `application`: import 4개
- `evidence` → `application`: import 4개
- `report` → `application`: import 4개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
