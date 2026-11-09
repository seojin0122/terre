# 기업 (`organization`)

기업은 사업장과 회원이 속한 회사 단위다.
다른 도메인이 기업을 만들거나 이름을 읽을 때 쓰는 공개 서비스만 둔다(자체 API 는 없다).

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### OrganizationService

![OrganizationService 그림](diagrams/diagram-01-62e2e8e8.svg)
