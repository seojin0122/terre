# 지역 요약 보호지역 계산 성능 최적화

---

## 1. 개요

- **대상:** 지도에서 시군구를 선택하면 뜨는 요약 패널의 "보호지역" 항목이다. 호출 경로는 `GET /api/v1/regions/{code}` → `RegionService.summary()` → `JdbcRegionRepository.protectedAreas()` 이다.
- **응답:** 보호지역 그룹별 "내 지역 안에 든 면적 · 비율" 목록과, 그룹 사이 중복 면적을 한 번만 센 합계(union area)다.
- **기존 비용:** 요청마다 `ST_Intersection(보호지역.geom, 지역.geom)` 을 실행하고 `ST_Area(geom::geography)` 로 면적을 쟀다. 지역 경계의 꼭짓점 수와 교차 후보 수에 비례해 느려지며, 시군구 평균 **0.89초** 였다.
- **변경:** 적재 시점에 최하위 행정구역(읍면동) 단위로 겹친 면적을 사전 집계해 두고(`protected_area_region_overlap`, `protected_area_region_total`), 요청 시에는 `WITH RECURSIVE` 로 하위 코드를 모은 뒤 `sum()` 만 한다. 도형 연산이 요청 경로에서 빠진다.
- **정합성:** 두 표에 적힌 `generation` 이 현재 자료의 `generation` 과 다르면(`IS_PREPARED` 거짓) 기존 공간 교차 경로로 응답한다(6절). 하위 지역의 합이 상위 지역과 같다는 것이 적재 때 검증된 지역만 사전 집계로 답한다(7절).

```mermaid
flowchart LR
    W[지도 화면] -->|GET /regions/코드| C["RegionController.detail()"]
    C --> S["RegionService.summary()"]
    S --> R["JdbcRegionRepository.protectedAreas()<br/>보호지역 목록 + 합계"]
    S --> O["geometry() · 고도 · 출현 종<br/>(이 글의 범위 밖)"]
```

---

## 2. 예전 방식: 누를 때마다 공간 교차 계산

컴퓨터는 지역 경계와 보호지역을 **도형(다각형)** 으로 가지고 있다.
면적을 구하려면 두 도형이 겹치는 부분의 도형을 계산(공간 교차)한 뒤 그 넓이를 재야 한다.

```
   지역 경계            보호지역              겹친 부분
  ┌─────────┐         ╭───────╮            ┌─────────┐
  │         │    +    │       │     =      │    ╭──┐ │
  │         │         │       │            │    │▓▓│ │  ← 이 넓이를 잰다
  └─────────┘         ╰───────╯            └────┴──┘─┘
```

```mermaid
flowchart LR
    A[지역을 누름] --> B[지역 경계 도형 꺼내기]
    B --> C[근처 보호지역 찾기]
    C --> D[겹친 부분 계산<br/>공간 교차 · 가장 오래 걸림]
    D --> E[면적 재기]
    E --> F[화면에 표시]
```

큰 지역일수록 경계선이 길고 안에 든 보호지역도 많아서 오래 걸렸다. 시군구는 평균 **0.89초**가 걸렸다.

---

## 3. 1단계 개선: 같은 공간 교차를 두 번 하지 않기

예전 코드는 **목록**을 만들 때 한 번, **합계**를 만들 때 또 한 번 같은 공간 교차를 계산했다.

```
전:  목록 만들기 → 공간 교차        합계 만들기 → 공간 교차   (같은 계산 2번)
후:  공간 교차 1번 → 그 결과로 목록도 만들고 합계도 만든다
```

작업 전 측정에서 이것만으로 계산 시간이 40~50% 정도 줄었다. 하지만 큰 지역은 공간 교차 한 번 자체가 여전히 오래 걸렸다.

> 🔧 **코드에서는** `protectedAreas()` 가 아래 SQL 을 차례로 부른다. 이 길은 지금도 남아 있고, 6절의 "느린 길"이 바로 이것이다.
>
> | 순서 | 부르는 것 | 하는 일 |
> | --- | --- | --- |
> | 1 | `HAS_PUBLIC_AREAS` | 공개 보호지역 자료가 있나 (없으면 "자료 없음") |
> | 2 | `FIND_OVERLAPPING_IDS` | `ST_Intersects` 로 지역에 닿는 보호지역 번호만 고른다 |
> | 3 | `READ_DISPLAY_GROUPS` | 보호지역마다 화면에 묶어 보일 그룹 · 이름을 읽는다 |
> | 4 | `READ_CLIPPED_GROUPS` | `ST_Intersection` 을 **딱 한 번** 하고 그룹별 면적과 조각을 돌려준다 |
> | 5 | Java 에서 정렬 | 목록: 면적 큰 순 · 같으면 번호 순 |
> | 6 | `total()` → `UNION_AREA` | 4번의 결과 도형을 다시 써서 합친 면적(합계)을 구한다 — 보호지역 원본과 다시 교차하지 않는다 |

---

## 4. 2단계 개선: 미리 재 두고, 누르면 더하기만

### 생각의 출발점

행정구역은 **시도는 시군구로, 시군구는 읍면동으로 빈틈없이 나뉜다.**
그러면 시군구의 값은 그 아래 가장 작은 단위(읍면동)의 값을 더해서 구할 수 있다.

```mermaid
flowchart TD
    S[강원특별자치도<br/>시도] --> G1[평창군<br/>시군구]
    S --> G2[정선군<br/>시군구]
    S --> G3[...]
    G1 --> E1[대관령면<br/>읍면동]
    G1 --> E2[진부면<br/>읍면동]
    G1 --> E3[...]
    G2 --> E4[...]
    style E1 fill:#e3f2e3
    style E2 fill:#e3f2e3
    style E3 fill:#e3f2e3
    style E4 fill:#e3f2e3
```

그래서 **가장 작은 단위(전국 3,558곳)** 마다 보호지역 면적을 한 번만 재서 표에 적어 둔다.

### 미리 적어 두는 표

| 가장 작은 단위 | 보호지역 | 겹친 면적 |
| --- | --- | ---: |
| 대관령면 | 오대산 국립공원 | 30 km² |
| 진부면 | 오대산 국립공원 | 90 km² |
| 진부면 | ○○ 생태경관보전지역 | 15 km² |
| … | … | … |

※ 숫자는 예시

### 시군구를 누르면

```
평창군을 누름
   │
   ├─ 평창군 아래의 가장 작은 단위를 찾는다 (대관령면, 진부면, …)
   │
   └─ 표에서 그 줄만 골라 더한다
         오대산 국립공원 = 30 + 90 + … = 120 km²
         ○○ 생태경관     = 15 + …      =  15 km²
```

**공간 교차 계산이 없다.** 덧셈만 하므로 큰 시군구를 눌러도 0.1초 안에 끝난다.

```mermaid
flowchart LR
    subgraph 자료를_넣을_때["자료를 넣을 때 (가끔, 약 40초)"]
        L1[가장 작은 단위마다 공간 교차 계산] --> L2[면적을 표에 적기]
    end
    subgraph 누를_때["시군구를 누를 때 (매번, 평균 0.065초)"]
        R1[아래 단위 찾기] --> R2[표의 숫자 더하기] --> R3[화면 표시]
    end
    L2 -. 미리 적어 둔 표 .-> R2
```

> 🔧 **코드에서는**
>
> **자료를 넣을 때** (적재 스크립트 → DB 함수)
>
> | 순서 | 부르는 것 | 하는 일 |
> | --- | --- | --- |
> | 1 | `scripts/load_data.py` 의 `main()` | 보호지역(`parks3km`, `vworld`)이나 행정경계(`regions`)를 넣은 뒤 아래 함수를 부른다 |
> | 2 | `SELECT refresh_protected_area_display()` | 지도용 보호지역 자료를 준비하고, 이어서 3번을 부른다 (V37 에서 바꿈) |
> | 3 | `rebuild_protected_area_region_overlap()` | 가장 작은 단위마다 공간 교차를 계산해 두 표를 새로 채운다 (V37 에서 새로 만듦) |
> | → | 표 `protected_area_region_overlap` | 지역 × 보호지역 그룹 → 겹친 면적 |
> | → | 표 `protected_area_region_total` | 지역 → 지역 면적, 보호지역 합친 면적 |
>
> **시군구를 누를 때** (`protectedAreas()` → `preparedSummary()`)
>
> | 순서 | 부르는 것 | 하는 일 |
> | --- | --- | --- |
> | 1 | `IS_PREPARED` | 표가 최신이고 고른 지역을 더할 수 있나 (6절) |
> | 2 | `FIND_LEAVES` | 고른 지역 아래로 내려가 가장 작은 단위의 코드만 모은다 (`WITH RECURSIVE`) |
> | 3 | `READ_PREPARED_GROUPS` | 그 줄의 면적을 그룹별로 `sum()` 한다 → **목록** |
> | 4 | `READ_PREPARED_TOTAL` | 지역 면적과 합친 면적을 `sum()` 한다 → **합계** |
> | 5 | Java 에서 정렬 | 목록 순서 규칙은 느린 길과 같다 |
>
> 누를 때 부르는 SQL 에는 `ST_` 로 시작하는 도형 함수가 **하나도 없다.** 더하기(`sum`)만 한다.

---

## 5. 겹친 보호지역을 두 번 세지 않을까?

합계는 "보호지역을 모두 합친 땅의 넓이"다. 두 보호지역이 같은 땅을 덮으면 그 땅은 한 번만 세야 한다.

```
     국립공원 10 km²
   ╭───────────╮
   │      ╭────┼──────╮
   │      │ 겹침│      │  습지 4 km²   (겹친 곳 3 km²)
   ╰──────┼────╯      │
          ╰───────────╯

   단순히 더하면   10 + 4 = 14 km²   ✗ (겹친 3 km² 를 두 번 셈)
   올바른 합계     10 + 4 − 3 = 11 km²   ✓
```

그래서 표에는 보호지역별 면적 말고도 **가장 작은 단위마다 "합친 면적"** 을 따로 적는다. 이 값은 그 단위 안에서 겹침을 이미 빼고 잰 것이다.

이 작은 단위끼리는 서로 겹치지 않는다. 그래서 이 "합친 면적"을 그냥 더해도 두 번 세는 땅이 없다.

```
  작은 단위 A 의 합친 면적 (겹침 이미 뺌)  11 km²
+ 작은 단위 B 의 합친 면적 (겹침 이미 뺌)   7 km²
= 시군구 합계                            18 km²   ✓
```

> 🔧 **코드에서는**
> - 적재 때 `rebuild_protected_area_region_overlap()` 이 단위마다 공간 교차로 얻은 도형을 `ST_UnaryUnion(ST_Collect(...))` 로 하나로 합친다. 그 넓이(`ST_Area`)를 `protected_area_region_total.protected_km2` 에 적는다. 겹친 땅은 합칠 때 하나가 된다.
> - 국립공원 3km 참고 영역은 목록에는 보이지만 이 합친 면적에서는 뺀다.
> - 누를 때는 `READ_PREPARED_TOTAL` 이 `sum(protected_km2)` 로 값을 더하기만 한다.

---

## 6. 미리 적어 둔 표가 옛날 것이면?

보호지역이나 행정경계 자료를 새로 넣으면, 미리 적어 둔 표는 **옛날 자료로 잰 숫자**가 된다.
이를 막으려고 자료마다 **버전 번호**를 붙인다.

```
  보호지역 자료 버전  ─┐
                       ├─▶  표를 만들 때 이 두 번호를 함께 적어 둔다
  행정경계 자료 버전  ─┘

  누를 때:  "표에 적힌 번호" == "지금 자료의 번호" ?
            같으면 → 표를 쓴다 (빠름)
            다르면 → 예전처럼 공간 교차로 계산한다 (느리지만 정확)
```

```mermaid
flowchart LR
    A["시군구를 누름"] --> O["고른 지역끼리<br/>땅이 겹치나?"]
    O --> B["표가 지금 자료와 같은 버전인가?"]
    B --> C{"고른 지역이<br/>protected_area_region_total 에 있나?"}
    C -- 없음 --> F["공간 교차로 계산 (느린 길)"]
    C -- 있음 --> D["미리 계산한 표를 더함 (빠른 길)"]
    D --> E[화면 표시]
    F --> E
```

> 🔧 **코드에서는** 버전 번호가 표 `protected_area_display_state` 한 줄에 모여 있다.
>
> | 언제 | 무엇이 | 어느 번호를 올리나 |
> | --- | --- | --- |
> | 보호지역 자료가 바뀜 | 트리거 `invalidate_protected_area_display()` (V18) | `generation` |
> | 행정경계 자료가 바뀜 | 트리거 `invalidate_protected_area_regions()` (V37 새로 만듦) | `region_generation` |
> | 표를 다 채움 | `refresh_protected_area_display()` | 그때의 두 번호를 `overlap_generation`, `overlap_region_generation` 에 적는다 |
>
> `IS_PREPARED` 는 `generation = overlap_generation` 이고 `region_generation = overlap_region_generation` 일 때만 참이다.
>
> 그보다 먼저, `RegionService.summary()` 가 `geometry()` 에서 구한 "고른 지역끼리 겹침"(`overlapping`)을 넘긴다. 이 값이 참이면 `IS_PREPARED` 를 묻지 않고 느린 길로 간다.

**어느 길로 가도 답은 같다.** 느린 길은 표를 쓸 수 없을 때도 정확한 값을 내는 경로다.
자료를 넣는 작업이 끝날 때 표를 다시 채우면(약 40초) 다시 빠른 길로 돌아간다.

---

## 7. 경계가 딱 맞지 않는 지역은?

더하기 방식은 "자식 지역을 모으면 부모 지역과 **정확히** 같은 모양"이라는 전제가 있어야 맞다.
자료를 만들 때 이것을 지역마다 확인한다.

```
  잘 맞는 경우                        안 맞는 경우
  ┌────┬────┐                         ┌────┬────┐
  │ A  │ B  │  A+B = 부모 ✓           │ A  │ B ░│  ░ = 빈틈이나 겹침
  └────┴────┘                         └────┴────┘
  → 아래 단위의 숫자를 더한다           → 이 지역만 예전처럼 공간 교차로 계산
```

- 빈틈이나 겹침이 화면의 가장 작은 단위(0.01 km²)보다 작으면 맞는 것으로 본다.
- 🔧 **코드에서는** `rebuild_protected_area_region_overlap()` 이 아래 단계부터 올라가며 검사한다.
  - **겹침 검사:** 자식 면적의 합(`ST_Area` 의 합)이 부모 면적과 같은지 본다.
  - **빈틈 검사:** 자식을 합친 모양과 부모의 차이(`ST_SymDifference`)가 없는지 본다.
  - 둘 다 통과한 지역만 `protected_area_region_total` 에 적는다. 표에 없는 지역은 `IS_PREPARED` 가 거짓이 되어 느린 길로 간다.
- 현재 자료에서는 **전국 시군구 256곳 모두** 더하기 방식으로 답할 수 있었다.

---

## 8. 결과

### 얼마나 빨라졌나 (한 번 누를 때 평균)

```
            전 ─────────────────────────────▶  후
시군구      ████████████████████  0.89초       █▍ 0.065초 (약 14배)

            ※ 막대는 "전"을 20칸으로 맞춘 비율
```

| 고른 지역 | 전 | 후 | 몇 배 |
| --- | ---: | ---: | ---: |
| 시군구 | 0.89 초 | 0.065 초 | 약 14배 |

※ 개발자 컴퓨터(운영 자료 사본)에서 잰 값이다. 실제 서비스 서버에서는 숫자가 달라질 수 있다.

---

## 9. 대신 치르는 것

| 항목 | 내용 |
| --- | --- |
| 저장 공간 | 미리 적어 두는 표 두 개, 약 **1.1 MB** (4,060줄) |
| 자료 넣는 시간 | 보호지역 · 행정경계를 넣을 때 표를 다시 채우는 데 **약 40초** 더 걸림 |
| 서비스 배포 | 배포할 때는 표를 채우지 않는다. 다음 자료 적재 때까지는 느린 길(직접 계산)로 답한다 |
| 표 채우기 실패 | 실패해도 자료 적재는 그대로 성공하고, 요약은 느린 길로 정확하게 답한다 |

---

## 10. 용어 정리

| 말 | 쉬운 뜻 |
| --- | --- |
| 도형 · 다각형 | 지도 위의 땅 모양을 점들의 목록으로 적은 것 |
| 공간 교차 | 두 도형이 겹친 부분의 도형을 구하는 계산(`ST_Intersection`). 오래 걸린다 |
| 읍면동 | 행정구역의 가장 작은 단위. 미리 계산은 이 단위로 한다 |
| 미리 계산(사전 계산) | 자주 쓰는 답을 미리 구해 표에 적어 두는 것 |
| 버전 번호(세대) | 자료가 바뀔 때마다 1씩 올라가는 번호. 표가 옛날 것인지 판단하는 데 쓴다 |
| 대체 경로(느린 길) | 표를 쓸 수 없을 때 예전처럼 공간 교차로 계산하는 경로 |

---

## 부록: 부르는 함수 한눈에 보기

```mermaid
flowchart TD
    subgraph LOAD["자료를 넣을 때"]
        P["scripts/load_data.py main()"] --> RF["refresh_protected_area_display()"]
        RF --> RB["rebuild_protected_area_region_overlap()"]
        RB --> T1[("protected_area_region_overlap")]
        RB --> T2[("protected_area_region_total")]
        RF --> ST[("protected_area_display_state<br/>버전 번호")]
    end

    subgraph REQ["시군구를 누를 때"]
        API["GET /regions/{code}"] --> SV["RegionService.summary()"]
        SV --> PA["JdbcRegionRepository.protectedAreas()"]
        PA --> IP{"IS_PREPARED"}
        IP -- 참 --> PS["preparedSummary()<br/>FIND_LEAVES<br/>READ_PREPARED_GROUPS<br/>READ_PREPARED_TOTAL"]
        IP -- 거짓 --> SL["느린 길<br/>FIND_OVERLAPPING_IDS<br/>READ_DISPLAY_GROUPS<br/>READ_CLIPPED_GROUPS<br/>UNION_AREA"]
    end

    T1 -.-> PS
    T2 -.-> PS
    T2 -.-> IP
    ST -.-> IP
```

| 이름 | 어디에 있나 |
| --- | --- |
| `RegionController`, `RegionService` | `backend/.../domain/region/presentation`, `application` |
| `protectedAreas()`, `preparedSummary()`, SQL 상수들 | `backend/.../region/infrastructure/repository/JdbcRegionRepository.java` |
| `refresh_protected_area_display()`, `rebuild_protected_area_region_overlap()`, `invalidate_protected_area_regions()` | `backend/src/main/resources/db/migration/V37__prepare_protected_area_region_overlap.sql` |
| `invalidate_protected_area_display()` | `V18` 마이그레이션 |
| `main()` (적재 후 준비 호출) | `scripts/load_data.py` |

---

## 11. 성과 (수치)

시군구를 한 번 눌렀을 때의 보호지역 계산 기준이다.

| 지표 | 전 | 후 | 변화 |
| --- | ---: | ---: | --- |
| 응답 시간(평균) | 0.89 초 | 0.065 초 | **약 14배 빠름**, 0.825초 단축 (−93%) |
| 누를 때 실행하는 도형 함수(`ST_*`) | 매번 `ST_Intersection` 등 | **0개** (`sum` 만) | 요청 경로에서 공간 연산 제거 |
| 같은 공간 교차 횟수(1단계 개선) | 2번 | 1번 | 계산 시간 40~50% 감소(작업 전 측정) |
| 더하기 방식으로 답할 수 있는 시군구 | — | 256곳 중 **256곳** | 전부 빠른 길 사용 |

대신 치르는 비용은 저장 공간 약 1.1 MB(4,060줄), 자료를 넣을 때 표 채우기 약 40초다(9절).

※ 개발자 컴퓨터(운영 자료 사본)에서 잰 값이다. 실제 서비스 서버에서는 숫자가 달라질 수 있다.
