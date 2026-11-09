# 생물종 (`species`)

> 이 파일은 `python scripts/gen_backend_docs.py` 가 코드에서 만든다. 직접 고치면 다음 실행 때 사라진다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### DocumentCandidateService

![DocumentCandidateService 그림](diagrams/diagram-01-867f3fd5.svg)

### CandidateService

![CandidateService 그림](diagrams/diagram-02-e1f2b41c.svg)

### RegionSpeciesService

![RegionSpeciesService 그림](diagrams/diagram-03-ae35d0b2.svg)
