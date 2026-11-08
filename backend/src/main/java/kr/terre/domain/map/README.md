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

## 다른 도메인과의 연결

다른 도메인과 직접 import 관계가 없다.

전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.
이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.
