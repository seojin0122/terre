# 기업 (organization)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 1 |
| application | 2 |
| model | 4 |
| infrastructure | 4 |
| **합계** | **11** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class ContractStatus {
    <<enum>>
    NONE
    ACTIVE
    ENDED
  }
  class OrganizationPlan {
    <<enum>>
    FREE
    PRO
  }
  class OrganizationRepository {
    <<port>>
    +findNameById() Optional~String~
    +create() long
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class OrganizationService {
    <<application>>
  }
  class ContractStatus {
    <<enum>>
  }
  class OrganizationPlan {
    <<enum>>
  }
  class OrganizationRepository {
    <<port>>
  }
  class OrganizationRepositoryAdapter {
    <<infrastructure>>
  }
  OrganizationRepositoryAdapter ..|> OrganizationRepository
  OrganizationService --> OrganizationRepository
```

## 다른 도메인과의 연결

이 도메인을 쓰는 곳:

- `evidence` → 우리 `application` (2곳)
- `member` → 우리 `application` (1곳)
- `member` → 우리 `model` (1곳)
- `report` → 우리 `application` (3곳)
- `site` → 우리 `application` (1곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
