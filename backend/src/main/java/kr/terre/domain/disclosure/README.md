# 공시 기준·지표 (`disclosure`)

> 이 파일은 `python scripts/gen_backend_docs.py` 가 코드에서 만든다. 직접 고치면 다음 실행 때 사라진다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### FrameworkService

![FrameworkService 그림](diagrams/diagram-01-68d4cff1.svg)

### AdminFrameworkService

![AdminFrameworkService 그림](diagrams/diagram-02-18e20323.svg)

### OrgFrameworkSelectionService

![OrgFrameworkSelectionService 그림](diagrams/diagram-03-081fdb74.svg)
