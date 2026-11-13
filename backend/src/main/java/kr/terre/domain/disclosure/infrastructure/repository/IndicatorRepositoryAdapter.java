package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.infrastructure.entity.IndicatorEntity;
import kr.terre.domain.disclosure.model.IndicatorInput;
import kr.terre.domain.disclosure.model.IndicatorApprovalDefinition;
import kr.terre.domain.disclosure.model.IndicatorRepository;
import kr.terre.domain.disclosure.model.IndicatorRuleRow;
import kr.terre.domain.disclosure.model.IndicatorSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 공시 지표 읽기 포트의 JPA 구현(어댑터). 엔티티를 도메인 값으로 바꿔 돌려준다. */
@Repository
@RequiredArgsConstructor
class IndicatorRepositoryAdapter implements IndicatorRepository {

	private final IndicatorJpaRepository indicatorJpaRepository;

    @Override
    public Optional<IndicatorApprovalDefinition> lockActiveApprovalDefinition(long indicatorId) {
        return indicatorJpaRepository.lockActiveApprovalDefinition(indicatorId).map(d ->
                new IndicatorApprovalDefinition(d.getId(), d.getFrameworkCode(), d.getCode(), d.getName(),
                        d.getRequirements(), d.getDisclosureName(), d.getEvidenceRule(), d.getInputType(), d.getSiteScoped()));
    }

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

	@Override
	public List<IndicatorSummary> findAllActiveByFramework(String frameworkCode) {
		// 1) 공시 기준 코드로 지금 쓰는 지표만, 대조표 순서(정렬 번호·번호 순)로 찾는다
		// 2) 보고서 화면이 읽는 모양(IndicatorSummary)으로 한 줄씩 바꾼다
		return indicatorJpaRepository.findByFrameworkCodeAndActiveTrueOrderBySortAscIdAsc(frameworkCode).stream()
				.map(this::toSummary)
				.toList();
	}

	@Override
	public List<IndicatorRuleRow> findAllActiveByRule(String evidenceRule) {
		// 1) 그 채우는 방법(evidence_rule)에 속한, 지금 쓰는 지표만 번호 순으로 찾는다
		// 2) 자동 근거 쓰기에 필요한 칸(번호 · 근거 분류)만 도메인 값으로 옮긴다
		return indicatorJpaRepository.findByEvidenceRuleAndActiveTrueOrderByIdAsc(evidenceRule).stream()
				.map(e -> new IndicatorRuleRow(e.getId(), e.getCode(), e.getName(), e.getEvidenceClass(), e.getMvpScope()))
				.toList();
	}

	/** 지표 엔티티 한 줄을 보고서 화면이 읽는 요약으로 바꾼다. 공시 항목 칸이 비어 있으면 지표 자체의 코드·이름·요약으로 대신 채운다. */
	private IndicatorSummary toSummary(IndicatorEntity e) {
		// guide = 공시 항목이 요구하는 내용. summary 가 있으면 그걸 쓰고, 없으면 requiredData 로 대신한다
		String guide = e.getSummary() != null ? e.getSummary() : e.getRequiredData();
		// disclosureCode = 공시 항목 코드. 없으면 지표 코드(code)로 본다
		String disclosureCode = e.getDisclosureCode() != null ? e.getDisclosureCode() : e.getCode();
		// disclosureName = 공시 항목 이름. 없으면 지표 이름(name)으로 본다
		String disclosureName = e.getDisclosureName() != null ? e.getDisclosureName() : e.getName();
		// 위에서 정리한 값들로 보고서 화면용 레코드를 만들어 돌려준다
		return new IndicatorSummary(e.getId(), e.getFrameworkCode(), e.getCode(), e.getName(), e.getPillar(),
				e.getEvidenceRule(), e.getEvidenceClass(), guide, disclosureCode, disclosureName, e.getLeapStage(),
				e.getInputType(), e.isSiteScoped(), e.getSupplyChannel(), e.getMvpScope());
	}
}
