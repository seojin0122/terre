# 진단 (assessment)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 6 |
| application | 7 |
| model | 15 |
| infrastructure | 19 |
| **합계** | **47** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.

### ActionRecommendationRepository

```mermaid
classDiagram
  direction LR
  class ActionRecommendationRepository {
    <<port>>
    +save() void
    +find() Optional~Stored~
  }
  class Stored {
    <<value>>
    +long siteId
    +boolean recorded
    +List~Recommendation~ recommendations
    +List~Map~String, Object~~ issues
    +List~Map~String, Object~~ tableVersions
  }
```

### ActionRecommendations

```mermaid
classDiagram
  direction LR
  class ActionRecommendations {
    <<rules>>
    +rank() List~Recommendation~
    +groups() List~Group~
    +sorted() List~Group~
    +recommendable() boolean
    +scale() int
  }
  class Activity {
    <<value>>
    +String code
    +String name
    +String mitigationStep
    +String difficulty
    +String effect
    +String ecosystem
    +String description
    +String execAvailable
    +rank() List~Recommendation~
    +groups() List~Group~
  }
  class Candidate {
    <<value>>
    +String activityCode
    +String issueCode
    +String name
    +String groupName
    +String mitigationStep
    +String difficulty
    +String effect
    +String ecosystem
    +String description
    +String execAvailable
    +BigDecimal fitScore
    +rank() List~Recommendation~
    +groups() List~Group~
  }
  class Group {
    <<value>>
    +String code
    +String name
    +String issueCode
    +String issueName
    +String issueGroup
    +String issueGroupName
    +String effect
    +String difficulty
    +List~String~ steps
    +List~Activity~ activities
    +rank() List~Recommendation~
    +groups() List~Group~
  }
  class GroupKey {
    <<value>>
    +String issue
    +String name
    +groups() List~Group~
    +sorted() List~Group~
    +recommendable() boolean
    +scale() int
  }
  class Issue {
    <<value>>
    +String code
    +String name
    +String group
    +String groupName
    +rank() List~Recommendation~
  }
  class Recommendation {
    <<value>>
    +String activityCode
    +String issueCode
    +String issueName
    +String issueGroup
    +String issueGroupName
    +String name
    +String groupName
    +String mitigationStep
    +String difficulty
    +String effect
    +String ecosystem
    +String description
    +groups() List~Group~
  }
  Group --> Activity
```

### AssessmentRepository

```mermaid
classDiagram
  direction LR
  class AssessmentRepository {
    <<port>>
    +pressureCodesInOrder() List~String~
    +industryPressureRows() List~PressureAssessmentRules.IndustryPressureRow~
    +energySourceRows() List~PressureAssessmentRules.EnergySourceRow~
    +issueDefinitionsInOrder() List~IssuePriorityRules.IssueDefinition~
    +pressureLevelScores() Map~String, Integer~
    +locationLevelScores() Map~String, Integer~
    +priorityMatrix() Map~String, Map~String, String~~
    +pressureNames() Map~String, String~
  }
  class IssueResultRow {
    <<value>>
    +String issueCode
    +int rank
    +List~String~ evidence
    +String pressureLevel
    +String locationLevel
    +String priorityGroup
    +boolean noLocation
    +latestAssessment() Optional~StoredAssessment~
  }
  class NewAssessment {
    <<value>>
    +long siteId
    +Long createdBy
    +Map~String, Object~ tableVersions
    +List~Integer~ radiusM
    +Map~String, Object~ summary
    +Map~String, Object~ input
    +Map~String, Object~ spatial
    +Map~String, Object~ settings
    +Long siteInputRevision
    +Map~String, Object~ resultSnapshot
    +savePressureResults() void
    +saveIssueResults() void
    +latestAssessment() Optional~StoredAssessment~
  }
  class PressureResultRow {
    <<value>>
    +String pressureCode
    +BigDecimal score
    +String level
    +String source
    +saveIssueResults() void
    +latestAssessment() Optional~StoredAssessment~
  }
  class StoredAssessment {
    <<value>>
    +long id
    +OffsetDateTime createdAt
    +Long siteInputRevision
    +Map~String, Object~ input
    +Map~String, Object~ summary
    +Map~String, Object~ spatial
    +Map~String, Object~ resultSnapshot
  }
```

### HexCell

```mermaid
classDiagram
  direction LR
  class HexCell {
    <<value>>
    +String id
    +List~List~Double~~ ring
    +double lng
    +double lat
    +String wkt
    +from() HexCell
  }
```

### HexMapRepository

```mermaid
classDiagram
  direction LR
  class Context {
    <<value>>
    +Long assessmentId
    +List~Pressure~ pressures
    +Map~String, Integer~ levelScores
    +Map~String, Integer~ locationScores
    +Map~String, Map~String, String~~ matrix
    +empty() Context
  }
  class Geo {
    <<value>>
    +double x
    +double y
    +Double nearestM
    +of() Square
    +empty() Context
  }
  class HexMapRepository {
    <<port>>
    +settings() Map~String, String~
    +context() Context
    +layers() Layers
    +cells() Map~String, Geo~
    +speciesSquares() Map~Square, List~List~Double~~~
    +of() Square
    +empty() Context
  }
  class Layers {
    <<value>>
    +boolean protectedLayer
    +boolean speciesLayer
    +of() Square
    +empty() Context
  }
  class Pressure {
    <<value>>
    +String code
    +String name
    +String level
    +String levelLabel
    +Integer score
    +empty() Context
  }
  class Square {
    <<value>>
    +long gx
    +long gy
    +of() Square
    +empty() Context
  }
  Context --> Pressure
```

### HexMapRules

```mermaid
classDiagram
  direction LR
  class CellResult {
    <<value>>
    +String id
    +Location location
    +Reason reason
    +Distance distance
    +Integer band
    +Integer nearM
    +boolean species
    +cell() CellResult
    +pressures() List~PressureRule~
  }
  class Distance {
    <<enum>>
  }
  class Grouping {
    <<value>>
    +Group group
    +Integer product
    +boolean noLocation
    +location() Location
    +cell() CellResult
    +pressures() List~PressureRule~
  }
  class HexMapRules {
    <<rules>>
    +location() Location
    +cell() CellResult
    +pressures() List~PressureRule~
    +group() Grouping
    +groups() Map~String, Map~Group, Integer~~
  }
  class Location {
    <<enum>>
  }
  class PressureRule {
    <<value>>
    +String code
    +String name
    +String level
    +String levelLabel
    +Integer score
    +Map~Location, Grouping~ byLocation
    +location() Location
    +cell() CellResult
    +pressures() List~PressureRule~
  }
  class Reason {
    <<enum>>
  }
  CellResult --> Location
  CellResult --> Reason
  CellResult --> Distance
```

### HexSettings

```mermaid
classDiagram
  direction LR
  class HexSettings {
    <<value>>
    +int resolution
    +double speciesGridKm
    +double nearKm
    +double radiusKm
    +List~Double~ bandsKm
    +int firstMin
    +int checkMin
    +int noLocationFirstMin
    +int noLocationCheckMin
    +from() HexSettings
    +reachM() double
  }
```

### IssuePriorityRules

```mermaid
classDiagram
  direction LR
  class IssueDefinition {
    <<value>>
    +String issueCode
    +String name
    +List~String~ pressureCodes
    +String locationNote
    +classify() IssuePriority
  }
  class IssuePriority {
    <<value>>
    +HexMapRules.Group group
    +String pressureCode
    +String pressureLevel
    +Integer product
    +boolean noLocation
    +classify() IssuePriority
  }
  class IssuePriorityRules {
    <<rules>>
    +classify() IssuePriority
    +classifyAll() List~IssueResult~
  }
  class IssueResult {
    <<value>>
    +String issueCode
    +String name
    +IssuePriority priority
    +classifyAll() List~IssueResult~
  }
  class PressureInput {
    <<value>>
    +String pressureCode
    +String level
    +int score
    +classify() IssuePriority
  }
  IssueResult --> IssuePriority
```

### PressureAssessmentRules

```mermaid
classDiagram
  direction LR
  class EnergySourceRow {
    <<value>>
    +String energySourceCode
    +String pressureCode
    +String level
    +BigDecimal score
    +assess() List~PressureResult~
  }
  class IndustryPressureRow {
    <<value>>
    +String pressureCode
    +String level
    +BigDecimal score
    +assess() List~PressureResult~
  }
  class LevelScore {
    <<value>>
    +String level
    +BigDecimal score
  }
  class PressureAssessmentRules {
    <<rules>>
    +assess() List~PressureResult~
  }
  class PressureResult {
    <<value>>
    +String pressureCode
    +String level
    +BigDecimal score
    +assess() List~PressureResult~
  }
```

### SpeciesEvidence

```mermaid
classDiagram
  direction LR
  class Finding {
    <<value>>
    +String ktsn
    +String koreanName
    +String scientificName
    +String taxonGroup
    +String grade
    +BigDecimal nearestM
    +Integer withinRadiusM
    +String source
    +String confidence
    +Verification verification
    +evaluate() SpeciesEvidence
    +summary() Summary
    +approvalReasons() List~String~
  }
  class Input {
    <<value>>
    +double lat
    +double lng
    +List~Integer~ radiiM
    +int coreRadiusM
    +maxRadiusM() int
    +evaluate() SpeciesEvidence
  }
  class Observation {
    <<value>>
    +String ktsn
    +String koreanName
    +String scientificName
    +String taxonGroup
    +String grade
    +double nearestM
    +evaluate() SpeciesEvidence
    +summary() Summary
    +approvalReasons() List~String~
  }
  class SpeciesEvidence {
    <<value>>
    +Input input
    +String regionCode
    +List~Finding~ species
    +maxRadiusM() int
    +evaluate() SpeciesEvidence
  }
  class Summary {
    <<value>>
    +long speciesWithinCore
    +long endangeredWithinCore
    +long endangeredVerified
    +evaluate() SpeciesEvidence
    +summary() Summary
    +approvalReasons() List~String~
  }
  class Verification {
    <<enum>>
  }
  Finding --> Verification
  SpeciesEvidence --> Input
  SpeciesEvidence --> Finding
```

### 포트와 상태값

```mermaid
classDiagram
  direction LR
  class AssessmentVersionRepository {
    <<port>>
    +transactionId() long
    +recordFresh() boolean
  }
  class HexInputException {
    <<exception>>
  }
  class SpatialFindingKind {
    <<enum>>
    PROTECTED_AREA
    SPECIES
  }
  class SpeciesEvidenceRepository {
    <<port>>
    +transactionId() String
    +regionAt() Optional~String~
    +observations() List~SpeciesEvidence.Observation~
    +saveFresh() boolean
    +siteId() Optional~Long~
    +find() Optional~Stored~
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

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
