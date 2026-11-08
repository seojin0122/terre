# 프로젝트 문의 (inquiry)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 2 |
| model | 7 |
| infrastructure | 4 |
| **합계** | **17** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class InquiryDraft {
    <<value>>
    +InquiryType type
    +String activityGroup
    +Long siteId
    +String contactName
    +String email
    +String wishPeriod
    +String message
    +boolean agree
    +Long assessmentId
    +String issueCode
    +String activityCode
    +contextual() boolean
  }
  class InquiryReceipt {
    <<value>>
    +long id
    +String ticketNo
    +InquiryStatus status
  }
  class InquiryRepository {
    <<port>>
    +submitter() Optional~Submitter~
    +lockSite() boolean
    +create() InquiryReceipt
  }
  class InquiryStatus {
    <<enum>>
  }
  class InquiryType {
    <<enum>>
  }
  class Submitter {
    <<value>>
    +String role
    +String status
    +Long orgId
    +boolean organizationPresent
    +submitter() Optional~Submitter~
    +lockSite() boolean
    +create() InquiryReceipt
  }
  class TicketNumber {
    <<rules>>
    +prefix() String
    +of() String
  }
  InquiryDraft --> InquiryType
  InquiryReceipt --> InquiryStatus
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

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
