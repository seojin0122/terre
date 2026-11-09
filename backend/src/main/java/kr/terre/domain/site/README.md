# 사업장 (`site`)

사업장은 기업이 운영하는 공장·발전소 같은 현장 한 곳이다.
사업장 목록·상세·등록·수정·삭제를 맡고, 사업장 주변의 보호지역·보호종을 반경별로 모아 보여 준다.
다른 도메인에는 소유권을 확인한 뒤 사업장의 업종·위치·입력 정보를 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### SiteService

![SiteService 그림](diagrams/diagram-01-84453959.svg)

### SiteNearbyService

![SiteNearbyService 그림](diagrams/diagram-02-a7bdde43.svg)
