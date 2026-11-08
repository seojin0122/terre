# 고객 프로젝트 (project)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 7 |
| application | 4 |
| model | 9 |
| infrastructure | 11 |
| **합계** | **31** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class ObservationController {
    <<presentation>>
  }
  class ProjectController {
    <<presentation>>
  }
  class ObservationService {
    <<application>>
  }
  class ProjectService {
    <<application>>
  }
  class MonitoringValueSource {
    <<enum>>
  }
  class ObservationRepository {
    <<port>>
  }
  class ProjectRepository {
    <<port>>
  }
  class UploadKind {
    <<enum>>
  }
  class JdbcObservationRepository {
    <<infrastructure>>
  }
  class ProjectRepositoryAdapter {
    <<infrastructure>>
  }
  JdbcObservationRepository ..|> ObservationRepository
  ProjectRepositoryAdapter ..|> ProjectRepository
  ObservationService --> ProjectRepository
  ObservationService --> ObservationRepository
  ProjectService --> ProjectRepository
  ObservationController --> ObservationService
  ProjectController --> ProjectService
```

## 다른 도메인과의 연결

이 도메인을 쓰는 곳:

- `species` → 우리 `model` (1곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
