# 프로젝트 문의 (`inquiry`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 4 |
| `application` | 2 |
| `model` | 7 |
| `infrastructure` | 4 |
| **합계** | **17** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

```mermaid
flowchart LR
  InquiryDraft["InquiryDraft"]
  InquiryReceipt["InquiryReceipt"]
  InquiryRepository["InquiryRepository"]
  InquiryStatus["InquiryStatus"]
  InquiryType["InquiryType"]
  TicketNumber["TicketNumber"]
  InquiryDraft --> InquiryType
  InquiryReceipt --> InquiryStatus
  InquiryRepository --> InquiryDraft
  InquiryRepository --> InquiryReceipt
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class InquiryDraft,InquiryReceipt,TicketNumber value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class InquiryRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class InquiryStatus,InquiryType state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### InquiryService

```mermaid
flowchart LR
  InquiryController["InquiryController"]
  InquiryRepository["InquiryRepository"]
  InquiryService["InquiryService"]
  JdbcInquiryRepository["JdbcInquiryRepository"]
  InquiryController -->|호출| InquiryService
  InquiryService -->|사용| InquiryRepository
  JdbcInquiryRepository -.->|구현| InquiryRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class InquiryController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class InquiryService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class InquiryRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcInquiryRepository infrastructure
```

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `assessment`의 `application`: import 2개
- `setting`의 `application`: import 1개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
