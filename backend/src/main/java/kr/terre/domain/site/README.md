# 사업장 (site)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 10 |
| application | 8 |
| model | 19 |
| infrastructure | 8 |
| **합계** | **45** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.

### AreaHit

```mermaid
classDiagram
  direction LR
  class AreaHit {
    <<value>>
    +SiteProtectedAreaCandidate candidate
    +String kindName
    +String name
    +boolean sensitiveArea
    +String source
    +Map~Integer, Double~ overlapM2
  }
```

### AreaLayerSummary

```mermaid
classDiagram
  direction LR
  class AreaLayerSummary {
    <<value>>
    +boolean protectedLayer
    +boolean sensitiveLayer
    +Map~Integer, Double~ protectedUnionM2
  }
```

### GeometryMetrics

```mermaid
classDiagram
  direction LR
  class GeometryMetrics {
    <<value>>
    +BigDecimal areaHa
    +double lat
    +double lng
  }
```

### IndustryClassification

```mermaid
classDiagram
  direction LR
  class IndustryClassification {
    <<value>>
    +List~IndustryIsic~ pressureIsics
    +IndustryMapping industryMapping
    +empty() IndustryClassification
  }
```

### IndustryIsic

```mermaid
classDiagram
  direction LR
  class IndustryIsic {
    <<value>>
    +String code
    +String name
  }
```

### IndustryMapping

```mermaid
classDiagram
  direction LR
  class Candidate {
    <<value>>
    +String code
    +String title
  }
  class IndustryMapping {
    <<value>>
    +String edition
    +String status
    +String mappedCode
    +boolean requiresActivityDetail
    +List~Candidate~ candidates
    +Provenance provenance
  }
  class Provenance {
    <<value>>
    +long versionId
    +String label
    +String fileSha256
    +Map~String, String~ sources
  }
  IndustryMapping --> Candidate
  IndustryMapping --> Provenance
```

### Position

```mermaid
classDiagram
  direction LR
  class Position {
    <<value>>
    +double lng
    +double lat
  }
```

### SensitiveAreaJudgement

```mermaid
classDiagram
  direction LR
  class SensitiveAreaJudgement {
    <<value>>
    +Status status
    +int radiusM
    +Candidate area
    +judge() SensitiveAreaJudgement
  }
  class Status {
    <<enum>>
    INSIDE
    NEAR
    OUTSIDE
  }
  SensitiveAreaJudgement --> Status
```

### Site

```mermaid
classDiagram
  direction LR
  class Site {
    <<value>>
    +Long id
    +long orgId
    +String name
    +double lat
    +double lng
    +String industryCode
    +BigDecimal areaHa
    +SiteBoundary boundary
    +String energySource
    +String activityNote
    +String processText
    +String scaleText
  }
```

### SiteBoundary

```mermaid
classDiagram
  direction LR
  class SiteBoundary {
    <<value>>
    +List~List~List~Position~~~ polygons
  }
  class 가 {
    <<value>>
  }
  class 라서 {
    <<value>>
  }
  class 의 {
    <<value>>
  }
```

### SiteNearbyRadii

```mermaid
classDiagram
  direction LR
  class SiteNearbyRadii {
    <<value>>
    +List~Integer~ radiiM
    +int coreRadiusM
    +int speciesMinRadiusM
    +fromKm() SiteNearbyRadii
  }
```

### SiteProtectedAreaCandidate

```mermaid
classDiagram
  direction LR
  class SiteProtectedAreaCandidate {
    <<value>>
    +long id
    +String kind
    +double pointDistanceM
    +boolean pointInside
    +boolean boundaryIntersects
    +inside() boolean
    +distanceM() double
    +inRadius() boolean
    +designated() boolean
  }
```

### 포트와 상태값

```mermaid
classDiagram
  direction LR
  class EnergyMode {
    <<enum>>
    AUTO
  }
  class EnergySourceCatalog {
    <<port>>
    +exists() boolean
  }
  class IndustryCatalog {
    <<port>>
    +nameOf() Optional~String~
    +energyModeOf() EnergyMode
    +energySourceOf() Optional~String~
    +classificationOf() Optional~IndustryClassification~
  }
  class SiteGeometryCalculator {
    <<port>>
    +measure() Optional~GeometryMetrics~
  }
  class SiteNearbySpatialRepository {
    <<port>>
    +protectedAreas() List~AreaHit~
    +areaLayerSummary() AreaLayerSummary
  }
  class SiteRepository {
    <<port>>
    +save() Site
    +findById() Optional~Site~
    +deleteById() void
    +findAllByOrgId() List~Site~
    +inputRevisionOf() Optional~Long~
    +updateDiagnosisSummary() void
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class SiteController {
    <<presentation>>
  }
  class SiteNearbyController {
    <<presentation>>
  }
  class SiteNearbyService {
    <<application>>
  }
  class SiteService {
    <<application>>
  }
  class EnergyMode {
    <<enum>>
  }
  class EnergySourceCatalog {
    <<port>>
  }
  class IndustryCatalog {
    <<port>>
  }
  class SiteGeometryCalculator {
    <<port>>
  }
  class SiteNearbySpatialRepository {
    <<port>>
  }
  class SiteRepository {
    <<port>>
  }
  class JdbcSiteNearbySpatialRepository {
    <<infrastructure>>
  }
  class PostgisSiteGeometryCalculator {
    <<infrastructure>>
  }
  class ReferenceEnergySourceCatalog {
    <<infrastructure>>
  }
  class ReferenceIndustryCatalog {
    <<infrastructure>>
  }
  class SiteRepositoryAdapter {
    <<infrastructure>>
  }
  JdbcSiteNearbySpatialRepository ..|> SiteNearbySpatialRepository
  PostgisSiteGeometryCalculator ..|> SiteGeometryCalculator
  ReferenceEnergySourceCatalog ..|> EnergySourceCatalog
  ReferenceIndustryCatalog ..|> IndustryCatalog
  SiteRepositoryAdapter ..|> SiteRepository
  SiteNearbyService --> SiteRepository
  SiteNearbyService --> SiteNearbySpatialRepository
  SiteService --> SiteGeometryCalculator
  SiteService --> SiteRepository
  SiteService --> IndustryCatalog
  SiteService --> EnergySourceCatalog
  SiteController --> SiteService
  SiteNearbyController --> SiteNearbyService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `organization` 의 `application` (1곳)
- `reference` 의 `application` (2곳)
- `region` 의 `application` (3곳)
- `setting` 의 `application` (1곳)
- `species` 의 `application` (1곳)
- `species` 의 `model` (1곳)  ⚠️ **규칙 위반 — 다른 도메인은 `application` 으로만 부른다**

이 도메인을 쓰는 곳:

- `assessment` → 우리 `application` (4곳)
- `evidence` → 우리 `application` (4곳)
- `report` → 우리 `application` (4곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
