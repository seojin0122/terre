# 지도 레이어 (map)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 3 |
| model | 9 |
| infrastructure | 3 |
| **합계** | **19** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class DemTile {
    <<value>>
    +byte[] data
    +boolean dataPresent
    +coordinates() TileCoords
  }
  class ElevationSource {
    <<port>>
    +tile() DemTile
  }
  class ElevationSourceException {
    <<exception>>
  }
  class MapLayer {
    <<value>>
    +String code
    +String name
    +String color
    +boolean defaultOn
    +boolean sensitiveArea
    +String sensitiveType
    +String source
    +String refDate
    +dashed() boolean
  }
  class MapLayerRepository {
    <<port>>
    +findPublicLayers() List~MapLayer~
    +findFeatureRevision() String
  }
  class MapLayers {
    <<value>>
    +String revision
    +List~MapLayer~ layers
    +from() MapLayers
  }
  class TileCoords {
    <<value>>
    +int z
    +int x
    +int y
    +simplifyMeters() double
  }
  class TileLayer {
    <<enum>>
    PROTECTED
    SGG
    EMD
  }
  class TileRepository {
    <<port>>
    +mvt() byte[]
  }
  MapLayers --> MapLayer
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class DemTileController {
    <<presentation>>
  }
  class MapLayerController {
    <<presentation>>
  }
  class TileController {
    <<presentation>>
  }
  class DemTileService {
    <<application>>
  }
  class MapLayerService {
    <<application>>
  }
  class TileService {
    <<application>>
  }
  class ElevationSource {
    <<port>>
  }
  class MapLayerRepository {
    <<port>>
  }
  class TileLayer {
    <<enum>>
  }
  class TileRepository {
    <<port>>
  }
  class FileElevationSource {
    <<infrastructure>>
  }
  class JdbcMapLayerRepository {
    <<infrastructure>>
  }
  class JdbcTileRepository {
    <<infrastructure>>
  }
  FileElevationSource ..|> ElevationSource
  JdbcMapLayerRepository ..|> MapLayerRepository
  JdbcTileRepository ..|> TileRepository
  DemTileService --> ElevationSource
  MapLayerService --> MapLayerRepository
  TileService --> TileRepository
  DemTileController --> DemTileService
  MapLayerController --> MapLayerService
  TileController --> TileService
```

## 다른 도메인과의 연결

다른 도메인과 직접 연결이 없다.

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
