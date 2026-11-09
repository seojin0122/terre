# 설정 (`setting`)

설정은 운영 중에 관리자가 바꾸는 서비스 값(분석 반경, 무료 이용 범위, 역할별 보호종 표시 항목 등)이다.
관리자의 서비스 설정 조회·수정을 맡고, 다른 도메인에는 설정값과 이슈 열람 가능 여부를 알려 준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### ServiceSettingsService

![ServiceSettingsService 그림](diagrams/diagram-01-a7ca861b.svg)

### IssueAccessService

![IssueAccessService 그림](diagrams/diagram-02-57fdca26.svg)
