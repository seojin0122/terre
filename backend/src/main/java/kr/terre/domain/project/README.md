# 고객 프로젝트 (project)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 7 |
| application | 4 |
| model | 9 |
| infrastructure | 11 |
| **합계** | **31** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class Counts {
    <<value>>
    +long records
    +long withCoordinates
    +long graded
    +displayDate() String
  }
  class MonitoringValueSource {
    <<enum>>
    DIRECT
    CSV
  }
  class Observation {
    <<value>>
    +int uploadNo
    +int rowNo
    +String speciesName
    +String grade
    +LocalDate observedOn
    +ObservationCsv.Precision precision
    +Double lat
    +Double lng
    +boolean matched
    +displayDate() String
  }
  class ObservationCsv {
    <<rules>>
    +ok() boolean
    +parse() Parsed
    +record() boolean
    +error() void
    +result() Parsed
  }
  class ObservationRepository {
    <<port>>
    +lockProject() boolean
    +matchNames() Map~String, SpeciesMatch~
    +nextUploadNo() int
    +insertAll() void
    +log() void
    +counts() Counts
    +recent() List~Observation~
    +points() List~Observation~
  }
  class Parsed {
    <<value>>
    +List~Row~ rows
    +List~RowError~ errors
    +int errorCount
    +ok() boolean
    +parse() Parsed
  }
  class Parser {
    <<rules>>
    +record() boolean
    +error() void
    +result() Parsed
  }
  class Precision {
    <<enum>>
  }
  class Project {
    <<value>>
    +long id
    +long orgId
    +String orgName
    +String regionCode
    +String regionName
    +String startMonth
    +String lastRecordMonth
    +long records
  }
  class ProjectCustomer {
    <<value>>
    +long id
    +String name
  }
  class ProjectRepository {
    <<port>>
    +find() Optional~Project~
    +findActiveProjects() List~Project~
    +findActiveCustomers() List~ProjectCustomer~
    +lockActiveCustomer() boolean
    +isEmd() boolean
    +create() Project
  }
  class Row {
    <<value>>
    +int rowNo
    +String speciesName
    +Double lat
    +Double lng
    +LocalDate observedOn
    +Precision precision
    +ok() boolean
    +parse() Parsed
  }
  class RowError {
    <<value>>
    +int row
    +String reason
    +ok() boolean
    +parse() Parsed
  }
  class SpeciesMatch {
    <<value>>
    +String ktsn
    +String grade
    +displayDate() String
  }
  class StartMonth {
    <<value>>
    +String value
  }
  class UploadKind {
    <<enum>>
    OBSERVATION_CSV
    COMPANY_TABLES
    LAYER_GEOJSON
    MONITORING_CSV
    EVIDENCE_DOC
  }
  Observation --> Precision
  Parsed --> Row
  Parsed --> RowError
  Row --> Precision
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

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
