# 근거 (evidence)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 13 |
| application | 12 |
| model | 30 |
| infrastructure | 21 |
| **합계** | **76** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
