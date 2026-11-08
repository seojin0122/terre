# 보고서 (`report`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 7 |
| `application` | 6 |
| `model` | 13 |
| `infrastructure` | 11 |
| **합계** | **37** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  CrosswalkLinks["CrosswalkLinks"]
  EvidenceQualification["EvidenceQualification"]
  ExportJob["ExportJob"]
  IndicatorFulfillment["IndicatorFulfillment"]
  ReportExportStore["ReportExportStore"]
  ReportExporter["ReportExporter"]
  ReportFileStorage["ReportFileStorage"]
  ReportFormat["ReportFormat"]
  ReportStatus["ReportStatus"]
  ExportJob --> ReportFormat
  ExportJob --> ReportStatus
  ReportExportStore --> ExportJob
  ReportExportStore --> ReportFormat
  ReportExporter --> ReportFormat
  ReportFileStorage --> ReportFormat
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CrosswalkLinks,EvidenceQualification,ExportJob,IndicatorFulfillment value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ReportExportStore,ReportExporter,ReportFileStorage port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ReportFormat,ReportStatus state
```

### 모델 묶음 2

```mermaid
flowchart LR
  ReportConflictNotice["ReportConflictNotice"]
  ReportLeapSummary["ReportLeapSummary"]
  ReportSnapshotSource["ReportSnapshotSource"]
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ReportConflictNotice,ReportLeapSummary value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ReportSnapshotSource port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### ReportExportService

```mermaid
flowchart LR
  LocalReportFileStorage["LocalReportFileStorage"]
  ReportExportController["ReportExportController"]
  ReportExportService["ReportExportService"]
  ReportExportStore["ReportExportStore"]
  ReportExportStoreAdapter["ReportExportStoreAdapter"]
  ReportFileStorage["ReportFileStorage"]
  ReportExportController -->|호출| ReportExportService
  ReportExportService -->|사용| ReportExportStore
  ReportExportStoreAdapter -.->|구현| ReportExportStore
  ReportExportService -->|사용| ReportFileStorage
  LocalReportFileStorage -.->|구현| ReportFileStorage
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ReportExportController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class ReportExportService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ReportExportStore,ReportFileStorage port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class LocalReportFileStorage,ReportExportStoreAdapter infrastructure
```

### ReportItemQueryService

```mermaid
flowchart LR
  ReportItemQueryService["ReportItemQueryService"]
  ReportItemsController["ReportItemsController"]
  ReportItemsController -->|호출| ReportItemQueryService
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ReportItemsController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class ReportItemQueryService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

### ReportCrosswalkService

```mermaid
flowchart LR
  ReportCrosswalkController["ReportCrosswalkController"]
  ReportCrosswalkService["ReportCrosswalkService"]
  ReportCrosswalkController -->|호출| ReportCrosswalkService
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ReportCrosswalkController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class ReportCrosswalkService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `assessment`의 `application`: import 4개
- `disclosure`의 `application`: import 6개
- `evidence`의 `application`: import 8개
- `organization`의 `application`: import 3개
- `reference`의 `application`: import 4개
- `region`의 `application`: import 1개
- `setting`의 `application`: import 2개
- `site`의 `application`: import 4개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
