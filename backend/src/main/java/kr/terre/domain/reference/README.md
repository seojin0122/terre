# 기준표 (`reference`)

기준표는 진단이 쓰는 기준 자료(업종·발전원·압력 종류, 업종-압력·이슈-활동 대조표 등)다.
관리자가 기준표 파일을 검증·적용하고 버전을 바꿔 활성화하게 한다.
다른 도메인에는 업종 검색·압력 종류·지금 활성인 대조표 버전을 공개 서비스로 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### AdminIndustryMappingService

![AdminIndustryMappingService 그림](diagrams/diagram-01-74ba98e9.svg)

### PressureTypeQueryService

![PressureTypeQueryService 그림](diagrams/diagram-02-c94ae879.svg)

### IndustryQueryService

![IndustryQueryService 그림](diagrams/diagram-03-23752d2d.svg)
