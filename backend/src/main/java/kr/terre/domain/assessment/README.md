# 진단 (`assessment`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 6 |
| `application` | 6 |
| `model` | 14 |
| `infrastructure` | 16 |
| **합계** | **42** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  AssessmentRepository["AssessmentRepository"]
  HexCell["HexCell"]
  HexInputException["HexInputException"]
  HexMapRepository["HexMapRepository"]
  HexMapRules["HexMapRules"]
  HexSettings["HexSettings"]
  IssuePriorityRules["IssuePriorityRules"]
  PressureAssessmentRules["PressureAssessmentRules"]
  AssessmentRepository --> IssuePriorityRules
  AssessmentRepository --> PressureAssessmentRules
  HexCell --> HexInputException
  HexMapRepository --> HexCell
  HexMapRules --> HexMapRepository
  HexMapRules --> HexSettings
  IssuePriorityRules --> HexMapRules
  IssuePriorityRules --> HexSettings
  IssuePriorityRules --> PressureAssessmentRules
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class HexCell,HexSettings value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class HexMapRules,IssuePriorityRules,PressureAssessmentRules rules
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class AssessmentRepository,HexMapRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class HexInputException state
```

### 모델 묶음 2

```mermaid
flowchart LR
  ActionRecommendationRepository["ActionRecommendationRepository"]
  ActionRecommendations["ActionRecommendations"]
  SpatialFindingKind["SpatialFindingKind"]
  SpeciesEvidence["SpeciesEvidence"]
  SpeciesEvidenceRepository["SpeciesEvidenceRepository"]
  SpeciesEvidenceRepository --> SpeciesEvidence
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ActionRecommendations,SpeciesEvidence value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ActionRecommendationRepository,SpeciesEvidenceRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class SpatialFindingKind state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AssessmentService

```mermaid
flowchart LR
  ActionRecommendationRepository["ActionRecommendationRepository"]
  ActionRecommendationRepositoryAdapter["ActionRecommendationRepositoryAdapter"]
  AssessmentController["AssessmentController"]
  AssessmentRepository["AssessmentRepository"]
  AssessmentService["AssessmentService"]
  HexMapRepository["HexMapRepository"]
  JdbcAssessmentRepository["JdbcAssessmentRepository"]
  JdbcHexMapRepository["JdbcHexMapRepository"]
  AssessmentController -->|호출| AssessmentService
  AssessmentService -->|사용| ActionRecommendationRepository
  ActionRecommendationRepositoryAdapter -.->|구현| ActionRecommendationRepository
  AssessmentService -->|사용| AssessmentRepository
  JdbcAssessmentRepository -.->|구현| AssessmentRepository
  AssessmentService -->|사용| HexMapRepository
  JdbcHexMapRepository -.->|구현| HexMapRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AssessmentController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class AssessmentService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ActionRecommendationRepository,AssessmentRepository,HexMapRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ActionRecommendationRepositoryAdapter,JdbcAssessmentRepository,JdbcHexMapRepository infrastructure
```

### HexMapService

```mermaid
flowchart LR
  HexMapController["HexMapController"]
  HexMapRepository["HexMapRepository"]
  HexMapService["HexMapService"]
  JdbcHexMapRepository["JdbcHexMapRepository"]
  HexMapController -->|호출| HexMapService
  HexMapService -->|사용| HexMapRepository
  JdbcHexMapRepository -.->|구현| HexMapRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class HexMapController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class HexMapService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class HexMapRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcHexMapRepository infrastructure
```

### AssessmentActionService

```mermaid
flowchart LR
  ActionRecommendationRepository["ActionRecommendationRepository"]
  ActionRecommendationRepositoryAdapter["ActionRecommendationRepositoryAdapter"]
  AssessmentActionController["AssessmentActionController"]
  AssessmentActionService["AssessmentActionService"]
  AssessmentActionController -->|호출| AssessmentActionService
  AssessmentActionService -->|사용| ActionRecommendationRepository
  ActionRecommendationRepositoryAdapter -.->|구현| ActionRecommendationRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AssessmentActionController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class AssessmentActionService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ActionRecommendationRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ActionRecommendationRepositoryAdapter infrastructure
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `evidence`의 `application`: import 1개
- `reference`의 `application`: import 5개
- `setting`의 `application`: import 4개
- `site`의 `application`: import 4개
- `species`의 `application`: import 2개

이 도메인의 타입을 가져다 쓰는 곳:

- `inquiry` → `application`: import 2개
- `report` → `application`: import 4개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
