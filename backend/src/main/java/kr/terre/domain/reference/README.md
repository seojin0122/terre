# 기준표 (`reference`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 11 |
| `application` | 13 |
| `model` | 29 |
| `infrastructure` | 57 |
| **합계** | **110** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  CompanyTable["CompanyTable"]
  CompanyWorkbookApplyRepository["CompanyWorkbookApplyRepository"]
  CompanyWorkbookData["CompanyWorkbookData"]
  CompanyWorkbookValidator["CompanyWorkbookValidator"]
  EnergySource["EnergySource"]
  IndustryMappingWorkbook["IndustryMappingWorkbook"]
  PriorityThresholds["PriorityThresholds"]
  WorkbookValidationError["WorkbookValidationError"]
  WorkbookValidationResult["WorkbookValidationResult"]
  CompanyWorkbookApplyRepository --> CompanyTable
  CompanyWorkbookApplyRepository --> CompanyWorkbookData
  CompanyWorkbookApplyRepository --> IndustryMappingWorkbook
  CompanyWorkbookData --> EnergySource
  CompanyWorkbookData --> WorkbookValidationError
  CompanyWorkbookValidator --> CompanyWorkbookData
  CompanyWorkbookValidator --> WorkbookValidationError
  CompanyWorkbookValidator --> WorkbookValidationResult
  IndustryMappingWorkbook --> CompanyWorkbookData
  IndustryMappingWorkbook --> CompanyWorkbookValidator
  IndustryMappingWorkbook --> WorkbookValidationError
  PriorityThresholds --> CompanyWorkbookData
  WorkbookValidationResult --> CompanyWorkbookData
  WorkbookValidationResult --> WorkbookValidationError
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CompanyTable,CompanyWorkbookData,EnergySource,IndustryMappingWorkbook,PriorityThresholds,WorkbookValidationError,WorkbookValidationResult value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class CompanyWorkbookValidator rules
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CompanyWorkbookApplyRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

### 모델 묶음 2

```mermaid
flowchart LR
  ActiveTableVersion["ActiveTableVersion"]
  DataSourceReference["DataSourceReference"]
  DataSourceRepository["DataSourceRepository"]
  IndustryMapping["IndustryMapping"]
  IndustryMappingStatus["IndustryMappingStatus"]
  IndustryMatch["IndustryMatch"]
  IndustryRepository["IndustryRepository"]
  TableVersionRepository["TableVersionRepository"]
  DataSourceRepository --> DataSourceReference
  IndustryMapping --> IndustryMappingStatus
  IndustryMatch --> IndustryMapping
  IndustryMatch --> IndustryMappingStatus
  IndustryRepository --> IndustryMatch
  TableVersionRepository --> ActiveTableVersion
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class ActiveTableVersion,DataSourceReference,IndustryMapping,IndustryMatch value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class DataSourceRepository,IndustryRepository,TableVersionRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class IndustryMappingStatus state
```

### 모델 묶음 3

```mermaid
flowchart LR
  ActivityRecommendationCatalogRepository["ActivityRecommendationCatalogRepository"]
  CompanyIndustryMappingReader["CompanyIndustryMappingReader"]
  CompanyWorkbookApplyResult["CompanyWorkbookApplyResult"]
  CompanyWorkbookFingerprint["CompanyWorkbookFingerprint"]
  EnergySource["EnergySource"]
  EnergySourceRepository["EnergySourceRepository"]
  IndustryMappingWorkbook["IndustryMappingWorkbook"]
  PressureType["PressureType"]
  PressureTypeRepository["PressureTypeRepository"]
  CompanyIndustryMappingReader --> IndustryMappingWorkbook
  EnergySourceRepository --> EnergySource
  PressureTypeRepository --> PressureType
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CompanyWorkbookApplyResult,CompanyWorkbookFingerprint,EnergySource,IndustryMappingWorkbook,PressureType value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ActivityRecommendationCatalogRepository,CompanyIndustryMappingReader,EnergySourceRepository,PressureTypeRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

### 모델 묶음 4

```mermaid
flowchart LR
  CompanyTable["CompanyTable"]
  CompanyTableKind["CompanyTableKind"]
  CompanyTableVersion["CompanyTableVersion"]
  CompanyWorkbookApplyRepository["CompanyWorkbookApplyRepository"]
  CompanyWorkbookReader["CompanyWorkbookReader"]
  IndustryMappingVersion["IndustryMappingVersion"]
  WorkbookValidationResult["WorkbookValidationResult"]
  CompanyTable --> CompanyTableKind
  CompanyTable --> CompanyTableVersion
  CompanyWorkbookApplyRepository --> CompanyTable
  CompanyWorkbookApplyRepository --> CompanyTableKind
  CompanyWorkbookApplyRepository --> CompanyTableVersion
  CompanyWorkbookApplyRepository --> IndustryMappingVersion
  CompanyWorkbookReader --> WorkbookValidationResult
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CompanyTable,CompanyTableVersion,IndustryMappingVersion,WorkbookValidationResult value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CompanyWorkbookApplyRepository,CompanyWorkbookReader port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class CompanyTableKind state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AdminIndustryMappingService

```mermaid
flowchart LR
  AdminIndustryMappingController["AdminIndustryMappingController"]
  AdminIndustryMappingService["AdminIndustryMappingService"]
  CompanyIndustryMappingReader["CompanyIndustryMappingReader"]
  CompanyWorkbookApplyRepository["CompanyWorkbookApplyRepository"]
  JdbcCompanyWorkbookApplyRepository["JdbcCompanyWorkbookApplyRepository"]
  PoiIndustryMappingWorkbookReader["PoiIndustryMappingWorkbookReader"]
  AdminIndustryMappingController -->|호출| AdminIndustryMappingService
  AdminIndustryMappingService -->|사용| CompanyIndustryMappingReader
  PoiIndustryMappingWorkbookReader -.->|구현| CompanyIndustryMappingReader
  AdminIndustryMappingService -->|사용| CompanyWorkbookApplyRepository
  JdbcCompanyWorkbookApplyRepository -.->|구현| CompanyWorkbookApplyRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AdminIndustryMappingController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class AdminIndustryMappingService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CompanyIndustryMappingReader,CompanyWorkbookApplyRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcCompanyWorkbookApplyRepository,PoiIndustryMappingWorkbookReader infrastructure
```

### PressureTypeQueryService

```mermaid
flowchart LR
  DiagnosisReferenceController["DiagnosisReferenceController"]
  PressureTypeQueryService["PressureTypeQueryService"]
  PressureTypeRepository["PressureTypeRepository"]
  PressureTypeRepositoryAdapter["PressureTypeRepositoryAdapter"]
  DiagnosisReferenceController -->|호출| PressureTypeQueryService
  PressureTypeQueryService -->|사용| PressureTypeRepository
  PressureTypeRepositoryAdapter -.->|구현| PressureTypeRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class DiagnosisReferenceController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class PressureTypeQueryService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class PressureTypeRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class PressureTypeRepositoryAdapter infrastructure
```

### IndustryQueryService

```mermaid
flowchart LR
  IndustryController["IndustryController"]
  IndustryQueryService["IndustryQueryService"]
  IndustryRepository["IndustryRepository"]
  IndustryRepositoryAdapter["IndustryRepositoryAdapter"]
  IndustryController -->|호출| IndustryQueryService
  IndustryQueryService -->|사용| IndustryRepository
  IndustryRepositoryAdapter -.->|구현| IndustryRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class IndustryController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class IndustryQueryService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class IndustryRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class IndustryRepositoryAdapter infrastructure
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `disclosure`의 `application`: import 4개

이 도메인의 타입을 가져다 쓰는 곳:

- `assessment` → `application`: import 5개
- `report` → `application`: import 4개
- `site` → `application`: import 2개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
