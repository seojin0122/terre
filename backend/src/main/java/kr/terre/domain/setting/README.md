# 설정 (setting)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 2 |
| application | 4 |
| model | 5 |
| infrastructure | 6 |
| **합계** | **17** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

```mermaid
classDiagram
  direction LR
  class ServiceSettingsController {
    <<presentation>>
  }
  class IssueAccessService {
    <<application>>
  }
  class ServiceSettingsService {
    <<application>>
  }
  class Settings {
    <<application>>
  }
  class FreeIssuePolicy {
    <<rules>>
  }
  class IssueAccessRepository {
    <<port>>
  }
  class ServiceSettingsRepository {
    <<port>>
  }
  class SettingsRepository {
    <<port>>
  }
  class JdbcIssueAccessRepository {
    <<infrastructure>>
  }
  class JdbcServiceSettingsRepository {
    <<infrastructure>>
  }
  class JdbcSettingsRepository {
    <<infrastructure>>
  }
  JdbcIssueAccessRepository ..|> IssueAccessRepository
  JdbcServiceSettingsRepository ..|> ServiceSettingsRepository
  JdbcSettingsRepository ..|> SettingsRepository
  IssueAccessService --> IssueAccessRepository
  ServiceSettingsService --> ServiceSettingsRepository
  ServiceSettingsService --> Settings
  Settings --> SettingsRepository
  ServiceSettingsController --> ServiceSettingsService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `species` 의 `application` (1곳)

이 도메인을 쓰는 곳:

- `assessment` → 우리 `application` (4곳)
- `inquiry` → 우리 `application` (1곳)
- `report` → 우리 `application` (2곳)
- `site` → 우리 `application` (1곳)
- `species` → 우리 `application` (2곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
