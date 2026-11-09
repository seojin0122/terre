# 지도 레이어 (`map`)

지도 레이어는 지도 화면에 겹쳐 보이는 공간 자료(보호지역·행정경계 등)다.
공개할 레이어 목록을 주고, 화면에 보이는 벡터 타일(MVT)과 지형용 고도 타일(PNG)을 내려준다.

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### TileService

![TileService 그림](diagrams/diagram-01-641b2c40.svg)

### MapLayerService

![MapLayerService 그림](diagrams/diagram-02-8269f694.svg)

### DemTileService

![DemTileService 그림](diagrams/diagram-03-4d00935f.svg)
