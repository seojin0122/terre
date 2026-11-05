package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.model.DataSourceReference;
import kr.terre.domain.reference.model.DataSourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/** 기존 JPA 데이터 출처 표를 도메인의 불변 조회 값으로 옮긴다. */
@Repository
@RequiredArgsConstructor
class DataSourceRepositoryAdapter implements DataSourceRepository {
    private static final Sort ORDER = Sort.by(Sort.Order.asc("sort"), Sort.Order.asc("code"));
    private final DataSourceJpaRepository repository;

    @Override
    public List<DataSourceReference> findAllOrdered() {
        return repository.findAll(ORDER).stream().map(source -> new DataSourceReference(source.getCode(),
                source.getName(), source.getProvider(), source.getLicense(), source.getAsOf(), source.getUsedFor(),
                source.getUrl(), source.getSort())).toList();
    }
}
