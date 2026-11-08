# 행정경계 (region)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 5 |
| application | 5 |
| model | 12 |
| infrastructure | 10 |
| **합계** | **32** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class ElevationSummary {
    <<value>>
    +BigDecimal minM
    +BigDecimal maxM
    +BigDecimal meanM
    +String source
    +status() Status
    +combine() ElevationSummary
  }
  class Overlap {
    <<value>>
    +long id
    +String kind
    +String kindName
    +String name
    +double overlapKm2
    +double shareOfRegion
    +String source
    +String asOf
  }
  class ProtectedSummary {
    <<value>>
    +boolean available
    +List~Overlap~ areas
    +Total total
  }
  class Region {
    <<value>>
    +String code
    +String name
    +String fullName
    +RegionLevel level
    +String parentCode
    +List~Double~ bbox
    +String source
  }
  class RegionCodes {
    <<value>>
    +List~String~ values
    +parse() RegionCodes
  }
  class RegionElevation {
    <<value>>
    +String regionCode
    +BigDecimal minM
    +BigDecimal maxM
    +BigDecimal meanM
    +int cells
    +String source
  }
  class RegionElevationRepository {
    <<port>>
    +findByRegionCodes() List~RegionElevation~
  }
  class RegionGeometry {
    <<value>>
    +double areaKm2
    +List~Double~ bbox
    +List~Double~ center
    +boolean overlapping
  }
  class RegionHierarchy {
    <<value>>
    +String regionCode
    +String regionName
    +String sidoCode
    +String sidoName
    +String sggCode
    +String sggName
  }
  class RegionLevel {
    <<enum>>
    SIDO
    SGG
    EMD
  }
  class RegionReferenceRepository {
    <<port>>
    +locate() Optional~RegionHierarchy~
    +hierarchies() List~RegionHierarchy~
  }
  class RegionRepository {
    <<port>>
    +search() List~Region~
    +children() List~Region~
    +find() List~Region~
    +geometry() RegionGeometry
    +protectedAreas() ProtectedSummary
  }
  class Status {
    <<enum>>
  }
  class Total {
    <<value>>
    +long designations
    +double overlapKm2
    +double shareOfRegion
  }
  ProtectedSummary --> Overlap
  ProtectedSummary --> Total
  Region --> RegionLevel
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class RegionController {
    <<presentation>>
  }
  class RegionReferenceService {
    <<application>>
  }
  class RegionService {
    <<application>>
  }
  class RegionElevationRepository {
    <<port>>
  }
  class RegionLevel {
    <<enum>>
  }
  class RegionReferenceRepository {
    <<port>>
  }
  class RegionRepository {
    <<port>>
  }
  class JdbcRegionReferenceRepository {
    <<infrastructure>>
  }
  class JdbcRegionRepository {
    <<infrastructure>>
  }
  class JpaRegionElevationRepository {
    <<infrastructure>>
  }
  JdbcRegionReferenceRepository ..|> RegionReferenceRepository
  JdbcRegionRepository ..|> RegionRepository
  JpaRegionElevationRepository ..|> RegionElevationRepository
  RegionReferenceService --> RegionReferenceRepository
  RegionService --> RegionRepository
  RegionService --> RegionElevationRepository
  RegionController --> RegionService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `species` 의 `application` (3곳)

이 도메인을 쓰는 곳:

- `report` → 우리 `application` (1곳)
- `site` → 우리 `application` (3곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
