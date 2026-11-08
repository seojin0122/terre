# 공시 기준·지표 (disclosure)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 9 |
| application | 10 |
| model | 14 |
| infrastructure | 13 |
| **합계** | **46** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class Definition {
    <<value>>
    +long id
    +String framework
    +String code
    +String name
    +String disclosure
    +String rule
    +String inputType
    +boolean siteScoped
    +String crossTnfd
    +String crossEsrs
    +findActive() List~Definition~
  }
  class DisclosureCatalogRepository {
    <<port>>
    +apply() int
  }
  class DisclosureIndicator {
    <<value>>
    +String framework
    +String code
    +String name
    +String disclosureCode
    +String disclosureName
    +String disclosureNameOrig
    +String summary
    +String leapStage
    +String evidenceClass
    +String supplyChannel
    +String inputType
    +String mvpScope
    +evidenceRule() String
    +pillar() String
    +screenCode() String
    +siteScoped() boolean
  }
  class EvidenceClassDefault {
    <<rules>>
    +of() String
  }
  class Framework {
    <<value>>
    +String code
    +String name
    +String version
    +int sort
    +normalizeCode() String
  }
  class FrameworkAlreadyExistsException {
    <<exception>>
  }
  class FrameworkRepository {
    <<port>>
    +findExistingCodes() Set~String~
    +existsByCode() boolean
    +findAll() List~Framework~
    +lockForRegistration() void
    +insert() void
    +save() void
  }
  class IndicatorCrosswalkRepository {
    <<port>>
    +findActive() List~Definition~
  }
  class IndicatorInput {
    <<value>>
    +long id
    +String frameworkCode
    +String evidenceRule
    +String inputType
    +boolean siteScoped
  }
  class IndicatorRepository {
    <<port>>
    +findActiveScreening() java.util.List~ScreeningIndicator~
    +findActiveInput() Optional~IndicatorInput~
    +findAllActiveByFramework() List~IndicatorSummary~
    +findAllActiveByRule() List~IndicatorRuleRow~
  }
  class IndicatorRuleRow {
    <<value>>
    +long id
    +String code
    +String name
    +String evidenceClass
    +String mvpScope
  }
  class IndicatorSummary {
    <<value>>
    +long id
    +String frameworkCode
    +String code
    +String name
    +String pillar
    +String evidenceRule
    +String evidenceClass
    +String guide
    +String disclosureCode
    +String disclosureName
    +String leapStage
    +String inputType
  }
  class OrgFrameworkRepository {
    <<port>>
    +saveAll() void
    +lockOrg() void
    +replaceAll() void
    +findByOrgId() List~Framework~
  }
  class ScreeningIndicator {
    <<value>>
    +long id
    +String framework
    +String code
    +String name
    +String requirements
    +String inputType
    +boolean siteScoped
  }
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class AdminFrameworkController {
    <<presentation>>
  }
  class FrameworkController {
    <<presentation>>
  }
  class OrgFrameworkController {
    <<presentation>>
  }
  class AdminFrameworkService {
    <<application>>
  }
  class ApplyDisclosureCatalogService {
    <<application>>
  }
  class FrameworkService {
    <<application>>
  }
  class IndicatorCrosswalkService {
    <<application>>
  }
  class IndicatorInputService {
    <<application>>
  }
  class OrgFrameworkSelectionService {
    <<application>>
  }
  class OrgFrameworkService {
    <<application>>
  }
  class DisclosureCatalogRepository {
    <<port>>
  }
  class FrameworkRepository {
    <<port>>
  }
  class IndicatorCrosswalkRepository {
    <<port>>
  }
  class IndicatorRepository {
    <<port>>
  }
  class OrgFrameworkRepository {
    <<port>>
  }
  class DisclosureCatalogRepositoryAdapter {
    <<infrastructure>>
  }
  class FrameworkRepositoryAdapter {
    <<infrastructure>>
  }
  class IndicatorRepositoryAdapter {
    <<infrastructure>>
  }
  class JdbcIndicatorCrosswalkRepository {
    <<infrastructure>>
  }
  class OrgFrameworkRepositoryAdapter {
    <<infrastructure>>
  }
  DisclosureCatalogRepositoryAdapter ..|> DisclosureCatalogRepository
  FrameworkRepositoryAdapter ..|> FrameworkRepository
  IndicatorRepositoryAdapter ..|> IndicatorRepository
  JdbcIndicatorCrosswalkRepository ..|> IndicatorCrosswalkRepository
  OrgFrameworkRepositoryAdapter ..|> OrgFrameworkRepository
  AdminFrameworkService --> FrameworkRepository
  ApplyDisclosureCatalogService --> DisclosureCatalogRepository
  FrameworkService --> FrameworkRepository
  IndicatorCrosswalkService --> IndicatorCrosswalkRepository
  IndicatorInputService --> IndicatorRepository
  OrgFrameworkSelectionService --> OrgFrameworkService
  OrgFrameworkService --> FrameworkRepository
  OrgFrameworkService --> OrgFrameworkRepository
  AdminFrameworkController --> AdminFrameworkService
  FrameworkController --> FrameworkService
  OrgFrameworkController --> OrgFrameworkSelectionService
```

## 다른 도메인과의 연결

이 도메인을 쓰는 곳:

- `evidence` → 우리 `application` (5곳)
- `member` → 우리 `application` (1곳)
- `reference` → 우리 `application` (4곳)
- `report` → 우리 `application` (6곳)

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
