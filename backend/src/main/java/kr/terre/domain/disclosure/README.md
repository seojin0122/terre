# 공시 기준·지표 (`disclosure`)

공시 기준은 기업이 자연 관련 정보를 보고할 때 따르는 틀(TNFD 등)이고, 지표는 그 틀이 요구하는 보고 항목이다.
공시 기준은 관리자가 등록·수정하고, 지표는 기준표 파일을 적용할 때 함께 들어온다. 기업이 따를 공시 기준도 여기서 고른다.
다른 도메인에는 지표의 입력 방식과 공시 기준 사이의 대응(대조표)을 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### FrameworkService

![FrameworkService 그림](diagrams/diagram-01-68d4cff1.svg)

### AdminFrameworkService

![AdminFrameworkService 그림](diagrams/diagram-02-18e20323.svg)

### OrgFrameworkSelectionService

![OrgFrameworkSelectionService 그림](diagrams/diagram-03-081fdb74.svg)
