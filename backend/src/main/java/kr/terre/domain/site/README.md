# 사업장 (site)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 10 |
| application | 8 |
| model | 19 |
| infrastructure | 8 |
| **합계** | **45** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
