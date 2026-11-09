# 고객 프로젝트 (`project`)

고객 프로젝트는 컨설턴트가 고객 기업 한 곳의 대상 지역을 맡아 진행하는 일의 단위다.
프로젝트 등록·목록·상세와 고객 기업 목록, 대상 지역의 관측 자료 올리기·지점 조회를 맡는다.
다른 도메인에는 프로젝트의 기업 번호와 대상 지역만 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### ObservationService

![ObservationService 그림](diagrams/diagram-01-e4e2aef2.svg)

### ProjectService

![ProjectService 그림](diagrams/diagram-02-d91575f9.svg)
