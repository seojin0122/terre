# 보고서 (`report`)

보고서는 기업이 고른 공시 기준에 맞춰 근거를 모아 정리한 결과물이다.
근거항목마다 충족·설명 완료·미충족을 판정하고, 대응률 요약과 공시 기준 사이의 대응을 보여 준다.
생성 시점의 자료를 고정해 보고서 파일(PDF 등)을 만들고 내려받게 한다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### ReportExportService

![ReportExportService 그림](diagrams/diagram-01-a9928b16.svg)

### ReportItemQueryService

![ReportItemQueryService 그림](diagrams/diagram-02-cac8c32f.svg)

### ReportCrosswalkService

![ReportCrosswalkService 그림](diagrams/diagram-03-2dadebdb.svg)
