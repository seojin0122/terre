# 프로젝트 문의 (inquiry)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 2 |
| model | 7 |
| infrastructure | 4 |
| **합계** | **17** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class InquiryController {
    <<presentation>>
  }
  class InquiryService {
    <<application>>
  }
  class InquiryRepository {
    <<port>>
  }
  class InquiryStatus {
    <<enum>>
  }
  class InquiryType {
    <<enum>>
  }
  class JdbcInquiryRepository {
    <<infrastructure>>
  }
  JdbcInquiryRepository ..|> InquiryRepository
  InquiryService --> InquiryRepository
  InquiryController --> InquiryService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `assessment` 의 `application` (2곳)
- `setting` 의 `application` (1곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
