package kr.terre.domain.map.model;

import java.util.List;

/** 공개 레이어 구성과 도형 변경 상태를 읽는 저장소 포트. */
public interface MapLayerRepository {

    List<MapLayer> findPublicLayers();

    String findFeatureRevision();
}
