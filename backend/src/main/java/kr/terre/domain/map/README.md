# 지도 레이어 (`map`)

## 계층별 파일 수

`package-info.java`를 포함한 파일 수다.

| 계층 | Java 파일 |
| --- | ---: |
| `presentation` | 4 |
| `application` | 3 |
| `model` | 9 |
| `infrastructure` | 3 |
| **합계** | **19** |

## `model` 타입 관계

상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.
필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.
**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.

```mermaid
flowchart LR
  DemTile["DemTile"]
  ElevationSource["ElevationSource"]
  ElevationSourceException["ElevationSourceException"]
  MapLayer["MapLayer"]
  MapLayerRepository["MapLayerRepository"]
  MapLayers["MapLayers"]
  TileCoords["TileCoords"]
  TileLayer["TileLayer"]
  TileRepository["TileRepository"]
  DemTile --> TileCoords
  ElevationSource --> DemTile
  ElevationSource --> TileCoords
  MapLayerRepository --> MapLayer
  MapLayers --> MapLayer
  TileLayer --> TileCoords
  TileRepository --> TileCoords
  TileRepository --> TileLayer
  classDef value fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class DemTile,MapLayer,MapLayers,TileCoords value
  classDef rules fill:#E8F5E9,stroke:#5C9361,color:#173B20
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ElevationSource,MapLayerRepository,TileRepository port
  classDef state fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class ElevationSourceException,TileLayer state
```

## 계층 연결 예시

파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.
실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.

### TileService

```mermaid
flowchart LR
  JdbcTileRepository["JdbcTileRepository"]
  TileController["TileController"]
  TileRepository["TileRepository"]
  TileService["TileService"]
  TileController -->|호출| TileService
  TileService -->|사용| TileRepository
  JdbcTileRepository -.->|구현| TileRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class TileController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class TileService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class TileRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcTileRepository infrastructure
```

### MapLayerService

```mermaid
flowchart LR
  JdbcMapLayerRepository["JdbcMapLayerRepository"]
  MapLayerController["MapLayerController"]
  MapLayerRepository["MapLayerRepository"]
  MapLayerService["MapLayerService"]
  MapLayerController -->|호출| MapLayerService
  MapLayerService -->|사용| MapLayerRepository
  JdbcMapLayerRepository -.->|구현| MapLayerRepository
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class MapLayerController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class MapLayerService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class MapLayerRepository port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class JdbcMapLayerRepository infrastructure
```

### DemTileService

```mermaid
flowchart LR
  DemTileController["DemTileController"]
  DemTileService["DemTileService"]
  ElevationSource["ElevationSource"]
  FileElevationSource["FileElevationSource"]
  DemTileController -->|호출| DemTileService
  DemTileService -->|사용| ElevationSource
  FileElevationSource -.->|구현| ElevationSource
  classDef presentation fill:#E8F0FE,stroke:#5278B7,color:#172B4D
  class DemTileController presentation
  classDef application fill:#E8F5E9,stroke:#5C9361,color:#173B20
  class DemTileService application
  classDef port fill:#FFF3D6,stroke:#B98725,color:#493000
  class ElevationSource port
  classDef infrastructure fill:#F3E8FF,stroke:#8863B2,color:#35204C
  class FileElevationSource infrastructure
```

## 다른 도메인과의 연결

다른 도메인과 직접 import 관계가 없다.

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
