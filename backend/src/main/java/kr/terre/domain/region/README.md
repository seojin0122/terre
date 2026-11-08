# 행정경계 (region)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 5 |
| application | 5 |
| model | 12 |
| infrastructure | 10 |
| **합계** | **32** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
