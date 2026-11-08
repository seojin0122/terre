# 지도 레이어 (map)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 4 |
| application | 3 |
| model | 9 |
| infrastructure | 3 |
| **합계** | **19** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
