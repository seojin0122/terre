# 보고서 (report)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 7 |
| application | 6 |
| model | 13 |
| infrastructure | 11 |
| **합계** | **37** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
