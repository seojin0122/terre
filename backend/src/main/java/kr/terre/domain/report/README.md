# 보고서 (report)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 7 |
| application | 6 |
| model | 13 |
| infrastructure | 11 |
| **합계** | **37** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class CrosswalkLinks {
    <<rules>>
    +tnfdCodes() List~String~
    +esrsCodes() List~String~
    +links() Map~Long, Set~Long~~
    +unresolved() List~String~
  }
  class Definition {
    <<value>>
    +long id
    +String framework
    +String disclosure
    +String crossTnfd
    +String crossEsrs
    +tnfdCodes() List~String~
    +esrsCodes() List~String~
    +links() Map~Long, Set~Long~~
  }
  class EvidenceQualification {
    <<rules>>
    +qualifies() boolean
  }
  class ExportJob {
    <<value>>
    +long id
    +long orgId
    +ReportFormat format
    +String framework
    +Long siteId
    +ReportStatus status
    +String message
    +OffsetDateTime createdAt
    +OffsetDateTime finishedAt
    +String filePath
  }
  class Indicator {
    <<value>>
    +String leapStage
    +String disclosureCode
    +boolean fulfilled
    +create() Map~String, Object~
  }
  class IndicatorFulfillment {
    <<rules>>
    +statusOf() Status
    +singleScope() Status
    +acrossSites() Status
    +acrossSitesWithCommonReason() Status
  }
  class ReportConflictNotice {
    <<rules>>
    +snapshot() Map~String, Object~
  }
  class ReportExportStore {
    <<port>>
    +create() ExportJob
    +find() Optional~ExportJob~
    +list() List~ExportJob~
    +snapshot() Map~String, Object~
    +start() boolean
    +complete() void
    +fail() void
  }
  class ReportExporter {
    <<interface>>
    +supports() boolean
  }
  class ReportFileStorage {
    <<interface>>
  }
  class ReportFormat {
    <<enum>>
    PDF
    XLSX
  }
  class ReportLeapSummary {
    <<rules>>
    +create() Map~String, Object~
  }
  class ReportSnapshotSource {
    <<port>>
    +capture() Map~String, Object~
  }
  class ReportStatus {
    <<enum>>
    QUEUED
    RUNNING
    DONE
    FAILED
  }
  class SiteState {
    <<value>>
    +long siteId
    +boolean qualifies
    +boolean explained
    +statusOf() Status
    +singleScope() Status
    +acrossSites() Status
    +acrossSitesWithCommonReason() Status
  }
  class Status {
    <<enum>>
    FULFILLED
  }
  class Viewer {
    <<value>>
    +long memberId
    +String role
    +Long orgId
  }
  ExportJob --> ReportFormat
  ExportJob --> ReportStatus
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class ReportCrosswalkController {
    <<presentation>>
  }
  class ReportExportController {
    <<presentation>>
  }
  class ReportItemsController {
    <<presentation>>
  }
  class ReportSummaryController {
    <<presentation>>
  }
  class ReportCrosswalkService {
    <<application>>
  }
  class ReportExportService {
    <<application>>
  }
  class ReportItemQueryService {
    <<application>>
  }
  class ReportSnapshotCaptureService {
    <<application>>
  }
  class ReportExportStore {
    <<port>>
  }
  class ReportExporter {
    <<port>>
  }
  class ReportFileStorage {
    <<port>>
  }
  class ReportFormat {
    <<enum>>
  }
  class ReportSnapshotSource {
    <<port>>
  }
  class ReportStatus {
    <<enum>>
  }
  class LocalReportFileStorage {
    <<infrastructure>>
  }
  class ReportExportConfiguration {
    <<infrastructure>>
  }
  class ReportExportStoreAdapter {
    <<infrastructure>>
  }
  class ReportLabels {
    <<infrastructure>>
  }
  class ReportPdfWriter {
    <<infrastructure>>
  }
  class ReportSites {
    <<infrastructure>>
  }
  class ReportTexts {
    <<infrastructure>>
  }
  class ReportXlsxWriter {
    <<infrastructure>>
  }
  LocalReportFileStorage ..|> ReportFileStorage
  ReportExportStoreAdapter ..|> ReportExportStore
  ReportPdfWriter ..|> ReportExporter
  ReportSnapshotCaptureService ..|> ReportSnapshotSource
  ReportXlsxWriter ..|> ReportExporter
  ReportCrosswalkService --> ReportItemQueryService
  ReportExportService --> ReportExportStore
  ReportExportService --> ReportFileStorage
  ReportSnapshotCaptureService --> ReportItemQueryService
  ReportCrosswalkController --> ReportCrosswalkService
  ReportExportController --> ReportExportService
  ReportItemsController --> ReportItemQueryService
  ReportSummaryController --> ReportItemQueryService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `assessment` 의 `application` (4곳)
- `disclosure` 의 `application` (6곳)
- `evidence` 의 `application` (8곳)
- `organization` 의 `application` (3곳)
- `reference` 의 `application` (4곳)
- `region` 의 `application` (1곳)
- `setting` 의 `application` (2곳)
- `site` 의 `application` (4곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
