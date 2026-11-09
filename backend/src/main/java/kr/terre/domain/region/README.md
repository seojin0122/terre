# 행정경계 (`region`)

행정경계는 시도·시군구·읍면동 같은 행정 구역이다.
지역 검색·하위 지역 목록과 지역별 요약·보호종 현황 조회를 맡고, 다른 도메인에는 위치가 어느 행정동에 속하는지 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### RegionService

![RegionService 그림](diagrams/diagram-01-f974bd82.svg)

### RegionReferenceService

![RegionReferenceService 그림](diagrams/diagram-02-702d9f18.svg)
