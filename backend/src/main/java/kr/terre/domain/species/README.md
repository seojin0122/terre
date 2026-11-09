# 생물종 (`species`)

생물종은 멸종위기종처럼 보호가 필요한 종과 그 관측 기록이다.
문서에서 찾은 보호종 후보를 컨설턴트가 검토·승인하게 하고, 지역별 보호종 현황을 보여 준다.
다른 도메인에는 위치 주변의 반경별 보호종 수와 승인된 종 목록을 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### DocumentCandidateService

![DocumentCandidateService 그림](diagrams/diagram-01-867f3fd5.svg)

### CandidateService

![CandidateService 그림](diagrams/diagram-02-e1f2b41c.svg)

### RegionSpeciesService

![RegionSpeciesService 그림](diagrams/diagram-03-ae35d0b2.svg)
