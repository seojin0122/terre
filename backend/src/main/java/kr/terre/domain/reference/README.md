# 기준표 (`reference`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 11 |
| `application` | 13 |
| `model` | 29 |
| `infrastructure` | 57 |
| **합계** | **110** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

![모델 묶음 1 그림](diagrams/diagram-01-3807bda7.svg)

### 모델 묶음 2

![모델 묶음 2 그림](diagrams/diagram-02-8fc62eec.svg)

### 모델 묶음 3

![모델 묶음 3 그림](diagrams/diagram-03-a207cab5.svg)

### 모델 묶음 4

![모델 묶음 4 그림](diagrams/diagram-04-b9b51420.svg)

### 모델 묶음 5

![모델 묶음 5 그림](diagrams/diagram-05-3aead54c.svg)

### 모델 묶음 6

![모델 묶음 6 그림](diagrams/diagram-06-f202c97e.svg)

### 모델 묶음 7

![모델 묶음 7 그림](diagrams/diagram-07-4fbf148e.svg)

### 모델 묶음 8

![모델 묶음 8 그림](diagrams/diagram-08-11c0a519.svg)

### 모델 묶음 9

![모델 묶음 9 그림](diagrams/diagram-09-914c071f.svg)

### 모델 묶음 10

![모델 묶음 10 그림](diagrams/diagram-10-64800c59.svg)

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AdminIndustryMappingService

![AdminIndustryMappingService 그림](diagrams/diagram-11-74ba98e9.svg)

### PressureTypeQueryService

![PressureTypeQueryService 그림](diagrams/diagram-12-c94ae879.svg)

### IndustryQueryService

![IndustryQueryService 그림](diagrams/diagram-13-23752d2d.svg)

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `disclosure`의 `application`: import 4개

이 도메인의 타입을 가져다 쓰는 곳:

- `assessment` → `application`: import 5개
- `report` → `application`: import 4개
- `site` → `application`: import 2개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
