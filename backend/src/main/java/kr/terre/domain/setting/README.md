# 설정 (setting)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 2 |
| application | 4 |
| model | 5 |
| infrastructure | 6 |
| **합계** | **17** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class FreeIssuePolicy {
    <<value>>
    +boolean paywallEnabled
    +List~String~ freeIssueGroups
    +int freeIssueLimit
    +boolean valid
    +validated() FreeIssuePolicy
    +read() FreeIssuePolicy
    +openIssueIds() List~String~
  }
  class Issue {
    <<value>>
    +String id
    +int rank
    +String group
    +validated() FreeIssuePolicy
    +read() FreeIssuePolicy
    +openIssueIds() List~String~
  }
  class IssueAccessRepository {
    <<port>>
    +find() Snapshot
  }
  class ServiceSettingsRepository {
    <<port>>
    +upsertAll() void
  }
  class SettingsRepository {
    <<port>>
    +find() String
  }
  class Snapshot {
    <<value>>
    +String paywallEnabled
    +String freeIssueGroups
    +String freeIssueLimit
    +String organizationPlan
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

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
