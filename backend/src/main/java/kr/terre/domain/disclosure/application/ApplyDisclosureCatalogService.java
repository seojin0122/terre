package kr.terre.domain.disclosure.application;

import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.disclosure.model.DisclosureCatalogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 검증된 대조표의 공시 지표를 다른 기준표와 같은 트랜잭션으로 적용한다. */
@Service
@RequiredArgsConstructor
public class ApplyDisclosureCatalogService {
    private final DisclosureCatalogRepository repository;

    @Transactional
    public int apply(List<DisclosureIndicatorInput> indicators, String source, String dataVersion, LocalDate refDate) {
        var rows = indicators.stream().map(DisclosureIndicatorInput::toModel).toList();
        return rows.isEmpty() ? 0 : repository.apply(rows, source, dataVersion, refDate);
    }
}
