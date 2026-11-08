# 근거 (`evidence`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 13 |
| `application` | 12 |
| `model` | 29 |
| `infrastructure` | 21 |
| **합계** | **75** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

```mermaid
flowchart LR
  AssessmentEvidenceText["AssessmentEvidenceText"]
  CompanyReviewBusy["CompanyReviewBusy"]
  EvidenceAssessmentRepository["EvidenceAssessmentRepository"]
  EvidenceSourceKind["EvidenceSourceKind"]
  GeneratedAssessmentEvidence["GeneratedAssessmentEvidence"]
  MaterialPdfReader["MaterialPdfReader"]
  SiteMaterial["SiteMaterial"]
  SiteMaterialRepository["SiteMaterialRepository"]
  SurveySummary["SurveySummary"]
  AssessmentEvidenceText --> GeneratedAssessmentEvidence
  EvidenceAssessmentRepository --> GeneratedAssessmentEvidence
  SiteMaterialRepository --> SiteMaterial
  SiteMaterialRepository --> SurveySummary
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class AssessmentEvidenceText,CompanyReviewBusy,GeneratedAssessmentEvidence,SiteMaterial,SurveySummary value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class EvidenceAssessmentRepository,MaterialPdfReader,SiteMaterialRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class EvidenceSourceKind state
```

### 모델 묶음 2

```mermaid
flowchart LR
  CorpEvidence["CorpEvidence"]
  EvidenceInputRepository["EvidenceInputRepository"]
  EvidenceReportRepository["EvidenceReportRepository"]
  EvidenceReportRow["EvidenceReportRow"]
  Explanation["Explanation"]
  ExplanationKind["ExplanationKind"]
  InvalidEvidenceInputException["InvalidEvidenceInputException"]
  ManualEvidence["ManualEvidence"]
  SavedExplanation["SavedExplanation"]
  CorpEvidence --> InvalidEvidenceInputException
  EvidenceInputRepository --> CorpEvidence
  EvidenceInputRepository --> Explanation
  EvidenceInputRepository --> ManualEvidence
  EvidenceInputRepository --> SavedExplanation
  EvidenceReportRepository --> EvidenceReportRow
  EvidenceReportRepository --> SavedExplanation
  Explanation --> ExplanationKind
  Explanation --> InvalidEvidenceInputException
  SavedExplanation --> ExplanationKind
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CorpEvidence,EvidenceReportRow,Explanation,ManualEvidence,SavedExplanation value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class EvidenceInputRepository,EvidenceReportRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ExplanationKind,InvalidEvidenceInputException state
```

### 모델 묶음 3

```mermaid
flowchart LR
  CompanyEvidenceAnalyzer["CompanyEvidenceAnalyzer"]
  CompanyEvidenceReview["CompanyEvidenceReview"]
  CompanyEvidenceSources["CompanyEvidenceSources"]
  CompanyReviewRepository["CompanyReviewRepository"]
  CompanyReviewRules["CompanyReviewRules"]
  PdfAnalysis["PdfAnalysis"]
  PdfAnalysisRepository["PdfAnalysisRepository"]
  PdfScreener["PdfScreener"]
  CompanyEvidenceAnalyzer --> CompanyEvidenceReview
  CompanyEvidenceReview --> PdfAnalysis
  CompanyEvidenceSources --> CompanyEvidenceReview
  CompanyReviewRepository --> CompanyEvidenceReview
  CompanyReviewRules --> PdfAnalysis
  PdfAnalysisRepository --> PdfAnalysis
  PdfScreener --> PdfAnalysis
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class CompanyEvidenceReview,PdfAnalysis value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class CompanyReviewRules rules
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class CompanyEvidenceAnalyzer,CompanyEvidenceSources,CompanyReviewRepository,PdfAnalysisRepository,PdfScreener port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

### 모델 묶음 4

```mermaid
flowchart LR
  MaterialTransactionFailure["MaterialTransactionFailure"]
  UploadRepository["UploadRepository"]
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class MaterialTransactionFailure,UploadRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `disclosure`의 `application`: import 5개
- `organization`의 `application`: import 2개
- `site`의 `application`: import 4개

이 도메인의 타입을 가져다 쓰는 곳:

- `assessment` → `application`: import 1개
- `report` → `application`: import 8개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
