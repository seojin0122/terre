package kr.terre.domain.disclosure.application;

import java.util.List;
import kr.terre.domain.disclosure.model.IndicatorCrosswalkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 보고서가 대조표의 공식 대응을 읽는 공개 창구. */
@Service
@RequiredArgsConstructor
public class IndicatorCrosswalkService {
    private final IndicatorCrosswalkRepository repository;
    public record Definition(long id, String framework, String code, String name, String disclosure,
            String rule, String inputType, boolean siteScoped, String crossTnfd, String crossEsrs) {}
    public List<Definition> definitions() {
        return repository.findActive().stream().map(d -> new Definition(d.id(), d.framework(), d.code(),
                d.name(), d.disclosure(), d.rule(), d.inputType(), d.siteScoped(), d.crossTnfd(), d.crossEsrs())).toList();
    }
}
