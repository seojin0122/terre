package kr.terre.domain.map.application;

import kr.terre.domain.map.model.MapLayerRepository;
import kr.terre.domain.map.model.MapLayers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 공개 레이어와 도형 변경 상태를 한 시점의 목록으로 읽는다. */
@Service
@RequiredArgsConstructor
public class MapLayerService {

    private final MapLayerRepository layers;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MapLayers getPublicLayers() {
        return MapLayers.from(layers.findPublicLayers(), layers.findFeatureRevision());
    }
}
