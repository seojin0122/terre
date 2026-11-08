# 생물종 (species)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 8 |
| model | 17 |
| infrastructure | 15 |
| **합계** | **44** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.

### Candidate

```mermaid
classDiagram
  direction LR
  class Candidate {
    <<value>>
    +long id
    +String regionCode
    +String regionName
    +Long projectId
    +String project
    +String ktsn
    +String speciesName
    +String grade
    +CandidateSourceKind sourceKind
    +String sourceLabel
    +String sourceRef
    +String quote
  }
```

### CandidateDocumentStore

```mermaid
classDiagram
  direction LR
  class CandidateDocumentStore {
    <<port>>
    +read() Optional~Document~
  }
  class Document {
    <<value>>
    +byte[] content
    +String extension
  }
```

### CandidateHistory

```mermaid
classDiagram
  direction LR
  class CandidateHistory {
    <<value>>
    +CandidateStatus fromStatus
    +CandidateStatus toStatus
    +String comment
    +String reviewedBy
    +OffsetDateTime reviewedAt
  }
```

### CandidateRepository

```mermaid
classDiagram
  direction LR
  class CandidateRepository {
    <<port>>
    +list() List~Candidate~
    +counts() Map~CandidateStatus, Long~
    +findAll() List~Candidate~
    +lock() List~Candidate~
    +review() void
    +history() List~CandidateHistory~
    +filePath() Optional~String~
    +endangeredNames() List~DocumentSpeciesScreener.Name~
  }
  class DocumentUpload {
    <<value>>
    +long projectId
    +String regionCode
    +long memberId
    +String displayName
    +long sizeBytes
    +String sha256
    +String filePath
  }
```

### CandidateReview

```mermaid
classDiagram
  direction LR
  class CandidateReview {
    <<value>>
    +List~Long~ ids
    +CandidateStatus status
    +String comment
    +changes() boolean
  }
```

### DocumentSpeciesScreener

```mermaid
classDiagram
  direction LR
  class DocumentSpeciesScreener {
    <<port>>
    +extract() Result
  }
  class Mention {
    <<value>>
    +String ktsn
    +String name
    +String grade
    +String page
    +int count
    +String quote
  }
  class Name {
    <<value>>
    +String ktsn
    +String name
    +String grade
  }
  class Result {
    <<value>>
    +String fileKind
    +int units
    +String extractor
    +List~Mention~ mentions
    +List~String~ warnings
  }
  Result --> Mention
```

### NearbySpeciesSummary

```mermaid
classDiagram
  direction LR
  class Count {
    <<value>>
    +int radiusM
    +long total
    +long grade1
    +long grade2
  }
  class NearbySpeciesSummary {
    <<value>>
    +boolean datasetPresent
    +List~Count~ counts
  }
  NearbySpeciesSummary --> Count
```

### RegionSpecies

```mermaid
classDiagram
  direction LR
  class Card {
    <<value>>
    +String ktsn
    +String koreanName
    +String scientificName
    +String taxonGroup
    +String grade
    +String photoUrl
    +String photoCredit
    +String photoPage
    +Map~String,String~ sourceFields
  }
  class Observations {
    <<value>>
    +boolean datasetPresent
    +boolean matchingRecords
    +long total
    +long grade1
    +long grade2
    +Integer lastYear
    +String source
    +List~Card~ cards
  }
  class PhotoStatus {
    <<enum>>
  }
  class RegionSpecies {
    <<value>>
    +Summary summary
    +List~VisibleCard~ cards
    +PhotoStatus photoStatus
    +SpeciesCardPolicy.Status settingsStatus
  }
  class Status {
    <<enum>>
  }
  class Summary {
    <<value>>
    +Long endangeredCount
    +Long grade1
    +Long grade2
    +Integer lastObservedYear
    +String source
    +String note
    +Status status
  }
  class VisibleCard {
    <<value>>
    +Map~String,Object~ fields
  }
  Observations --> Card
  RegionSpecies --> Summary
  RegionSpecies --> VisibleCard
  RegionSpecies --> PhotoStatus
  RegionSpecies --> Status
  Summary --> Status
```

### SpeciesCardPolicy

```mermaid
classDiagram
  direction LR
  class SpeciesCardPolicy {
    <<value>>
    +Set~String~ fields
    +boolean freeAccess
    +Status status
    +read() SpeciesCardPolicy
    +display() RegionSpecies.VisibleCard
    +photosVisible() boolean
    +usablePhoto() boolean
  }
```

### SpeciesDisplaySelection

```mermaid
classDiagram
  direction LR
  class Field {
    <<value>>
    +String key
    +String label
    +validate() List~String~
    +project() RegionSpecies.VisibleCard
  }
  class SpeciesDisplaySelection {
    <<value>>
    +List~String~ selected
    +List~Field~ available
    +boolean valid
    +validate() List~String~
    +project() RegionSpecies.VisibleCard
  }
  SpeciesDisplaySelection --> Field
```

### 포트와 상태값

```mermaid
classDiagram
  direction LR
  class CandidateSourceKind {
    <<enum>>
    DOCUMENT
    PUBLIC_RECORD
    MANUAL
  }
  class CandidateStatus {
    <<enum>>
    UNREVIEWED
    KEEP
    NEED_MORE
    EXCLUDED
  }
  class NearbySpeciesRepository {
    <<port>>
    +summarize() NearbySpeciesSummary
  }
  class ObservedPrecision {
    <<enum>>
    DAY
    MONTH
    YEAR
  }
  class RegionSpeciesRepository {
    <<port>>
    +find() RegionSpecies.Observations
  }
  class SpeciesDisplayRepository {
    <<port>>
    +availableFields() List~SpeciesDisplaySelection.Field~
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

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
