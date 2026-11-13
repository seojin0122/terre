package kr.terre.domain.disclosure.application;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.model.IndicatorRepository;
import kr.terre.domain.disclosure.model.EvidenceClassDefault;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 다른 도메인(근거 입력 등)이 지표의 입력 정의를 읽는 공개 서비스. 지표 내부 모델 대신 이 서비스의 값만 쓴다. */
@Service
@RequiredArgsConstructor
public class IndicatorInputService {

	// 공시 지표 읽기 포트
	private final IndicatorRepository indicatorRepository;

    /** 분석 당시와 현재 의미가 같은지 확인하는 승인 전용 값. 조회 후 근거 저장까지 한 트랜잭션을 유지한다. */
    public record ApprovalDefinition(long id, String frameworkCode, String code, String name, String requirements,
            String disclosureName, String evidenceRule, String inputType, boolean siteScoped) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ApprovalDefinition> lockActiveApprovalDefinition(long indicatorId) {
        return indicatorRepository.lockActiveApprovalDefinition(indicatorId).map(d ->
                new ApprovalDefinition(d.id(), d.frameworkCode(), d.code(), d.name(), d.requirements(),
                        d.disclosureName(), d.evidenceRule(), d.inputType(), d.siteScoped()));
    }

    public record ScreeningDefinition(long id, String framework, String code, String name, String requirements,
            String inputType, boolean siteScoped) {}

    /** 59번 조회 API와 독립적으로 현재 활성 근거항목의 분석용 정의를 읽는다. */
    public java.util.List<ScreeningDefinition> screeningDefinitions(java.util.List<Long> ids) {
        return indicatorRepository.findActiveScreening(ids).stream().map(d ->
                new ScreeningDefinition(d.id(), d.framework(), d.code(), d.name(), d.requirements(),
                        d.inputType(), d.siteScoped())).toList();
    }

	/**
	 * 지금 쓰는 지표의 입력 정의. 없는 번호이거나 쓰지 않는 지표면 빈 Optional 이다.
	 *
	 * @param id            지표 번호
	 * @param frameworkCode 공시 기준 코드
	 * @param evidenceRule  채우는 방법 — corp 이면 기업이 직접 입력한다
	 * @param inputType     입력 방식 — text · number · file 등(없으면 null)
	 * @param siteScoped    사업장마다 따로 받는 기업 입력 지표인지
	 */
	public record Definition(long id, String frameworkCode, String evidenceRule, String inputType, boolean siteScoped) {
	}

	/** 지표 번호로 입력 정의를 찾는다. 예: 12 → Definition(12, "TNFD", "corp", "text", false) */
	public Optional<Definition> activeDefinition(long indicatorId) {
		// 1) 지금 쓰는 지표만 찾아 2) 공개 값으로 옮긴다
		return indicatorRepository.findActiveInput(indicatorId)
				.map(i -> new Definition(i.id(), i.frameworkCode(), i.evidenceRule(), i.inputType(), i.siteScoped()));
	}

	/** report 도메인이 읽는 지표(근거항목) 한 줄의 공개 값. model.IndicatorSummary 대신 이 값만 다른 도메인에 보인다. */
	public record ActiveIndicator(long id, String frameworkCode, String code, String name, String pillar,
			String evidenceRule, String evidenceClass, String guide, String disclosureCode, String disclosureName,
			String leapStage, String inputType, boolean siteScoped, String supplyChannel, String mvpScope) {
		public ActiveIndicator(long id, String frameworkCode, String code, String name, String pillar,
				String evidenceRule, String evidenceClass, String guide, String disclosureCode, String disclosureName,
				String leapStage, String inputType, boolean siteScoped) {
			this(id, frameworkCode, code, name, pillar, evidenceRule, evidenceClass, guide, disclosureCode,
					disclosureName, leapStage, inputType, siteScoped, null, null);
		}
	}

	/** 공시 기준 하나에 속한 지금 쓰는 지표 전체(대조표 순서). report 도메인이 보고서 화면 목록에 쓴다. */
	public List<ActiveIndicator> listActive(String frameworkCode) {
		// 저장소가 대조표 순서(정렬 번호·번호 순)로 이미 거른 목록을 1) 그대로 2) 공개 값으로 옮긴다
		return indicatorRepository.findAllActiveByFramework(frameworkCode).stream()
				.map(i -> new ActiveIndicator(i.id(), i.frameworkCode(), i.code(), i.name(), i.pillar(),
						i.evidenceRule(), EvidenceClassDefault.of(i.evidenceRule(), i.evidenceClass()), i.guide(), i.disclosureCode(), i.disclosureName(),
						i.leapStage(), i.inputType(), i.siteScoped(), i.supplyChannel(), i.mvpScope()))
				.toList();
	}

	/** 자동 근거 생성에 필요한 활성 지표의 코드·이름·분류·범위를 공개한다. */
	public record ActiveIndicatorByRule(long id, String code, String name, String evidenceClass, String mvpScope) {
		public ActiveIndicatorByRule(long id, String evidenceClass) {
			this(id, null, null, evidenceClass, null);
		}
	}

	/**
	 * 그 채우는 방법에 속한 지금 쓰는 지표 전체(번호 순). 예: evidenceRule="diag" → 진단으로 채우는 지표.
	 * 진단 저장이 그 지표마다 자동 근거를 쓸 때 쓴다(공시 기준과 무관하게 전체 기준에서 찾는다).
	 */
	public List<ActiveIndicatorByRule> listActiveByRule(String evidenceRule) {
		return indicatorRepository.findAllActiveByRule(evidenceRule).stream()
				.map(i -> new ActiveIndicatorByRule(i.id(), i.code(), i.name(),
						EvidenceClassDefault.of(evidenceRule, i.evidenceClass()), i.mvpScope()))
				.toList();
	}
}
