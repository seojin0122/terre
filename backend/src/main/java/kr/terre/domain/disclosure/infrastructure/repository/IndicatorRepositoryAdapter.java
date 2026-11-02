package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.Optional;
import kr.terre.domain.disclosure.model.IndicatorInput;
import kr.terre.domain.disclosure.model.IndicatorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 공시 지표 읽기 포트의 JPA 구현(어댑터). 엔티티를 도메인 값으로 바꿔 돌려준다. */
@Repository
@RequiredArgsConstructor
class IndicatorRepositoryAdapter implements IndicatorRepository {

	private final IndicatorJpaRepository indicatorJpaRepository;

    @Override
    public java.util.List<kr.terre.domain.disclosure.model.ScreeningIndicator> findActiveScreening(java.util.List<Long> ids) {
        return indicatorJpaRepository.findAllById(ids).stream().filter(e -> e.isActive()).map(e ->
                new kr.terre.domain.disclosure.model.ScreeningIndicator(e.getId(), e.getFrameworkCode(), e.getCode(),
                        e.getName(), java.util.stream.Stream.of(e.getRequiredData(), e.getSummary())
                        .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining("\n")),
                        e.getInputType(), e.isSiteScoped())).toList();
    }

	@Override
	public Optional<IndicatorInput> findActiveInput(long indicatorId) {
		// 1) 번호로 지금 쓰는 지표만 찾는다(쓰지 않는 지표는 없는 것과 같다)
		// 2) 근거 입력에 필요한 칸만 도메인 값으로 옮긴다
		return indicatorJpaRepository.findByIdAndActiveTrue(indicatorId)
				.map(e -> new IndicatorInput(e.getId(), e.getFrameworkCode(), e.getEvidenceRule(), e.getInputType(),
						e.isSiteScoped()));
	}
}
