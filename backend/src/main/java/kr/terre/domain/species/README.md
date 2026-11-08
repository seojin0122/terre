# 생물종 (species)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 8 |
| model | 17 |
| infrastructure | 15 |
| **합계** | **44** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class CandidateController {
    <<presentation>>
  }
  class DocumentCandidateController {
    <<presentation>>
  }
  class CandidateApprovalService {
    <<application>>
  }
  class CandidateService {
    <<application>>
  }
  class DocumentCandidateService {
    <<application>>
  }
  class NearbySpeciesService {
    <<application>>
  }
  class RegionSpeciesService {
    <<application>>
  }
  class SpeciesDisplaySettings {
    <<application>>
  }
  class CandidateDocumentStore {
    <<port>>
  }
  class CandidateRepository {
    <<port>>
  }
  class CandidateSourceKind {
    <<enum>>
  }
  class CandidateStatus {
    <<enum>>
  }
  class DocumentSpeciesScreener {
    <<port>>
  }
  class NearbySpeciesRepository {
    <<port>>
  }
  class ObservedPrecision {
    <<enum>>
  }
  class RegionSpeciesRepository {
    <<port>>
  }
  class SpeciesCardPolicy {
    <<rules>>
  }
  class SpeciesDisplayRepository {
    <<port>>
  }
  class CandidateDocumentStoreAdapter {
    <<infrastructure>>
  }
  class HttpDocumentSpeciesScreener {
    <<infrastructure>>
  }
  class JdbcCandidateRepository {
    <<infrastructure>>
  }
  class JdbcNearbySpeciesRepository {
    <<infrastructure>>
  }
  class JdbcRegionSpeciesRepository {
    <<infrastructure>>
  }
  class JdbcSpeciesDisplayRepository {
    <<infrastructure>>
  }
  CandidateDocumentStoreAdapter ..|> CandidateDocumentStore
  HttpDocumentSpeciesScreener ..|> DocumentSpeciesScreener
  JdbcCandidateRepository ..|> CandidateRepository
  JdbcNearbySpeciesRepository ..|> NearbySpeciesRepository
  JdbcRegionSpeciesRepository ..|> RegionSpeciesRepository
  JdbcSpeciesDisplayRepository ..|> SpeciesDisplayRepository
  CandidateApprovalService --> CandidateRepository
  CandidateService --> CandidateRepository
  CandidateService --> CandidateDocumentStore
  DocumentCandidateService --> CandidateRepository
  DocumentCandidateService --> DocumentSpeciesScreener
  NearbySpeciesService --> NearbySpeciesRepository
  RegionSpeciesService --> RegionSpeciesRepository
  RegionSpeciesService --> SpeciesDisplaySettings
  SpeciesDisplaySettings --> SpeciesDisplayRepository
  CandidateController --> CandidateService
  DocumentCandidateController --> DocumentCandidateService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `evidence` 의 `model` (1곳)  ⚠️ **규칙 위반 — 다른 도메인은 `application` 으로만 부른다**
- `project` 의 `model` (1곳)  ⚠️ **규칙 위반 — 다른 도메인은 `application` 으로만 부른다**
- `setting` 의 `application` (2곳)

이 도메인을 쓰는 곳:

- `assessment` → 우리 `application` (2곳)
- `region` → 우리 `application` (3곳)
- `setting` → 우리 `application` (1곳)
- `site` → 우리 `application` (1곳)
- `site` → 우리 `model` (1곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
