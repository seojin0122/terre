package kr.terre.domain.reference.application;

import java.util.List;
import kr.terre.domain.reference.model.DataSourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 다른 도메인이 생성 시점의 참고자료 출처를 읽는 공개 경계. 과거 진단 당시 판본과 구분한다. */
@Service
@RequiredArgsConstructor
public class DataSourceQueryService {
    private final DataSourceRepository repository;

    public record Source(String code, String name, String provider, String license, String asOf,
            String usedFor, String url, int sort) {}

    /** DB에 있는 모든 출처와 선택값의 null을 그대로 보존하며, 수정할 수 없는 목록을 반환한다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Source> all() {
        return repository.findAllOrdered().stream().map(source -> new Source(source.code(), source.name(),
                source.provider(), source.license(), source.asOf(), source.usedFor(), source.url(), source.sort()))
                .toList();
    }
}
