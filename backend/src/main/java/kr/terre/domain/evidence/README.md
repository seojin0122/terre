# 근거 (evidence)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 13 |
| application | 12 |
| model | 30 |
| infrastructure | 21 |
| **합계** | **76** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.

### AssessmentEvidenceText

```mermaid
classDiagram
  direction LR
  class AssessmentEvidenceText {
    <<rules>>
    +generate() GeneratedAssessmentEvidence
  }
  class Facts {
    <<value>>
    +String siteName
    +String industryName
    +String locationLevel
    +Double nearestSensitiveAreaM
    +boolean protectedLayerAvailable
    +boolean speciesPresent
    +BigDecimal areaHa
    +String regionCode
    +double lat
    +double lng
    +int coreRadiusM
    +List~String~ pressures
    +generate() GeneratedAssessmentEvidence
  }
```

### CompanyEvidenceReview

```mermaid
classDiagram
  direction LR
  class Assessment {
    <<enum>>
    CONFIRM_IMPLEMENTATION
  }
  class Captured {
    <<value>>
    +Snapshot snapshot
    +String fingerprint
  }
  class CompanyEvidenceReview {
    <<value>>
    +long id
    +long orgId
    +Status status
    +Phase phase
    +String inputHash
    +Snapshot snapshot
    +List~DocumentResult~ documents
    +List~Finding~ findings
    +List~String~ issues
    +String errorCode
    +int attempts
    +OffsetDateTime createdAt
    +ref() String
  }
  class Criteria {
    <<value>>
    +LocalDate periodStart
    +LocalDate periodEnd
    +ref() String
  }
  class Document {
    <<value>>
    +long id
    +DocumentKind kind
    +String fileName
    +String fingerprint
    +ref() String
  }
  class DocumentKind {
    <<enum>>
    CONFIRM_IMPLEMENTATION
  }
  class DocumentResult {
    <<value>>
    +String ref
    +String status
    +Long analysisId
    +List~PdfAnalysis.Candidate~ candidates
    +List~PdfAnalysis.Definition~ indicators
    +String errorCode
  }
  class Finding {
    <<value>>
    +long indicatorId
    +Long siteId
    +Assessment assessment
    +String summary
    +List~String~ missingFacts
    +List~String~ sourceRefs
    +SuggestedTask task
  }
  class History {
    <<value>>
    +long id
    +long orgId
    +Status status
    +Phase phase
    +Criteria criteria
    +String analyzerVersion
    +int attempts
    +String errorCode
    +OffsetDateTime createdAt
    +OffsetDateTime updatedAt
    +ref() String
  }
  class Phase {
    <<enum>>
    CONFIRM_IMPLEMENTATION
  }
  class Priority {
    <<enum>>
  }
  class Request {
    <<value>>
    +String periodStart
    +String periodEnd
    +List~ReviewItem~ items
    +boolean coverageComplete
  }
  class Result {
    <<value>>
    +List~Finding~ items
    +String errorCode
  }
  class ReviewItem {
    <<value>>
    +PdfAnalysis.Definition indicator
    +String evidenceRule
    +Long siteId
    +String siteName
    +List~Source~ sources
  }
  class Site {
    <<value>>
    +long id
    +String name
    +long revision
    +ref() String
  }
  class Snapshot {
    <<value>>
    +Criteria criteria
    +List~Target~ targets
    +List~Site~ sites
    +List~Document~ documents
    +List~Source~ sources
    +String analyzerVersion
  }
  class Source {
    <<value>>
    +String ref
    +String kind
    +String content
    +boolean current
    +String verification
    +Long siteId
    +String state
    +Long indicatorId
    +boolean direct
  }
  class Status {
    <<enum>>
    CONFIRM_IMPLEMENTATION
  }
  class SuggestedTask {
    <<value>>
    +TaskKind kind
    +String title
    +String description
    +Priority priority
  }
  class Target {
    <<value>>
    +PdfAnalysis.Definition indicator
    +String evidenceRule
    +ref() String
  }
  class TaskKind {
    <<enum>>
    CONFIRM_IMPLEMENTATION
  }
  Captured --> Snapshot
  CompanyEvidenceReview --> Status
  CompanyEvidenceReview --> Phase
  CompanyEvidenceReview --> Snapshot
  CompanyEvidenceReview --> DocumentResult
  CompanyEvidenceReview --> Finding
  Document --> DocumentKind
  Finding --> Assessment
  Finding --> SuggestedTask
  History --> Status
  History --> Phase
  History --> Criteria
  Request --> ReviewItem
  Result --> Finding
  ReviewItem --> Source
  Snapshot --> Criteria
  Snapshot --> Target
  Snapshot --> Site
  Snapshot --> Document
  Snapshot --> Source
  SuggestedTask --> TaskKind
  SuggestedTask --> Priority
```

### CompanyEvidenceSources

```mermaid
classDiagram
  direction LR
  class CompanyEvidenceSources {
    <<port>>
    +capture() CompanyEvidenceReview.Captured
    +open() Optional~AttachmentStore.LocalCopy~
  }
  class InputTooLarge {
    <<rules>>
    +capture() CompanyEvidenceReview.Captured
    +open() Optional~AttachmentStore.LocalCopy~
  }
```

### CompanyReviewRepository

```mermaid
classDiagram
  direction LR
  class Claim {
    <<value>>
    +CompanyEvidenceReview review
    +String token
    +boolean acquired
    +claim() Claim
    +checkpoint() boolean
    +finish() void
    +find() Optional~CompanyEvidenceReview~
    +list() List~CompanyEvidenceReview.History~
  }
  class CompanyReviewRepository {
    <<port>>
    +claim() Claim
    +checkpoint() boolean
    +finish() void
    +find() Optional~CompanyEvidenceReview~
    +list() List~CompanyEvidenceReview.History~
  }
```

### CorpEvidence

```mermaid
classDiagram
  direction LR
  class CorpEvidence {
    <<value>>
    +String valueText
    +BigDecimal valueNum
    +String unit
    +Long uploadId
    +boolean removeFile
    +boolean filled
    +of() CorpEvidence
    +evidenceClass() String
  }
```

### EvidenceReportRow

```mermaid
classDiagram
  direction LR
  class EvidenceReportRow {
    <<value>>
    +long indicatorId
    +Long siteId
    +String sourceKind
    +String sourceLabel
    +String evidenceClass
    +String verification
    +String valueText
    +BigDecimal valueNum
    +String unit
    +Long uploadId
    +String fileName
    +String originKey
    +isCurrent() boolean
  }
```

### Explanation

```mermaid
classDiagram
  direction LR
  class Explanation {
    <<value>>
    +ExplanationKind kind
    +String reason
    +String plan
    +String estimateValue
    +String method
    +String assumption
    +of() Explanation
  }
```

### GeneratedAssessmentEvidence

```mermaid
classDiagram
  direction LR
  class GeneratedAssessmentEvidence {
    <<value>>
    +long indicatorId
    +String valueText
    +String sourceKind
    +String sourceLabel
    +String confidence
    +String verification
    +String evidenceClass
  }
```

### ManualEvidence

```mermaid
classDiagram
  direction LR
  class ManualEvidence {
    <<value>>
    +String valueText
    +BigDecimal valueNum
    +String unit
    +String sourceLabel
    +String verification
    +String evidenceClass
    +Long uploadId
    +String fileName
    +OffsetDateTime updatedAt
  }
```

### PdfAnalysis

```mermaid
classDiagram
  direction LR
  class AnalysisUnit {
    <<value>>
    +int firstPage
    +int lastPage
    +List~Long~ indicatorIds
    +UnitStatus status
    +String errorCode
    +int attempts
  }
  class Candidate {
    <<value>>
    +long indicatorId
    +int page
    +String quote
    +String valueText
    +StatementKind statementKind
    +String period
    +String scope
    +List~Measurement~ measurements
    +EvidenceType evidenceType
    +List~VisualEvidence~ visualEvidence
    +List~VisualRange~ visualRanges
    +List~List~Double~~ ocrRegions
  }
  class Definition {
    <<value>>
    +long id
    +String framework
    +String code
    +String name
    +String requirements
    +String inputType
    +boolean siteScoped
  }
  class EvidenceType {
    <<enum>>
  }
  class Measurement {
    <<value>>
    +String sourceQuote
    +String metric
    +String value
    +String unit
    +String period
    +String scope
    +MeasurementKind kind
    +String aggregation
  }
  class MeasurementKind {
    <<enum>>
  }
  class PdfAnalysis {
    <<value>>
    +long id
    +long uploadId
    +long orgId
    +Status status
    +String extractor
    +int pageCount
    +String errorCode
    +List~String~ warnings
    +List~Candidate~ candidates
    +List~Definition~ indicators
    +String fileSha256
    +int attempts
    +sourceError() boolean
  }
  class RangeDetails {
    <<value>>
    +long analysisId
    +int ordinal
    +long reviewedBy
    +List~VisualRange~ ranges
    +StatementKind statementKind
    +String quote
    +String period
    +String scope
  }
  class RangeEvidence {
    <<value>>
    +long id
    +long uploadId
    +long indicatorId
    +Long siteId
    +String valueText
    +OffsetDateTime reviewedAt
    +RangeDetails details
  }
  class RangeStatus {
    <<enum>>
  }
  class Resume {
    <<value>>
    +List~Candidate~ candidates
    +List~AnalysisUnit~ units
  }
  class StatementKind {
    <<enum>>
  }
  class UnitStatus {
    <<enum>>
  }
  class VisualEvidence {
    <<value>>
    +int page
    +String observation
    +String transcribedText
  }
  class VisualRange {
    <<value>>
    +String metric
    +BigDecimal lowerBound
    +BigDecimal upperBound
    +String unit
    +String period
    +int page
    +List~Double~ region
    +RangeStatus status
  }
  AnalysisUnit --> UnitStatus
  Candidate --> StatementKind
  Candidate --> Measurement
  Candidate --> EvidenceType
  Candidate --> VisualEvidence
  Candidate --> VisualRange
  Measurement --> MeasurementKind
  PdfAnalysis --> Candidate
  PdfAnalysis --> Definition
  PdfAnalysis --> AnalysisUnit
  RangeDetails --> VisualRange
  RangeDetails --> StatementKind
  RangeEvidence --> RangeDetails
  Resume --> Candidate
  Resume --> AnalysisUnit
  VisualRange --> RangeStatus
```

### SavedExplanation

```mermaid
classDiagram
  direction LR
  class SavedExplanation {
    <<value>>
    +ExplanationKind kind
    +String reason
    +String plan
    +String estimateValue
    +String method
    +String assumption
    +OffsetDateTime updatedAt
  }
```

### SiteMaterial

```mermaid
classDiagram
  direction LR
  class Metadata {
    <<value>>
    +Type type
    +Integer reportYear
    +String surveyYearLabel
    +LocalDate referenceDate
    +String reportScope
  }
  class SiteMaterial {
    <<value>>
    +long id
    +long orgId
    +long siteId
    +long uploadId
    +Type type
    +Integer reportYear
    +String surveyYearLabel
    +LocalDate referenceDate
    +String reportScope
    +Integer pageCount
    +long revision
    +OffsetDateTime createdAt
  }
  class Type {
    <<enum>>
  }
  Metadata --> Type
  SiteMaterial --> Type
```

### SurveySummary

```mermaid
classDiagram
  direction LR
  class SurveySummary {
    <<value>>
    +String item
    +String period
    +Integer baselineYear
    +String baselineValue
    +String currentValue
    +String unit
    +String compliance
    +String measures
    +String method
    +int sourcePage
  }
```

### UploadRepository

```mermaid
classDiagram
  direction LR
  class Saved {
    <<value>>
    +long id
    +OffsetDateTime uploadedAt
  }
  class StoredUpload {
    <<value>>
    +long id
    +long orgId
    +String fileName
    +String mime
    +String storagePath
  }
  class UploadRepository {
    <<port>>
    +belongsTo() boolean
    +find() Optional~StoredUpload~
    +insert() Saved
  }
```

### 포트와 상태값

```mermaid
classDiagram
  direction LR
  class CompanyEvidenceAnalyzer {
    <<port>>
    +review() CompanyEvidenceReview.Result
  }
  class CompanyReviewBusy {
    <<rules>>
  }
  class CompanyReviewRules {
    <<rules>>
    +key() String
    +sources() List~Source~
    +items() List~ReviewItem~
    +requiresEmissionQuantity() boolean
    +validate() List~Finding~
    +fallback() Finding
  }
  class EvidenceAssessmentRepository {
    <<port>>
    +upsertAssessmentEvidence() void
    +deleteAssessmentEvidence() void
  }
  class EvidenceInputRepository {
    <<port>>
    +currentUploadId() Optional~Long~
    +upsertManual() void
    +findManual() Optional~ManualEvidence~
    +upsertExplanation() void
    +findExplanation() Optional~SavedExplanation~
  }
  class EvidenceReportRepository {
    <<port>>
    +findByOrgAndFramework() List~EvidenceReportRow~
    +explanationsByOrgAndFramework() Map~Long, Map~Long, SavedExplanation~~
  }
  class EvidenceSourceKind {
    <<enum>>
    MAP
    DIAG
    MANUAL
  }
  class ExplanationKind {
    <<enum>>
    NOT_MATERIAL
    NOT_MEASURABLE
    ESTIMATE
  }
  class InvalidEvidenceInputException {
    <<exception>>
  }
  class MaterialPdfReader {
    <<port>>
    +pageCount() int
  }
  class MaterialTransactionFailure {
    <<interface>>
    +rollbackConfirmed() boolean
  }
  class PdfAnalysisRepository {
    <<port>>
    +claim() Claim
    +claim() Claim
    +complete() boolean
    +registerRanges() PdfAnalysis.RangeEvidence
    +findRangeEvidence() Optional~PdfAnalysis.RangeEvidence~
    +find() Optional~PdfAnalysis~
    +findByUpload() List~PdfAnalysis~
  }
  class PdfScreener {
    <<port>>
    +version() String
    +analyze() PdfAnalysis.Result
    +analyze() PdfAnalysis.Result
    +renderPage() java.util.Optional~byte[]~
  }
  class SiteMaterialRepository {
    <<port>>
    +find() Optional~SiteMaterial~
    +findByUpload() Optional~SiteMaterial~
    +list() List~SiteMaterial~
    +hasForOrg() boolean
    +originalFingerprint() Optional~String~
    +insert() SiteMaterial
    +summaries() List~SurveySummary~
    +replaceSummaries() boolean
  }
  class UploadFileType {
    <<rules>>
    +extension() String
    +mimeOf() Optional~String~
    +contentMatches() boolean
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class CompanyReviewController {
    <<presentation>>
  }
  class PdfAnalysisController {
    <<presentation>>
  }
  class ReportItemInputController {
    <<presentation>>
  }
  class SiteMaterialController {
    <<presentation>>
  }
  class UploadController {
    <<presentation>>
  }
  class CompanyReviewService {
    <<application>>
  }
  class EvidenceAssessmentService {
    <<application>>
  }
  class EvidenceInputService {
    <<application>>
  }
  class EvidenceReportQueryService {
    <<application>>
  }
  class MaterialAccessService {
    <<application>>
  }
  class PdfAnalysisService {
    <<application>>
  }
  class SiteMaterialService {
    <<application>>
  }
  class UploadService {
    <<application>>
  }
  class CompanyEvidenceAnalyzer {
    <<port>>
  }
  class CompanyEvidenceSources {
    <<port>>
  }
  class CompanyReviewRepository {
    <<port>>
  }
  class CompanyReviewRules {
    <<rules>>
  }
  class EvidenceAssessmentRepository {
    <<port>>
  }
  class EvidenceInputRepository {
    <<port>>
  }
  class EvidenceReportRepository {
    <<port>>
  }
  class EvidenceSourceKind {
    <<enum>>
  }
  class ExplanationKind {
    <<enum>>
  }
  class MaterialPdfReader {
    <<port>>
  }
  class MaterialTransactionFailure {
    <<port>>
  }
  class PdfAnalysisRepository {
    <<port>>
  }
  class PdfScreener {
    <<port>>
  }
  class SiteMaterialRepository {
    <<port>>
  }
  class UploadRepository {
    <<port>>
  }
  class CompanyReviewExecution {
    <<infrastructure>>
  }
  class EvidenceAssessmentRepositoryAdapter {
    <<infrastructure>>
  }
  class EvidenceInputRepositoryAdapter {
    <<infrastructure>>
  }
  class EvidenceReportRepositoryAdapter {
    <<infrastructure>>
  }
  class HttpCompanyEvidenceAnalyzer {
    <<infrastructure>>
  }
  class HttpPdfScreener {
    <<infrastructure>>
  }
  class JdbcCompanyEvidenceSources {
    <<infrastructure>>
  }
  class JdbcCompanyReviewRepository {
    <<infrastructure>>
  }
  class JdbcMaterialTransactionFailure {
    <<infrastructure>>
  }
  class JdbcPdfAnalysisRepository {
    <<infrastructure>>
  }
  class JdbcSiteMaterialRepository {
    <<infrastructure>>
  }
  class OpenPdfMaterialReader {
    <<infrastructure>>
  }
  class UploadRepositoryAdapter {
    <<infrastructure>>
  }
  EvidenceAssessmentRepositoryAdapter ..|> EvidenceAssessmentRepository
  EvidenceInputRepositoryAdapter ..|> EvidenceInputRepository
  EvidenceReportRepositoryAdapter ..|> EvidenceReportRepository
  HttpCompanyEvidenceAnalyzer ..|> CompanyEvidenceAnalyzer
  HttpPdfScreener ..|> PdfScreener
  JdbcCompanyEvidenceSources ..|> CompanyEvidenceSources
  JdbcCompanyReviewRepository ..|> CompanyReviewRepository
  JdbcMaterialTransactionFailure ..|> MaterialTransactionFailure
  JdbcPdfAnalysisRepository ..|> PdfAnalysisRepository
  JdbcSiteMaterialRepository ..|> SiteMaterialRepository
  OpenPdfMaterialReader ..|> MaterialPdfReader
  UploadRepositoryAdapter ..|> UploadRepository
  CompanyReviewService --> CompanyReviewRepository
  CompanyReviewService --> CompanyEvidenceSources
  CompanyReviewService --> PdfScreener
  CompanyReviewService --> MaterialAccessService
  EvidenceAssessmentService --> EvidenceAssessmentRepository
  EvidenceInputService --> EvidenceInputRepository
  EvidenceInputService --> UploadRepository
  EvidenceInputService --> MaterialAccessService
  EvidenceReportQueryService --> EvidenceReportRepository
  MaterialAccessService --> SiteMaterialRepository
  PdfAnalysisService --> UploadService
  PdfAnalysisService --> UploadRepository
  PdfAnalysisService --> PdfAnalysisRepository
  PdfAnalysisService --> PdfScreener
  PdfAnalysisService --> MaterialAccessService
  SiteMaterialService --> UploadService
  SiteMaterialService --> SiteMaterialRepository
  SiteMaterialService --> MaterialPdfReader
  SiteMaterialService --> MaterialTransactionFailure
  UploadService --> UploadRepository
  UploadService --> MaterialAccessService
  CompanyReviewController --> CompanyReviewService
  PdfAnalysisController --> PdfAnalysisService
  ReportItemInputController --> EvidenceInputService
  SiteMaterialController --> SiteMaterialService
  UploadController --> UploadService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `disclosure` 의 `application` (5곳)
- `organization` 의 `application` (2곳)
- `site` 의 `application` (4곳)

이 도메인을 쓰는 곳:

- `assessment` → 우리 `application` (1곳)
- `report` → 우리 `application` (8곳)
- `species` → 우리 `model` (1곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
