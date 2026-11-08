# 기준표 (reference)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 11 |
| application | 13 |
| model | 29 |
| infrastructure | 57 |
| **합계** | **110** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.

### ActiveTableVersion

```mermaid
classDiagram
  direction LR
  class ActiveTableVersion {
    <<value>>
    +long id
    +String kind
    +String label
    +Instant uploadedAt
    +String dataVersion
    +LocalDate refDate
  }
```

### ActivityRecommendationCatalogRepository

```mermaid
classDiagram
  direction LR
  class ActivityRecommendationCatalogRepository {
    <<port>>
    +find() List~Entry~
    +groupNames() Map~String, String~
  }
  class Entry {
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
  }
```

### CompanyTable

```mermaid
classDiagram
  direction LR
  class CompanyTable {
    <<value>>
    +CompanyTableKind kind
    +long rows
    +List~CompanyTableVersion~ versions
  }
```

### CompanyTableVersion

```mermaid
classDiagram
  direction LR
  class CompanyTableVersion {
    <<value>>
    +long id
    +String label
    +String fileName
    +Instant uploadedAt
    +boolean active
    +String uploadedBy
    +String dataVersion
    +LocalDate refDate
    +long usedBy
    +String fileSha256
    +boolean canActivate
  }
```

### CompanyWorkbookApplyResult

```mermaid
classDiagram
  direction LR
  class CompanyWorkbookApplyResult {
    <<value>>
    +boolean applied
    +Map~String, Long~ versions
    +Map~String, Integer~ rowCounts
  }
```

### CompanyWorkbookData

```mermaid
classDiagram
  direction LR
  class Activity {
    <<value>>
    +String code
    +String issueCode
    +String groupName
    +String name
    +String mitigationStep
    +String ecosystem
    +String description
    +String difficulty
    +String expectedEffect
    +String execAvailable
    +String basis
    +Source source
    +empty() Rules
  }
  class CompanyWorkbookData {
    <<value>>
    +String dataVersion
    +LocalDate refDate
    +List~Pressure~ pressures
    +List~Industry~ industries
    +List~Isic~ isics
    +List~IndustryLink~ industryLinks
    +List~EnergySource~ energySources
    +List~Issue~ issues
    +List~Activity~ activities
    +List~Indicator~ indicators
    +Rules rules
    +problem() WorkbookValidationError
  }
  class EnergySource {
    <<value>>
    +String code
    +String name
    +String encoreActivity
    +int sort
    +Map~String, String~ levels
    +Source source
    +empty() Rules
  }
  class Indicator {
    <<value>>
    +String framework
    +String code
    +String name
    +String disclosureCode
    +String disclosureName
    +String disclosureNameOrig
    +String summary
    +String leapStage
    +String evidenceClass
    +String supplyChannel
    +String inputType
    +String mvpScope
    +empty() Rules
  }
  class Industry {
    <<value>>
    +String code
    +String name
    +Integer encoreRows
    +String energyMode
    +String energySource
    +String aggNote
    +Map~String, String~ levels
    +Source source
    +empty() Rules
  }
  class IndustryLink {
    <<value>>
    +String ksicCode
    +String isicCode
    +String encoreMatch
    +String encoreRowId
    +String version
    +LocalDate refDate
    +Source source
    +empty() Rules
  }
  class Isic {
    <<value>>
    +String code
    +String nameKo
    +String nameEn
    +Source source
    +empty() Rules
  }
  class Issue {
    <<value>>
    +String code
    +String name
    +List~String~ pressureCodes
    +String locationNote
    +int sort
    +Source source
    +empty() Rules
  }
  class Pressure {
    <<value>>
    +String code
    +String name
    +String encoreName
    +String driver
    +Source source
    +empty() Rules
  }
  class Rules {
    <<value>>
    +Map~String, Integer~ levelScores
    +Map~String, Integer~ locationScores
    +Map~String, Map~String, String~~ matrix
    +empty() Rules
  }
  class Source {
    <<value>>
    +String sheet
    +int row
    +Map~String, Integer~ columns
    +problem() WorkbookValidationError
  }
  Activity --> Source
  CompanyWorkbookData --> Pressure
  CompanyWorkbookData --> Industry
  CompanyWorkbookData --> Isic
  CompanyWorkbookData --> IndustryLink
  CompanyWorkbookData --> EnergySource
  CompanyWorkbookData --> Issue
  CompanyWorkbookData --> Activity
  CompanyWorkbookData --> Indicator
  CompanyWorkbookData --> Rules
  EnergySource --> Source
  Indicator --> Source
  Industry --> Source
  IndustryLink --> Source
  Isic --> Source
  Issue --> Source
  Pressure --> Source
```

### DataSourceReference

```mermaid
classDiagram
  direction LR
  class DataSourceReference {
    <<value>>
    +String code
    +String name
    +String provider
    +String license
    +String asOf
    +String usedFor
    +String url
    +int sort
  }
```

### IndustryMapping

```mermaid
classDiagram
  direction LR
  class Candidate {
    <<value>>
    +String code
    +String title
  }
  class IndustryMapping {
    <<value>>
    +List~Candidate~ candidates
    +Provenance provenance
    +edition() String
    +status() IndustryMappingStatus
    +mappedCode() String
    +requiresActivityDetail() boolean
  }
  class Provenance {
    <<value>>
    +long versionId
    +String label
    +String fileSha256
    +Map~String, String~ sources
  }
  IndustryMapping --> Candidate
  IndustryMapping --> Provenance
```

### IndustryMappingVersion

```mermaid
classDiagram
  direction LR
  class IndustryMappingVersion {
    <<value>>
    +long id
    +String label
    +String fileName
    +String fileSha256
    +Instant uploadedAt
    +boolean active
    +Map~String, String~ sources
    +int rowCount
    +int industryCount
    +int candidateCount
    +int autoMappedCount
    +int requiresActivityDetailCount
  }
```

### IndustryMappingWorkbook

```mermaid
classDiagram
  direction LR
  class IndustryMappingWorkbook {
    <<value>>
    +List~CompanyWorkbookData.Isic~ isics
    +List~CompanyWorkbookData.IndustryLink~ links
    +Map~String, String~ industries
    +List~MappingPath~ paths
    +Map~String, Integer~ rowCounts
    +List~WorkbookValidationError~ errors
    +ok() boolean
    +validated() IndustryMappingWorkbook
  }
  class MappingPath {
    <<value>>
    +String ksicCode
    +String isic4Code
    +String isic5Code
    +int sourceRow
  }
  IndustryMappingWorkbook --> MappingPath
```

### IndustryMatch

```mermaid
classDiagram
  direction LR
  class IndustryMatch {
    <<value>>
    +String code
    +String name
    +List~Isic~ isics
    +Integer encoreRows
    +String energyMode
    +IndustryMapping industryMapping
    +mappingStatus() IndustryMappingStatus
    +mappedCode() String
    +requiresActivityDetail() boolean
    +isicRevision() Integer
  }
```

### PressureType

```mermaid
classDiagram
  direction LR
  class PressureType {
    <<value>>
    +String code
    +String name
    +String driver
  }
```

### WorkbookValidationError

```mermaid
classDiagram
  direction LR
  class WorkbookValidationError {
    <<value>>
    +String sheet
    +int row
    +int column
    +String columnName
    +String code
    +String message
    +location() String
  }
```

### WorkbookValidationResult

```mermaid
classDiagram
  direction LR
  class WorkbookValidationResult {
    <<value>>
    +CompanyWorkbookData data
    +Map~String, Integer~ rowCounts
    +List~WorkbookValidationError~ errors
    +List~WorkbookValidationError~ warnings
    +ok() boolean
  }
```

### 포트와 상태값

```mermaid
classDiagram
  direction LR
  class CompanyIndustryMappingReader {
    <<port>>
    +read() IndustryMappingWorkbook
  }
  class CompanyTableKind {
    <<enum>>
    INDUSTRY_PRESSURE
    ISSUE_ACTIVITY
    FRAMEWORK_INDICATOR
  }
  class CompanyWorkbookApplyRepository {
    <<port>>
    +lock() void
    +hasActive() boolean
    +isCurrent() boolean
    +activeEnergyPressureCodes() Map~String, Set~String~~
    +save() Map~String, Long~
    +mappingIndustryCodes() Set~String~
    +isCurrentMapping() boolean
    +mappingVersions() List~IndustryMappingVersion~
  }
  class CompanyWorkbookFingerprint {
    <<rules>>
    +sha256() String
  }
  class CompanyWorkbookReader {
    <<port>>
    +read() WorkbookValidationResult
  }
  class CompanyWorkbookValidator {
    <<rules>>
    +validate() WorkbookValidationResult
    +validateMappings() List~Isic~
    +requireInheritedEnergySources() void
  }
  class DataSourceRepository {
    <<port>>
    +findAllOrdered() List~DataSourceReference~
  }
  class EnergySourceRepository {
    <<port>>
    +existsByCode() boolean
    +findAll() List~EnergySource~
  }
  class IndustryMappingStatus {
    <<enum>>
    AUTO_MAPPED
    REQUIRES_ACTIVITY_DETAIL
    UNMAPPED
  }
  class IndustryRepository {
    <<port>>
    +findByCode() Optional~IndustryMatch~
    +findClassificationByCode() Optional~IndustryMatch~
    +findNameByCode() Optional~String~
    +findEnergyModeByCode() Optional~String~
    +findEnergySourceByCode() Optional~String~
    +findSchemeByCode() Optional~String~
    +search() List~IndustryMatch~
    +findIsicsByCode() List~IndustryMatch.Isic~
  }
  class PressureTypeRepository {
    <<port>>
    +findAllOrderedBySort() List~PressureType~
  }
  class PriorityThresholds {
    <<rules>>
    +of() Map~String, Integer~
  }
  class TableVersionRepository {
    <<port>>
    +findAllActive() List~ActiveTableVersion~
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class AdminCompanyTablesController {
    <<presentation>>
  }
  class AdminIndustryMappingController {
    <<presentation>>
  }
  class DiagnosisReferenceController {
    <<presentation>>
  }
  class IndustryController {
    <<presentation>>
  }
  class ActivityRecommendationCatalog {
    <<application>>
  }
  class AdminCompanyTablesService {
    <<application>>
  }
  class AdminIndustryMappingService {
    <<application>>
  }
  class ApplyCompanyWorkbookService {
    <<application>>
  }
  class CurrentReferenceVersions {
    <<application>>
  }
  class DataSourceQueryService {
    <<application>>
  }
  class EnergySourceQueryService {
    <<application>>
  }
  class IndustryQueryService {
    <<application>>
  }
  class PressureTypeQueryService {
    <<application>>
  }
  class ValidateCompanyWorkbookService {
    <<application>>
  }
  class ActivityRecommendationCatalogRepository {
    <<port>>
  }
  class CompanyIndustryMappingReader {
    <<port>>
  }
  class CompanyTableKind {
    <<enum>>
  }
  class CompanyWorkbookApplyRepository {
    <<port>>
  }
  class CompanyWorkbookReader {
    <<port>>
  }
  class DataSourceRepository {
    <<port>>
  }
  class EnergySourceRepository {
    <<port>>
  }
  class IndustryMappingStatus {
    <<enum>>
  }
  class IndustryRepository {
    <<port>>
  }
  class PressureTypeRepository {
    <<port>>
  }
  class TableVersionRepository {
    <<port>>
  }
  class CodeRulesSheetParser {
    <<infrastructure>>
  }
  class CompanyIndustryMappingLoader {
    <<infrastructure>>
  }
  class CompanyTableSnapshots {
    <<infrastructure>>
  }
  class CompanyWorkbookStartupLoader {
    <<infrastructure>>
  }
  class DataSourceRepositoryAdapter {
    <<infrastructure>>
  }
  class EnergySourceRepositoryAdapter {
    <<infrastructure>>
  }
  class EnergySourceSheetParser {
    <<infrastructure>>
  }
  class IndicatorSheetParser {
    <<infrastructure>>
  }
  class IndustryLinkSheetParser {
    <<infrastructure>>
  }
  class IndustryPressureSheetParser {
    <<infrastructure>>
  }
  class IndustryRepositoryAdapter {
    <<infrastructure>>
  }
  class IssueActivitySheetParser {
    <<infrastructure>>
  }
  class JdbcActivityRecommendationCatalogRepository {
    <<infrastructure>>
  }
  class JdbcCompanyWorkbookApplyRepository {
    <<infrastructure>>
  }
  class PoiCompanyWorkbookReader {
    <<infrastructure>>
  }
  class PoiIndustryMappingWorkbookReader {
    <<infrastructure>>
  }
  class PressureTypeRepositoryAdapter {
    <<infrastructure>>
  }
  class TableVersionRepositoryAdapter {
    <<infrastructure>>
  }
  class WorkbookTable {
    <<infrastructure>>
  }
  DataSourceRepositoryAdapter ..|> DataSourceRepository
  EnergySourceRepositoryAdapter ..|> EnergySourceRepository
  IndustryRepositoryAdapter ..|> IndustryRepository
  JdbcActivityRecommendationCatalogRepository ..|> ActivityRecommendationCatalogRepository
  JdbcCompanyWorkbookApplyRepository ..|> CompanyWorkbookApplyRepository
  PoiCompanyWorkbookReader ..|> CompanyWorkbookReader
  PoiIndustryMappingWorkbookReader ..|> CompanyIndustryMappingReader
  PressureTypeRepositoryAdapter ..|> PressureTypeRepository
  TableVersionRepositoryAdapter ..|> TableVersionRepository
  ActivityRecommendationCatalog --> ActivityRecommendationCatalogRepository
  AdminCompanyTablesService --> ValidateCompanyWorkbookService
  AdminCompanyTablesService --> ApplyCompanyWorkbookService
  AdminCompanyTablesService --> CompanyWorkbookApplyRepository
  AdminIndustryMappingService --> CompanyIndustryMappingReader
  AdminIndustryMappingService --> ApplyCompanyWorkbookService
  AdminIndustryMappingService --> CompanyWorkbookApplyRepository
  ApplyCompanyWorkbookService --> CompanyWorkbookApplyRepository
  CurrentReferenceVersions --> CompanyWorkbookApplyRepository
  CurrentReferenceVersions --> TableVersionRepository
  DataSourceQueryService --> DataSourceRepository
  EnergySourceQueryService --> EnergySourceRepository
  IndustryQueryService --> IndustryRepository
  PressureTypeQueryService --> PressureTypeRepository
  ValidateCompanyWorkbookService --> CompanyWorkbookReader
  JdbcCompanyWorkbookApplyRepository --> CompanyTableSnapshots
  CompanyIndustryMappingLoader --> CompanyIndustryMappingReader
  CompanyIndustryMappingLoader --> ApplyCompanyWorkbookService
  CompanyWorkbookStartupLoader --> ValidateCompanyWorkbookService
  CompanyWorkbookStartupLoader --> ApplyCompanyWorkbookService
  AdminCompanyTablesController --> AdminCompanyTablesService
  AdminIndustryMappingController --> AdminIndustryMappingService
  DiagnosisReferenceController --> EnergySourceQueryService
  DiagnosisReferenceController --> PressureTypeQueryService
  DiagnosisReferenceController --> CurrentReferenceVersions
  IndustryController --> IndustryQueryService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `disclosure` 의 `application` (4곳)

이 도메인을 쓰는 곳:

- `assessment` → 우리 `application` (6곳)
- `report` → 우리 `application` (4곳)
- `site` → 우리 `application` (2곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
