# 진단 (`assessment`)

진단은 사업장 하나가 자연에 주는 압력과 그 위치의 민감도를 따져, 어떤 자연 이슈를 먼저 확인해야 할지 정하는 일이다.
업종·발전원으로 압력 13개의 수준을 계산하고, 보호지역·보호종과의 거리로 위치 민감도를 판정해 이슈마다 확인 우선 그룹을 매긴다.
결과는 그때 쓴 대조표 버전·입력과 함께 스냅샷으로 저장하고, 진단 결과의 핵사곤 지도와 추천 활동 조회도 맡는다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AssessmentService

![AssessmentService 그림](diagrams/diagram-01-42e92484.svg)

### HexMapService

![HexMapService 그림](diagrams/diagram-02-59993496.svg)

### AssessmentActionService

![AssessmentActionService 그림](diagrams/diagram-03-4a9c44c1.svg)
