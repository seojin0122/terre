package kr.terre.domain.report.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.disclosure.application.FrameworkService.FrameworkInfo;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicator;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.Explanation;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.report.model.IndicatorFulfillment;
import kr.terre.domain.report.model.EvidenceQualification;
import kr.terre.domain.report.model.IndicatorFulfillment.SiteState;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.site.application.SiteAccess.SiteRef;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 보고서 화면(GET /report/items)이 쓰는 조회 창구. 공시 기준에 속한 지금 쓰는 지표(disclosure) · 근거와 설명 완료 사유(evidence) ·
 * 기업의 사업장 목록(site)을 모아, 근거항목마다 충족 · 설명 완료 · 미충족을 판정한다(IndicatorFulfillment). 판정 자체는 report 도메인의
 * 순수 규칙(IndicatorFulfillment)에 맡기고, 이 서비스는 그 규칙에 넘길 사실을 모으는 일만 한다.
 */
@Service
@RequiredArgsConstructor
public class ReportItemQueryService {
    private final kr.terre.domain.evidence.application.MaterialAccessService materialAccess;

	// 공시 기준에 속한 지금 쓰는 지표를 읽는 공시 도메인 공개 서비스
	private final IndicatorInputService indicatorInputService;
	// 근거 · 설명 완료를 읽는 근거 도메인 공개 서비스
	private final EvidenceReportQueryService evidenceReportQueryService;
	// 기업의 사업장 목록을 읽는 사업장 도메인 공개 서비스
	private final SiteAccess siteAccess;
	// 공시 기준이 기준표에 있는지 확인하는 공시 도메인 공개 서비스
	private final FrameworkService frameworkService;
	// 무료 플랜의 공개 이슈 선정은 진단 화면과 같은 정책을 쓴다.
	private final IssueAccessService issueAccessService;
	// 잠긴 이슈 이름은 사업장별 최신 진단의 결과에서만 찾는다.
	private final AssessmentService assessmentService;

	// 기업 공통 설명 완료 사유의 사업장 열쇠(evidence 도메인과 같은 관례 — site_id 대신 0L)
	private static final long ORG_SCOPE = 0L;

	/** 보고서 화면이 읽는 근거항목 한 줄. model(disclosure.IndicatorSummary · evidence.EvidenceReportRow)을 직접 내보내지 않는다. */
	public record Item(long indicatorId, String code, String name, String pillar, String evidenceClass, String guide,
			String disclosureCode, String disclosureName, String leapStage, String inputType, boolean siteScoped,
			Status status, EvidenceView evidence, ExplanationView explanation, List<SiteView> sites,
			String rule, String supplyChannel, String mvpScope) {
		public Item(long indicatorId, String code, String name, String pillar, String evidenceClass, String guide,
				String disclosureCode, String disclosureName, String leapStage, String inputType, boolean siteScoped,
				Status status, EvidenceView evidence, ExplanationView explanation, List<SiteView> sites) {
			this(indicatorId, code, name, pillar, evidenceClass, guide, disclosureCode, disclosureName, leapStage,
					inputType, siteScoped, status, evidence, explanation, sites, null, null, null);
		}
	}

	/** 사업장별 지표의 실제 근거·설명과 개별 판정. 기업 전체 상태를 합쳐도 원본 값을 잃지 않는다. */
	public record SiteView(long siteId, String siteName, Status status, EvidenceView evidence,
			ExplanationView explanation) {
	}

	/** 그 근거항목의 대표 근거(충족이면 그 근거, 아니면 null). 사업장 전체로 볼 때(사업장별 근거항목)는 대표를 하나로 고를 수 없어 항상 null. */
	public record EvidenceView(String valueText, BigDecimal valueNum, String unit, String sourceKind,
			String sourceLabel, String verification, Long uploadId, String fileName, OffsetDateTime updatedAt) {
	}

	/** 그 근거항목의 못 채운 이유(설명 완료일 때만, 아니면 null). kind 는 evidence 의 model enum 대신 이름(name())만 담는다. */
	public record ExplanationView(String kind, String reason, String plan, String estimateValue, String method,
			String assumption, OffsetDateTime updatedAt) {
	}

	/**
	 * 공시 기준 하나에 속한 근거항목 전체(대조표 순서)와 충족 판정.
	 *
	 * @param actor  요청한 사람. 기업 담당자는 org 와 상관없이 자기 기업, 컨설턴트 · 관리자는 org 로 고른 기업을 본다
	 * @param org    컨설턴트 · 관리자가 고를 기업(기업 담당자는 쓰지 않는다)
	 * @param site   사업장 하나로 좁혀 볼 때 그 사업장 번호. null 이면 기업 전체(사업장별 근거항목은 등록한 사업장을 모아 판정한다)
	 * @param status 그 상태만 거를 때. null 이면 전체
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public List<Item> items(Actor actor, String frameworkCode, Long org, Long site, Status status) {
		long orgId = targetOrg(actor, org);
		// 1) 기준표에 없는 공시 기준이면 404. 빈 목록(200 [])은 "있는 기준인데 근거항목이 아직 없다"는 뜻으로만 쓴다
		if (!frameworkService.exists(frameworkCode)) {
			throw new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND);
		}
		// 2) 다른 기업의 사업장이거나 없는 번호면 404(다른 기업 자료가 나가지 않게 한다)
		if (site != null && !siteAccess.belongsToOrg(site, orgId)) {
			throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		}
		// 3) 근거항목 전체를 판정하고 4) 상태 필터가 있으면 그 상태만 남긴다
		List<Item> items = itemsOf(actor, orgId, frameworkCode, site);
		return status == null ? items : items.stream().filter(item -> item.status() == status).toList();
	}

	/**
	 * 공시 기준 하나의 대응률(충족 ÷ 전체) · 근거 3분류 비율 · 마지막 근거 변경 시각(#84). items 와 같은 모집단(itemsOf)을
	 * 써서 목록 · 요약의 상태별 개수가 항상 같게 한다. 설명 완료는 분자(met)에서 빼고 분모(totalItems)에는 넣는다.
	 *
	 * @param actor 요청한 사람. 권한 규칙은 items 와 같다
	 * @param org   컨설턴트 · 관리자가 고를 기업(기업 담당자는 쓰지 않는다)
	 * @param site  사업장 하나로 좁혀 볼 때 그 사업장 번호. null 이면 기업 전체
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Summary summary(Actor actor, String frameworkCode, Long org, Long site) {
		// 1) 기업을 먼저 정하고(items 와 같은 순서 — 권한 거절이 기준표 확인보다 먼저 나가야 한다)
		long orgId = targetOrg(actor, org);
		// 2) 없는 공시 기준 코드면 이름 · 판을 채울 수 없으므로 404 로 거절한다.
		FrameworkInfo framework = frameworkService.find(frameworkCode)
				.orElseThrow(() -> new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND));
		// 3) 다른 기업의 사업장이거나 없는 번호면 404
		if (site != null && !siteAccess.belongsToOrg(site, orgId)) {
			throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		}
		// 4) items 와 같은 모집단으로 판정한다. updatedAt 도 이 판정 결과에서 계산해 목록과 어긋나지 않게 한다.
		List<Item> items = itemsOf(actor, orgId, frameworkCode, site);
		long total = items.size();
		long met = items.stream().filter(i -> i.status() == Status.FULFILLED).count();
		long explained = items.stream().filter(i -> i.status() == Status.EXPLAINED).count();
		long unmet = total - met - explained;
		// 근거항목이 0개면 대응률은 "0%"가 아니라 "데이터 없음"(null)이다.
		Double responseRate = total == 0 ? null : (double) met / total;
		// EvidenceClassDefault 가 이미 rule 별 기본값을 채워서 지금은 null 이 나올 수 없지만, 혹시 모를 값(3분류가
		// 아닌 값)까지 센 합이 totalItems 와 달라지지 않도록 3분류만 방어적으로 거른다.
		Map<String, Long> evidenceClassCounts = items.stream()
				.filter(i -> i.evidenceClass() != null)
				.collect(Collectors.groupingBy(Item::evidenceClass, Collectors.counting()));
		OffsetDateTime updatedAt = lastUpdatedAt(items);
		return new Summary(framework.code(), framework.name(), framework.version(), total, met, explained, unmet,
				responseRate, evidenceClassCounts, updatedAt);
	}

	/**
	 * 그 범위(사업장 하나 또는 기업 전체)의 목록에 실제로 보이는 근거 · 설명 사유 중 가장 최근에 바뀐 시각. 하나도 없으면 null.
	 * 판정이 끝난 items 에서 읽으므로 만료된 진단 근거(current=false), 충족 때문에 숨은 사유, 고르지 않은 사업장 · 지운 사업장의
	 * 줄, 지금 쓰지 않는 지표의 줄은 저절로 빠진다. 기업 전체 보기에서 대표 근거가 없는 항목(부분 충족)도 사업장 줄(sites[])의
	 * 근거 · 사유 시각은 남긴다.
	 */
	private static OffsetDateTime lastUpdatedAt(List<Item> items) {
		return items.stream()
				// 1) 항목마다 대표 근거 · 대표 사유와 사업장 줄의 근거 · 사유 시각을 모으고
				.flatMap(ReportItemQueryService::shownTimes)
				// 2) 비어 있는 칸은 빼고 가장 최근 시각을 고른다
				.filter(Objects::nonNull)
				.max(OffsetDateTime::compareTo)
				.orElse(null);
	}

	/** 항목 하나가 화면에 내보내는 근거 · 사유의 시각들(없는 칸은 null). */
	private static Stream<OffsetDateTime> shownTimes(Item item) {
		Stream<OffsetDateTime> own = Stream.of(timeOf(item.evidence()), timeOf(item.explanation()));
		Stream<OffsetDateTime> perSite = item.sites().stream()
				.flatMap(s -> Stream.of(timeOf(s.evidence()), timeOf(s.explanation())));
		return Stream.concat(own, perSite);
	}

	private static OffsetDateTime timeOf(EvidenceView evidence) {
		return evidence == null ? null : evidence.updatedAt();
	}

	private static OffsetDateTime timeOf(ExplanationView explanation) {
		return explanation == null ? null : explanation.updatedAt();
	}

	/**
	 * 공시 기준 하나의 대응 수준. met(충족) · explained(설명 완료) · unmet(미충족) 개수와 대응률(met/totalItems),
	 * 근거항목 정의의 3분류(evidenceClass)별 개수, 마지막 근거 변경 시각을 담는다.
	 */
	public record Summary(String frameworkCode, String frameworkName, String frameworkVersion, long totalItems,
			long met, long explained, long unmet, Double responseRate, Map<String, Long> evidenceClassCounts,
			OffsetDateTime updatedAt) {
	}

	private List<Item> itemsOf(Actor actor, long orgId, String frameworkCode, Long siteId) {
		List<Item> items = composeItems(actor, orgId, frameworkCode, siteId);
		// 실제 조회 범위에 포함된 비공개 근거는 거절하되 다른 사업장·과거 근거로 정상 조회를 막지 않는다.
		boolean privateEvidence = items.stream().anyMatch(item -> item.sites().isEmpty()
				? !canReadEvidence(actor, orgId, null, item.indicatorId(), item.evidence())
				: item.sites().stream().anyMatch(site ->
						!canReadEvidence(actor, orgId, site.siteId(), item.indicatorId(), site.evidence())));
		if (privateEvidence) throw new CustomException(ErrorCode.REPORT_PRIVATE_EVIDENCE);
		return items;
	}

	private boolean canReadEvidence(Actor actor, long orgId, Long siteId, long indicatorId, EvidenceView evidence) {
		return evidence == null || evidence.uploadId() == null
				|| materialAccess.canReadReportEvidence(actor, orgId, siteId, indicatorId, evidence.uploadId(), evidence.updatedAt());
	}

	public record AnalysisTarget(long id, String code, String name, String disclosureName, String inputType, boolean siteScoped) {}

	/** 문서 권한을 먼저 확인한 분석 서비스에 해당 사업장의 미충족 지표 정의만 넘긴다. */
	@Transactional(readOnly = true)
	public List<AnalysisTarget> openSiteInputTargets(Actor actor, long orgId, String frameworkCode, long siteId) {
		return openInputTargets(actor, orgId, frameworkCode, siteId).stream()
				.filter(AnalysisTarget::siteScoped).toList();
	}

	/**
	 * 문서 권한을 확인한 분석 서비스에 미충족 기업 입력 항목의 정의만 넘긴다.
	 * 분석은 기업 공통 항목도 포함하지만, 근거 원문 조회나 컨설턴트 승인 권한을 넓히지는 않는다.
	 */
	@Transactional(readOnly = true)
	public List<AnalysisTarget> openInputTargets(Actor actor, long orgId, String frameworkCode, long siteId) {
		if (!frameworkService.exists(frameworkCode)) throw new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND);
		if (!siteAccess.belongsToOrg(siteId, orgId)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
		return composeItems(actor, orgId, frameworkCode, siteId).stream()
				.filter(item -> "corp".equals(item.rule()) && item.status() == Status.OPEN)
				.map(item -> new AnalysisTarget(item.indicatorId(), item.code(), item.name(), item.disclosureName(), item.inputType(), item.siteScoped()))
				.toList();
	}

	private List<Item> composeItems(Actor actor, long orgId, String frameworkCode, Long siteId) {
		List<SiteRef> sites = siteAccess.sitesOf(orgId);
		List<EvidenceItem> evidence = evidenceReportQueryService.evidenceOf(orgId, frameworkCode);
		List<ActiveIndicator> activeIndicators = indicatorInputService.listActive(frameworkCode);
		Map<Long, List<EvidenceItem>> byIndicator = maskLockedIssueNames(actor, sites, evidence)
				.stream().collect(Collectors.groupingBy(EvidenceItem::indicatorId));
		Map<Long, Map<Long, Explanation>> explanations = evidenceReportQueryService.explanationsOf(orgId,
				frameworkCode);

		return activeIndicators.stream()
				.map(indicator -> toItem(indicator, byIndicator.getOrDefault(indicator.id(), List.of()),
						explanations.getOrDefault(indicator.id(), Map.of()), sites, siteId))
				.toList();
	}

	private List<EvidenceItem> maskLockedIssueNames(Actor actor, List<SiteRef> sites, List<EvidenceItem> evidence) {
		// 직원·유료 기업·전체 무료는 원문을 볼 수 있다. 자동 근거가 없으면 진단을 추가 조회하지 않는다.
		if (actor.role() != MemberRole.CORP || evidence.stream().noneMatch(e -> "assessment".equals(e.originKey()))) {
			return evidence;
		}
		if (!issueAccessService.context(actor).limited()) {
			return evidence;
		}
		Map<Long, List<String>> hiddenBySite = new HashMap<>();
		for (SiteRef site : sites) {
			assessmentService.latest(actor, site.id()).ifPresent(view -> {
				List<IssueWithName> issues = issueRows(view);
				List<IssueAccessService.Issue> accessRows = issues.stream()
						.map(i -> new IssueAccessService.Issue(i.code(), i.rank(), i.group())).toList();
				Set<String> opened = new HashSet<>(issueAccessService.select(actor, accessRows).openIssueIds());
				List<String> hidden = issues.stream().filter(i -> !opened.contains(i.code()))
						.map(IssueWithName::name).filter(n -> n != null && !n.isBlank())
						.sorted(Comparator.comparingInt(String::length).reversed()).toList();
				hiddenBySite.put(site.id(), hidden);
			});
		}
		return evidence.stream().map(e -> {
			List<String> hidden = "assessment".equals(e.originKey()) ? hiddenBySite.get(e.siteId()) : null;
			if (hidden == null || hidden.isEmpty()) {
				return e;
			}
			// 저장된 진단·근거 원문은 그대로 두고, 이번 응답의 문장과 출처 표시에만 가림을 적용한다.
			return new EvidenceItem(e.indicatorId(), e.siteId(), e.sourceKind(), hideNames(e.sourceLabel(), hidden),
					e.evidenceClass(), e.verification(), hideNames(e.valueText(), hidden), e.valueNum(), e.unit(),
					e.uploadId(), e.fileName(), e.current(), e.updatedAt(), e.originKey());
		}).toList();
	}

	private record IssueWithName(String code, String name, String group, int rank) {
	}

	private static List<IssueWithName> issueRows(AssessmentView view) {
		Object raw = view.resultSnapshot().get("issues");
		if (!(raw instanceof List<?> rows)) {
			return List.of();
		}
		List<IssueWithName> result = new ArrayList<>();
		for (int index = 0; index < rows.size(); index++) {
			if (rows.get(index) instanceof Map<?, ?> row) {
				result.add(new IssueWithName(string(row.get("code")), string(row.get("name")),
						string(row.get("group")), index + 1));
			}
		}
		return result;
	}

	private static String string(Object value) {
		return value == null ? null : value.toString();
	}

	private static String hideNames(String value, List<String> hidden) {
		if (value == null) {
			return null;
		}
		String masked = value;
		for (String name : hidden) {
			masked = masked.replace(name, "비공개 이슈");
		}
		return masked;
	}

	private static Item toItem(ActiveIndicator indicator, List<EvidenceItem> rows, Map<Long, Explanation> ex,
			List<SiteRef> sites, Long siteId) {
		// 1) 근거(충족)의 범위: 지도·진단·사업장 자동 근거는 사업장마다 만들어지므로 항상 사업장별로 본다.
		//    siteScoped 는 기업 직접 입력의 범위라 자동 규칙에는 쓰지 않는다
		boolean perSiteEvidence = switch (indicator.evidenceRule()) {
			case "map", "diag", "site" -> true;
			default -> indicator.siteScoped();
		};
		if (!perSiteEvidence) {
			return commonItem(indicator, rows, ex);
		}
		// 2) 못 채운 이유의 범위: 쓰기 계약(EvidenceInputService.checkSite)과 같이 사업장별로 표시된 기업 입력(corp)만
		//    사업장마다 적고, 그 밖(자동 근거 포함)은 기업 공통(site_id=NULL) 하나만 적는다
		boolean perSiteReason = "corp".equals(indicator.evidenceRule()) && indicator.siteScoped();
		return perSiteReason ? siteScopedItem(indicator, rows, ex, sites, siteId)
				: siteEvidenceCommonReasonItem(indicator, rows, ex.get(ORG_SCOPE), sites, siteId);
	}

	/** 기업 공통 근거항목은 singleScope 로 판정한다. 사업장 필터는 보지 않는다(기업 전체에 하나뿐). */
	private static Item commonItem(ActiveIndicator indicator, List<EvidenceItem> rows, Map<Long, Explanation> ex) {
		EvidenceItem qualifying = rows.stream().filter(r -> r.siteId() == null && qualifies(indicator, r))
				.findFirst().orElse(null);
		Explanation explanation = ex.get(ORG_SCOPE);
		Status status = IndicatorFulfillment.singleScope(qualifying != null, explanation != null);
		return build(indicator, status, qualifying, status == Status.EXPLAINED ? explanation : null, List.of());
	}

	/** 사업장별 기업 입력 근거항목(근거와 못 채운 이유를 사업장마다 적는다): site 로 좁히면 그 사업장만(singleScope), 아니면 등록한 사업장 전부를 모아(acrossSites) 판정한다. */
	private static Item siteScopedItem(ActiveIndicator indicator, List<EvidenceItem> rows, Map<Long, Explanation> ex,
			List<SiteRef> sites, Long siteId) {
		if (siteId != null) {
			EvidenceItem qualifying = rows.stream().filter(r -> siteId.equals(r.siteId()) && qualifies(indicator, r))
					.findFirst().orElse(null);
			Explanation explanation = ex.get(siteId);
			Status status = IndicatorFulfillment.singleScope(qualifying != null, explanation != null);
			String siteName = sites.stream().filter(s -> s.id() == siteId).map(SiteRef::name).findFirst().orElse(null);
			SiteView selected = new SiteView(siteId, siteName, status, evidenceViewOf(qualifying),
					explanationViewOf(status == Status.EXPLAINED ? explanation : null));
			return build(indicator, status, qualifying, status == Status.EXPLAINED ? explanation : null,
					List.of(selected));
		}
		List<SiteView> siteViews = sites.stream().map(s -> {
			EvidenceItem qualifying = rows.stream().filter(r -> r.siteId() != null && r.siteId() == s.id()
					&& qualifies(indicator, r)).findFirst().orElse(null);
			Explanation explanation = ex.get(s.id());
			Status state = IndicatorFulfillment.singleScope(qualifying != null, explanation != null);
			return new SiteView(s.id(), s.name(), state, evidenceViewOf(qualifying),
					explanationViewOf(state == Status.EXPLAINED ? explanation : null));
		}).toList();
		List<SiteState> states = siteViews.stream()
				.map(s -> new SiteState(s.siteId(), s.status() == Status.FULFILLED, s.status() == Status.EXPLAINED))
				.toList();
		Status status = IndicatorFulfillment.acrossSites(states);
		// 기업 전체에는 임의 사업장의 근거를 대표라고 내세우지 않고, 각 사업장의 근거·설명을 함께 내보낸다.
		return build(indicator, status, null, null, siteViews);
	}

	/**
	 * 근거는 사업장별, 못 채운 이유는 기업 공통 하나인 근거항목(지도 · 진단 · 사업장 자동 근거). 충족은 고른 사업장 또는 등록한
	 * 사업장 전부의 현재 근거로 보고, 충족하지 못한 범위에는 기업 공통 사유를 설명으로 쓴다(사업장 키의 사유는 저장될 수 없다).
	 */
	private static Item siteEvidenceCommonReasonItem(ActiveIndicator indicator, List<EvidenceItem> rows,
			Explanation common, List<SiteRef> sites, Long siteId) {
		boolean explained = common != null;
		// 1) 사업장 하나로 좁히면 그 사업장의 근거로만 충족을 보고, 못 채웠으면 공통 사유로 설명 완료다
		if (siteId != null) {
			EvidenceItem qualifying = qualifyingAt(indicator, rows, siteId);
			Status status = IndicatorFulfillment.singleScope(qualifying != null, explained);
			Explanation shown = status == Status.EXPLAINED ? common : null;
			String siteName = sites.stream().filter(s -> s.id() == siteId).map(SiteRef::name).findFirst().orElse(null);
			SiteView selected = new SiteView(siteId, siteName, status, evidenceViewOf(qualifying),
					explanationViewOf(shown));
			return build(indicator, status, qualifying, shown, List.of(selected));
		}
		// 2) 기업 전체면 등록한 사업장마다 판정하고(못 채운 사업장은 공통 사유로 설명 완료), 각 사업장의 근거를 보존한다
		List<SiteView> siteViews = sites.stream().map(s -> {
			EvidenceItem qualifying = qualifyingAt(indicator, rows, s.id());
			Status state = IndicatorFulfillment.singleScope(qualifying != null, explained);
			return new SiteView(s.id(), s.name(), state, evidenceViewOf(qualifying),
					explanationViewOf(state == Status.EXPLAINED ? common : null));
		}).toList();
		// 3) 모든 사업장이 충족해야 충족, 아니면 공통 사유 유무로 설명 완료 · 미충족(사업장 0개여도 사유가 있으면 설명 완료)
		Status status = IndicatorFulfillment.acrossSitesWithCommonReason(
				siteViews.stream().map(v -> v.status() == Status.FULFILLED).toList(), explained);
		// 4) 대표 근거는 고르지 않고, 설명 완료면 공통 사유를 대표 설명으로 내보낸다
		return build(indicator, status, null, status == Status.EXPLAINED ? common : null, siteViews);
	}

	/** 그 사업장의 충족하는 현재 근거 한 줄(없으면 null) */
	private static EvidenceItem qualifyingAt(ActiveIndicator indicator, List<EvidenceItem> rows, long siteId) {
		return rows.stream().filter(r -> r.siteId() != null && r.siteId() == siteId && qualifies(indicator, r))
				.findFirst().orElse(null);
	}

	private static boolean qualifies(ActiveIndicator indicator, EvidenceItem row) {
		// 저장 당시의 class 대신 현재 지표의 방법·입력 유형과 근거의 실제 출처/내용으로 판단한다.
		return EvidenceQualification.qualifies(indicator.evidenceRule(), indicator.inputType(), row.originKey(),
				row.current(), row.valueText(), row.valueNum(), row.uploadId());
	}

	private static Item build(ActiveIndicator indicator, Status status, EvidenceItem evidence, Explanation explanation,
			List<SiteView> sites) {
		return new Item(indicator.id(), indicator.code(), indicator.name(), indicator.pillar(),
				indicator.evidenceClass(), indicator.guide(), indicator.disclosureCode(), indicator.disclosureName(),
				indicator.leapStage(), indicator.inputType(), indicator.siteScoped(), status, evidenceViewOf(evidence),
				explanationViewOf(explanation), sites, indicator.evidenceRule(), indicator.supplyChannel(),
				indicator.mvpScope());
	}

	private static EvidenceView evidenceViewOf(EvidenceItem e) {
		if (e == null) {
			return null;
		}
		return new EvidenceView(e.valueText(), e.valueNum(), e.unit(), e.sourceKind(), e.sourceLabel(),
				"VERIFIED".equals(e.verification()) ? "VERIFIED" : "POTENTIAL", e.uploadId(), e.fileName(),
				e.updatedAt());
	}

	private static ExplanationView explanationViewOf(Explanation x) {
		if (x == null) {
			return null;
		}
		boolean estimate = "ESTIMATE".equals(x.kind());
		return new ExplanationView(x.kind(), estimate ? null : x.reason(), x.plan(), x.estimateValue(), x.method(),
				x.assumption(), x.updatedAt());
	}

	/** 볼 기업 번호. 기업 담당자는 받은 org 를 쓰지 않고 늘 자기 기업, 직원(컨설턴트 · 관리자)은 org 로 고른 기업이다. */
	private static long targetOrg(Actor actor, Long org) {
		if (actor.role() == MemberRole.CORP) {
			if (actor.orgId() == null) {
				throw new CustomException(ErrorCode.FORBIDDEN);
			}
			return actor.orgId();
		}
		if (org == null) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
		}
		return org;
	}
}
