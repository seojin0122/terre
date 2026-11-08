# 진단 (`assessment`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 6 |
| `application` | 6 |
| `model` | 14 |
| `infrastructure` | 16 |
| **합계** | **42** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

### 모델 묶음 1

![모델 묶음 1 그림](diagrams/diagram-01-11fd11e1.svg)

### 모델 묶음 2

![모델 묶음 2 그림](diagrams/diagram-02-2d919f7a.svg)

### 모델 묶음 3

![모델 묶음 3 그림](diagrams/diagram-03-6006b850.svg)

### 모델 묶음 4

![모델 묶음 4 그림](diagrams/diagram-04-dd90ca83.svg)

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AssessmentService

![AssessmentService 그림](diagrams/diagram-05-42e92484.svg)

### HexMapService

![HexMapService 그림](diagrams/diagram-06-59993496.svg)

### AssessmentActionService

![AssessmentActionService 그림](diagrams/diagram-07-4a9c44c1.svg)

## 다른 도메인과의 연결

이 도메인이 가져다 쓰는 타입:

- `evidence`의 `application`: import 1개
- `reference`의 `application`: import 5개
- `setting`의 `application`: import 4개
- `site`의 `application`: import 4개
- `species`의 `application`: import 2개

이 도메인의 타입을 가져다 쓰는 곳:

- `inquiry` → `application`: import 2개
- `report` → `application`: import 4개

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
