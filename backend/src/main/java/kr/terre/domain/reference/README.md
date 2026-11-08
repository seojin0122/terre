# 기준표 (reference)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 11 |
| application | 13 |
| model | 29 |
| infrastructure | 57 |
| **합계** | **110** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
