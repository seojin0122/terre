package kr.terre.domain.evidence.application;

import java.math.BigDecimal;
import java.util.function.Supplier;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.CorpEvidence;
import kr.terre.domain.evidence.model.EvidenceInputRepository;
import kr.terre.domain.evidence.model.Explanation;
import kr.terre.domain.evidence.model.InvalidEvidenceInputException;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기업이 근거를 채우는 유스케이스: 근거항목 입력(글 · 숫자 · 첨부 파일)과 못 채운 이유(설명 완료).
 * 입력 방식은 지표의 input_type 을 따르고, 사업장별 근거항목은 사업장마다 받는다. 저장은 한 줄 upsert 라 실패하면 전에 저장한 값이 그대로 남는다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceInputService {

	// 근거 입력 문구(직접 입력 근거의 출처 표시)
	private static final String MANUAL_LABEL = "기업 입력";

	// 지표의 입력 정의를 읽는 공시 도메인 공개 서비스
	private final IndicatorInputService indicatorInputService;
	// 사업장이 그 기업 것인지 확인하는 사업장 도메인 공개 서비스
	private final SiteAccess siteAccess;
	// 직원이 고른 기업이 있는지 확인하는 기업 도메인 공개 서비스
	private final OrganizationService organizationService;
	// 기업 입력 근거 · 못 채운 이유 저장소 포트
	private final EvidenceInputRepository evidenceInputRepository;
	// 첨부 파일 표 저장소 포트(그 기업의 파일인지 확인)
	private final UploadRepository uploadRepository;
	private final MaterialAccessService materialAccess;

	/** 근거 입력 요청 값 */
	public record EvidenceCommand(String valueText, BigDecimal valueNum, String unit, Long uploadId) {
	}

	/** 못 채운 이유 요청 값 */
	public record ExplanationCommand(String kind, String reason, String plan, String estimateValue, String method,
			String assumption) {
	}

	/**
	 * 기업 입력 근거를 저장한다. 기업 담당자(자기 기업)와 관리자(org 로 고른 기업)만 할 수 있다.
	 * 첨부 파일 번호를 주지 않으면(null) 붙여 둔 파일을 뗀다. 새 근거는 검증 전(Potential)이고, 파일을 붙여도 올라가지 않는다. 이미 있는 근거의 신뢰도는 바꾸지 않는다.
	 *
	 * @param org  관리자가 고른 기업(기업 담당자는 쓰지 않고 자기 기업)
	 * @param site 사업장별 근거항목이면 그 사업장(꼭 필요), 아니면 비운다
	 */
	@Transactional
	public ItemInputView saveEvidence(Actor actor, long indicatorId, EvidenceCommand command, Long org, Long site) {
		// 1) 기업 담당자 · 관리자만 입력한다. 컨설턴트는 403
		if (actor.role() != MemberRole.CORP && actor.role() != MemberRole.ADMIN) {
			throw new CustomException(ErrorCode.FORBIDDEN, "기업 담당자만 근거를 입력할 수 있습니다.");
		}
		// 2) 어느 기업의 근거인지 정한다(기업 담당자는 자기 기업)
		long orgId = targetOrg(actor, org);
		// 3) 지금 쓰는 근거항목이어야 하고, 기업이 직접 채우는 근거항목이어야 한다
		IndicatorInputService.Definition definition = activeDefinition(indicatorId);
		if (!"corp".equals(definition.evidenceRule())) {
			throw new CustomException(ErrorCode.INVALID_REQUEST,
					"이 근거항목은 진단 · 지도 · 모니터링으로 채워집니다. 기업이 직접 입력하지 않습니다.");
		}
		// 4) 사업장별 근거항목이면 그 기업의 사업장이어야 한다
		Long siteId = checkSite(definition, orgId, site);
		// 5) 새로 붙일 파일은 그 기업이 올린 파일이어야 한다(다른 기업 파일 · 없는 번호는 400)
		if (command.uploadId() != null && !uploadRepository.belongsTo(command.uploadId(), orgId)) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "첨부한 파일을 찾을 수 없습니다. 파일을 다시 골라 주세요.");
		}
		if(command.uploadId()!=null) materialAccess.checkEvidenceLink(actor,command.uploadId(),siteId,indicatorId);
		// 6) 입력 방식에 맞게 검사한다. 파일 번호가 없으면 붙여 둔 파일을 뗀다(팀 계약: uploadId null = 첨부 해제)
		Long currentUpload = evidenceInputRepository.currentUploadId(orgId, siteId, indicatorId).orElse(null);
		CorpEvidence evidence = validated(() -> CorpEvidence.of(definition.inputType(), command.valueText(),
				command.valueNum(), command.unit(), command.uploadId(), command.uploadId() == null, currentUpload));
		// 7) 한 줄로 넣거나 바꾸고, 저장된 값을 다시 읽어 돌려준다
		evidenceInputRepository.upsertManual(orgId, siteId, indicatorId, evidence, MANUAL_LABEL);
		return view(actor, orgId, siteId, indicatorId);
	}

	/**
	 * 못 채운 이유(설명 완료)를 저장한다. 기업 담당자는 자기 기업, 컨설턴트 · 관리자는 org 로 고른 기업의 것을 적는다.
	 * 해당 없음은 사유, 측정 불가는 사유 · 개선 계획, 추정값은 추정값 · 산출 방법 · 가정이 꼭 있어야 하고, 빠지면 저장하지 않는다.
	 * 근거가 이미 있어도 지우지 않는다(근거가 비면 이 설명이 다시 쓰인다).
	 */
	@Transactional
	public ItemInputView saveExplanation(Actor actor, long indicatorId, ExplanationCommand command, Long org,
			Long site) {
		// 1) 어느 기업의 것인지 정한다(기업 담당자는 자기 기업, 직원은 org 필수)
		long orgId = targetOrg(actor, org);
		// 2) 지금 쓰는 근거항목이어야 한다
		IndicatorInputService.Definition definition = activeDefinition(indicatorId);
		// 3) 사업장별 근거항목이면 그 기업의 사업장이어야 한다
		Long siteId = checkSite(definition, orgId, site);
		// 4) 종류별 필수 칸을 검사한다(빠지면 400 이고 저장하지 않는다)
		Explanation explanation = validated(() -> Explanation.of(command.kind(), command.reason(), command.plan(),
				command.estimateValue(), command.method(), command.assumption()));
		// 5) 한 줄로 넣거나 바꾸고, 저장된 값을 다시 읽어 돌려준다
		evidenceInputRepository.upsertExplanation(orgId, siteId, indicatorId, explanation, actor.memberId());
		return view(actor, orgId, siteId, indicatorId);
	}

	/** 다룰 기업 번호. 기업 담당자는 받은 org 를 쓰지 않고 자기 기업, 직원은 org 로 고른 기업(있는 기업)이다. */
	private long targetOrg(Actor actor, Long org) {
		// 1) 기업 담당자는 자기 기업. 소속 기업이 없으면 403
		if (actor.role() == MemberRole.CORP) {
			if (actor.orgId() == null) {
				throw new CustomException(ErrorCode.FORBIDDEN);
			}
			return actor.orgId();
		}
		// 2) 직원이 기업을 고르지 않았거나 없는 기업이면 400 (저장 대상이 없으므로 쓰지 않는다)
		if (org == null || organizationService.nameOf(org).isEmpty()) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
		}
		return org;
	}

	/** 지금 쓰는 근거항목의 입력 정의. 없거나 쓰지 않는 근거항목이면 404 */
	private IndicatorInputService.Definition activeDefinition(long indicatorId) {
		return indicatorInputService.activeDefinition(indicatorId)
				.orElseThrow(() -> new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
	}

	/** 사업장별 근거항목은 그 기업의 사업장이 꼭 있어야 하고, 다른 근거항목은 사업장을 받지 않는다. 기업 공통이면 null */
	private Long checkSite(IndicatorInputService.Definition definition, long orgId, Long site) {
		// 1) 사업장마다 받는 근거항목은 기업 입력 근거항목 중 사업장별로 표시된 것뿐이다
		boolean perSite = definition.siteScoped() && "corp".equals(definition.evidenceRule());
		if (!perSite) {
			// 1-1) 기업 공통 근거항목에 사업장을 주면 어디에 저장할지 모호하므로 400
			if (site != null) {
				throw new CustomException(ErrorCode.INVALID_REQUEST, "이 근거항목은 사업장 구분 없이 기업 공통으로 적습니다.");
			}
			return null;
		}
		// 2) 사업장별 근거항목인데 사업장이 없으면 400
		if (site == null) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "사업장별 근거항목입니다. 사업장을 골라 주세요.");
		}
		// 3) 그 기업의 사업장이 아니면(없는 · 지운 · 다른 기업 사업장) 404
		if (!siteAccess.belongsToOrg(site, orgId)) {
			throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		}
		return site;
	}

	/** 저장한 근거항목의 입력 상태를 다시 읽는다 */
	private ItemInputView view(Actor actor, long orgId, Long siteId, long indicatorId) {
		var manual=evidenceInputRepository.findManual(orgId,siteId,indicatorId).orElse(null);
		if(manual!=null && manual.uploadId()!=null && !materialAccess.canReadUpload(actor,manual.uploadId())) manual=null;
		return new ItemInputView(indicatorId, siteId,
				manual,
				evidenceInputRepository.findExplanation(orgId, siteId, indicatorId).orElse(null));
	}

	/** 입력 규칙 위반(도메인 예외)을 400 과 같은 안내 문구로 바꾼다 */
	private static <T> T validated(Supplier<T> rule) {
		try {
			return rule.get();
		} catch (InvalidEvidenceInputException e) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, e.getMessage());
		}
	}
}
