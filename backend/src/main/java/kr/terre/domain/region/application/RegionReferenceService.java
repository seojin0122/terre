package kr.terre.domain.region.application;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.terre.domain.region.model.RegionReferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 위치와 저장된 행정동 코드의 상위 관계를 공개한다. 지도 요약·관측 조회는 호출하지 않는다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RegionReferenceService {
    private final RegionReferenceRepository repository;

    public Optional<RegionReference> locate(double lat, double lng) {
        return repository.locate(lat, lng).map(RegionReference::from);
    }

    public Map<String, RegionReference> hierarchies(Collection<String> codes) {
        var selected = codes.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (selected.isEmpty()) return Map.of();
        return repository.hierarchies(selected).stream().map(RegionReference::from)
                .collect(Collectors.toMap(RegionReference::regionCode, Function.identity()));
    }
}
