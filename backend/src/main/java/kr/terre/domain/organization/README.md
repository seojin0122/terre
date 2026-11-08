# 기업 (organization)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 1 |
| application | 2 |
| model | 4 |
| infrastructure | 4 |
| **합계** | **11** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
