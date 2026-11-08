# Terre 백엔드

현재 Java 코드는 15개 도메인으로 나뉜다. 구조 규칙은 [DDD 안내](../docs/06-backend-ddd.md)를 참고한다.

## 계층 방향

```text
presentation → application → model ← infrastructure
```

## 도메인 간 의존관계

화살표는 출발 도메인이 도착 도메인의 Java 타입을 import한다는 뜻이다. 라벨은 코드에서 확인한 대표 동작이다.
한 도메인이 여러 그림에 다시 나타날 수 있다. 빨간 선은 상대 도메인의 `model` 또는 `infrastructure`를 직접 가져오는 관계다.
분홍색 `setting`·`species`는 서로를 참조하는 순환 관계다.

### 회원

![회원 그림](diagrams/diagram-01-91d7d18a.svg)

### 사업장·지역

![사업장·지역 그림](diagrams/diagram-02-a7156b1e.svg)

### 설정

![설정 그림](diagrams/diagram-03-fa99799a.svg)

### 생물종

![생물종 그림](diagrams/diagram-04-e1a0deea.svg)

### 기준표·근거

![기준표·근거 그림](diagrams/diagram-05-f50004b6.svg)

### 진단·문의

![진단·문의 그림](diagrams/diagram-06-e7032027.svg)

### 보고서

![보고서 그림](diagrams/diagram-07-0e213075.svg)

### 다른 도메인과 직접 import가 없는 곳

`map` · `protectedarea`

### 연결 목록

숫자는 코드의 import 구문 수다. 같은 두 도메인 사이에 여러 계층의 관계가 있으면 각각 표시한다.

| 쓰는 쪽 | 쓰이는 쪽 | 계층 | import 수 |
| --- | --- | --- | ---: |
| `assessment` | `evidence` | `application` | 1 |
| `assessment` | `reference` | `application` | 5 |
| `assessment` | `setting` | `application` | 4 |
| `assessment` | `site` | `application` | 4 |
| `assessment` | `species` | `application` | 2 |
| `evidence` | `disclosure` | `application` | 5 |
| `evidence` | `organization` | `application` | 2 |
| `evidence` | `site` | `application` | 4 |
| `inquiry` | `assessment` | `application` | 2 |
| `inquiry` | `setting` | `application` | 1 |
| `member` | `disclosure` | `application` | 1 |
| `member` | `organization` | `application` | 2 |
| `reference` | `disclosure` | `application` | 4 |
| `region` | `species` | `application` | 3 |
| `report` | `assessment` | `application` | 4 |
| `report` | `disclosure` | `application` | 6 |
| `report` | `evidence` | `application` | 8 |
| `report` | `organization` | `application` | 3 |
| `report` | `reference` | `application` | 4 |
| `report` | `region` | `application` | 1 |
| `report` | `setting` | `application` | 2 |
| `report` | `site` | `application` | 4 |
| `setting` | `species` | `application` | 1 |
| `site` | `organization` | `application` | 1 |
| `site` | `reference` | `application` | 2 |
| `site` | `region` | `application` | 3 |
| `site` | `setting` | `application` | 1 |
| `site` | `species` | `application` | 1 |
| `site` | `species` | `model` ⚠️ | 1 |
| `species` | `project` | `application` | 1 |
| `species` | `setting` | `application` | 2 |

### 계층 규칙과 다른 직접 참조

다른 도메인은 그 도메인의 `application` 공개 서비스로만 부른다.
다만 **그 서비스가 돌려주는 타입을 이름으로 쓰는 것은 계약의 일부라 허용한다** —
같은 파일이 그 도메인의 `application` 도 함께 쓰고 있으면 그 경우다.
막는 것은 서비스를 건너뛰고 포트·저장소·엔티티를 직접 부르는 것이다.

| 파일 | 가져오는 계층 | 판정 |
| --- | --- | --- |
| `site/application/SiteNearbyService.java` | `species.model` | 계약 타입 — 공개 서비스도 함께 쓴다 |

## 도메인별 계층 연결 예시

각 README는 해당 도메인의 계층 연결 예시만 다룬다.

| 도메인 | 이름 | Java 파일 |
| --- | --- | ---: |
| [`assessment`](src/main/java/kr/terre/domain/assessment/README.md) | 진단 | 41 |
| [`disclosure`](src/main/java/kr/terre/domain/disclosure/README.md) | 공시 기준·지표 | 46 |
| [`evidence`](src/main/java/kr/terre/domain/evidence/README.md) | 근거 | 75 |
| [`inquiry`](src/main/java/kr/terre/domain/inquiry/README.md) | 프로젝트 문의 | 17 |
| [`map`](src/main/java/kr/terre/domain/map/README.md) | 지도 레이어 | 19 |
| [`member`](src/main/java/kr/terre/domain/member/README.md) | 회원(계정) | 38 |
| [`organization`](src/main/java/kr/terre/domain/organization/README.md) | 기업 | 11 |
| [`project`](src/main/java/kr/terre/domain/project/README.md) | 고객 프로젝트 | 31 |
| [`protectedarea`](src/main/java/kr/terre/domain/protectedarea/README.md) | 보호지역 | 10 |
| [`reference`](src/main/java/kr/terre/domain/reference/README.md) | 기준표 | 110 |
| [`region`](src/main/java/kr/terre/domain/region/README.md) | 행정경계 | 32 |
| [`report`](src/main/java/kr/terre/domain/report/README.md) | 보고서 | 37 |
| [`setting`](src/main/java/kr/terre/domain/setting/README.md) | 설정 | 17 |
| [`site`](src/main/java/kr/terre/domain/site/README.md) | 사업장 | 45 |
| [`species`](src/main/java/kr/terre/domain/species/README.md) | 생물종 | 44 |

## 다시 생성하기

```bash
python scripts/gen_backend_docs.py
```

코드의 타입이나 import가 바뀌면 이 명령을 다시 실행한다.
**이 문서와 도메인별 README는 손으로 고치지 않는다.** 고쳐도 다음 실행 때 사라진다.
내용을 바꾸려면 생성기(`scripts/gen_backend_docs.py`)를 고친다.
