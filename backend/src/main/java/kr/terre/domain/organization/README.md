# 기업 (`organization`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 1 |
| `application` | 2 |
| `model` | 4 |
| `infrastructure` | 4 |
| **합계** | **11** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

```mermaid
flowchart LR
  ContractStatus["ContractStatus"]
  OrganizationPlan["OrganizationPlan"]
  OrganizationRepository["OrganizationRepository"]
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class OrganizationRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ContractStatus,OrganizationPlan state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### OrganizationService

```mermaid
flowchart LR
  OrganizationRepository["OrganizationRepository"]
  OrganizationRepositoryAdapter["OrganizationRepositoryAdapter"]
  OrganizationService["OrganizationService"]
  OrganizationService -->|사용| OrganizationRepository
  OrganizationRepositoryAdapter -.->|구현| OrganizationRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class OrganizationService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class OrganizationRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class OrganizationRepositoryAdapter infrastructure
```

## 다른 도메인과의 연결

이 도메인의 타입을 가져다 쓰는 곳:

- `evidence` → `application`: import 2개
- `member` → `application`: import 1개
- `member` → `model`: import 1개
- `report` → `application`: import 3개
- `site` → `application`: import 1개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
