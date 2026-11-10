# 근거 (`evidence`)

근거는 공시 지표를 채웠다는 것을 보여 주는 자료(글·숫자·첨부 파일)다.
기업이 근거항목에 근거를 넣거나 못 채운 이유를 적게 하고, 근거 파일 올리기·내려받기를 맡는다.
진단을 저장할 때 지도·진단·사업장 지표의 자동 근거를 남기고, 올린 PDF 를 분석해 근거가 될 부분을 찾는 일도 한다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### SiteMaterialService

![SiteMaterialService 그림](diagrams/diagram-01-a72d9d25.svg)

### PdfAnalysisService

![PdfAnalysisService 그림](diagrams/diagram-02-62e171c9.svg)

### CompanyReviewService

![CompanyReviewService 그림](diagrams/diagram-03-b2a6e0bb.svg)
