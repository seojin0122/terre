# 공시 기준·지표 (disclosure)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 9 |
| application | 10 |
| model | 14 |
| infrastructure | 13 |
| **합계** | **46** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class AdminFrameworkController {
    <<presentation>>
  }
  class FrameworkController {
    <<presentation>>
  }
  class OrgFrameworkController {
    <<presentation>>
  }
  class AdminFrameworkService {
    <<application>>
  }
  class ApplyDisclosureCatalogService {
    <<application>>
  }
  class FrameworkService {
    <<application>>
  }
  class IndicatorCrosswalkService {
    <<application>>
  }
  class IndicatorInputService {
    <<application>>
  }
  class OrgFrameworkSelectionService {
    <<application>>
  }
  class OrgFrameworkService {
    <<application>>
  }
  class DisclosureCatalogRepository {
    <<port>>
  }
  class FrameworkRepository {
    <<port>>
  }
  class IndicatorCrosswalkRepository {
    <<port>>
  }
  class IndicatorRepository {
    <<port>>
  }
  class OrgFrameworkRepository {
    <<port>>
  }
  class DisclosureCatalogRepositoryAdapter {
    <<infrastructure>>
  }
  class FrameworkRepositoryAdapter {
    <<infrastructure>>
  }
  class IndicatorRepositoryAdapter {
    <<infrastructure>>
  }
  class JdbcIndicatorCrosswalkRepository {
    <<infrastructure>>
  }
  class OrgFrameworkRepositoryAdapter {
    <<infrastructure>>
  }
  DisclosureCatalogRepositoryAdapter ..|> DisclosureCatalogRepository
  FrameworkRepositoryAdapter ..|> FrameworkRepository
  IndicatorRepositoryAdapter ..|> IndicatorRepository
  JdbcIndicatorCrosswalkRepository ..|> IndicatorCrosswalkRepository
  OrgFrameworkRepositoryAdapter ..|> OrgFrameworkRepository
  AdminFrameworkService --> FrameworkRepository
  ApplyDisclosureCatalogService --> DisclosureCatalogRepository
  FrameworkService --> FrameworkRepository
  IndicatorCrosswalkService --> IndicatorCrosswalkRepository
  IndicatorInputService --> IndicatorRepository
  OrgFrameworkSelectionService --> OrgFrameworkService
  OrgFrameworkService --> FrameworkRepository
  OrgFrameworkService --> OrgFrameworkRepository
  AdminFrameworkController --> AdminFrameworkService
  FrameworkController --> FrameworkService
  OrgFrameworkController --> OrgFrameworkSelectionService
```

## 다른 도메인과의 연결

이 도메인을 쓰는 곳:

- `evidence` → 우리 `application` (5곳)
- `member` → 우리 `application` (1곳)
- `reference` → 우리 `application` (4곳)
- `report` → 우리 `application` (6곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
