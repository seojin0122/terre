# 진단 (assessment)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 6 |
| application | 7 |
| model | 15 |
| infrastructure | 19 |
| **합계** | **47** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class AssessmentActionController {
    <<presentation>>
  }
  class AssessmentController {
    <<presentation>>
  }
  class HexMapController {
    <<presentation>>
  }
  class AssessmentActionService {
    <<application>>
  }
  class AssessmentReferenceService {
    <<application>>
  }
  class AssessmentService {
    <<application>>
  }
  class AssessmentSpeciesEvidenceService {
    <<application>>
  }
  class HexMapService {
    <<application>>
  }
  class HexMapView {
    <<application>>
  }
  class ActionRecommendationRepository {
    <<port>>
  }
  class AssessmentRepository {
    <<port>>
  }
  class AssessmentVersionRepository {
    <<port>>
  }
  class HexMapRepository {
    <<port>>
  }
  class HexMapRules {
    <<rules>>
  }
  class IssuePriorityRules {
    <<rules>>
  }
  class PressureAssessmentRules {
    <<rules>>
  }
  class SpatialFindingKind {
    <<enum>>
  }
  class SpeciesEvidenceRepository {
    <<port>>
  }
  class ActionRecommendationRepositoryAdapter {
    <<infrastructure>>
  }
  class JdbcAssessmentRepository {
    <<infrastructure>>
  }
  class JdbcAssessmentVersionRepository {
    <<infrastructure>>
  }
  class JdbcHexMapRepository {
    <<infrastructure>>
  }
  class JdbcSpeciesEvidenceRepository {
    <<infrastructure>>
  }
  ActionRecommendationRepositoryAdapter ..|> ActionRecommendationRepository
  JdbcAssessmentRepository ..|> AssessmentRepository
  JdbcAssessmentVersionRepository ..|> AssessmentVersionRepository
  JdbcHexMapRepository ..|> HexMapRepository
  JdbcSpeciesEvidenceRepository ..|> SpeciesEvidenceRepository
  AssessmentActionService --> ActionRecommendationRepository
  AssessmentReferenceService --> AssessmentVersionRepository
  AssessmentService --> AssessmentRepository
  AssessmentService --> HexMapRepository
  AssessmentService --> ActionRecommendationRepository
  AssessmentSpeciesEvidenceService --> SpeciesEvidenceRepository
  HexMapService --> HexMapRepository
  AssessmentActionController --> AssessmentActionService
  AssessmentController --> AssessmentService
  HexMapController --> HexMapService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `evidence` 의 `application` (1곳)
- `reference` 의 `application` (6곳)
- `setting` 의 `application` (4곳)
- `site` 의 `application` (4곳)
- `species` 의 `application` (2곳)

이 도메인을 쓰는 곳:

- `inquiry` → 우리 `application` (2곳)
- `report` → 우리 `application` (4곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
