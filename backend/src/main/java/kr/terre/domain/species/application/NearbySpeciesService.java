package kr.terre.domain.species.application;

import java.util.List;
import kr.terre.domain.species.model.NearbySpeciesRepository;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 다른 도메인이 기업 관측의 반경별 고유 보호종 수만 읽는 공개 application 서비스다. */
@Service
@RequiredArgsConstructor
public class NearbySpeciesService {

    private final NearbySpeciesRepository repository;

    /** 종별 관측 원본을 전달하지 않고 기업 범위 집계만 반환한다. */
    public NearbySpeciesSummary summarize(long orgId, double lat, double lng, List<Integer> visibleRadiiM) {
        // 1) 기업 번호와 대표점 및 공개 가능한 반경만 저장소 포트에 전달한다.
        return repository.summarize(orgId, lat, lng, visibleRadiiM);
    }
}
