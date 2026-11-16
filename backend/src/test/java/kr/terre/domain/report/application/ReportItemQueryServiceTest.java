package kr.terre.domain.report.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.disclosure.application.IndicatorInputService.ActiveIndicator;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.Explanation;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.report.application.ReportItemQueryService.Item;
import kr.terre.domain.report.presentation.ReportItemResponse;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.site.application.SiteAccess.SiteRef;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** report 도메인의 조회 창구가 다른 도메인의 공개 값들을 모아 근거항목마다 충족 · 설명 완료 · 미충족을 판정하는지 확인한다. */
@ExtendWith(MockitoExtension.class)
class ReportItemQueryServiceTest {
    @Mock kr.terre.domain.evidence.application.MaterialAccessService materialAccess;

	@Mock IndicatorInputService indicatorInputService;
	@Mock EvidenceReportQueryService evidenceReportQueryService;
	@Mock SiteAccess siteAccess;
	@Mock FrameworkService frameworkService;
	@Mock IssueAccessService issueAccessService;
	@Mock AssessmentService assessmentService;
	@InjectMocks ReportItemQueryService service;

	@BeforeEach
	void 시험에_쓰는_공시_기준은_있다() {
        lenient().when(materialAccess.canReadReportEvidence(any(), anyLong(), nullable(Long.class), anyLong(), anyLong(), any()))
                .thenReturn(true);
		// 대부분의 시험은 있는 기준(TNFD)을 조회한다. 없는 기준을 보는 시험만 따로 false 로 바꾼다(그 시험에 쓰지 않을 수도 있어 lenient)
		lenient().when(frameworkService.exists("TNFD")).thenReturn(true);
		lenient().when(frameworkService.find("TNFD"))
				.thenReturn(Optional.of(new FrameworkService.FrameworkInfo("TNFD", "TNFD 권고 공시", "2023")));
		lenient().when(issueAccessService.context(CORP))
				.thenReturn(new IssueAccessService.Context(false, "PRO", false, "AVAILABLE", List.of(), 0));
	}

	private static final OffsetDateTime NOW = OffsetDateTime.now();
	private static final Actor CORP = new Actor(1L, MemberRole.CORP, 3L);

	// 기업 공통 근거항목(사업장 구분 없음)
	private static final ActiveIndicator COMMON = new ActiveIndicator(1L, "TNFD", "GOV-1", "이사회 감독", "거버넌스", "corp",
			"CORP_INPUT", "이사회 감독 절차", "GOV-1", "이사회 감독", null, "text", false);
	// 사업장별 근거항목
	private static final ActiveIndicator SITE_SCOPED = new ActiveIndicator(2L, "TNFD", "STR-1", "전략 통합", "전략", "corp",
			"CORP_INPUT", "전략 통합 방식", "STR-1", "전략 통합", "A", "text", true);
	private static final ActiveIndicator DIAG = new ActiveIndicator(3L, "TNFD", "DIAG-1", "진단 결과", "전략", "diag",
			"SECURED", "사업장 진단", "DIAG-1", "진단 결과", null, "auto", false);
	private static final ActiveIndicator FILE = new ActiveIndicator(4L, "TNFD", "FILE-1", "근거 파일", "거버넌스", "corp",
			"CORP_INPUT", "근거 파일", "FILE-1", "근거 파일", null, "file", false);
	// 지도 · 사업장 정보로 채우는 자동 근거항목(진단 DIAG 와 함께 자동 3규칙)
	private static final ActiveIndicator MAP = new ActiveIndicator(5L, "TNFD", "MAP-1", "위치 분석", "전략", "map",
			"SECURED", "위치 분석", "MAP-1", "위치 분석", null, "auto", false);
	private static final ActiveIndicator SITE_AUTO = new ActiveIndicator(6L, "TNFD", "SITE-1", "사업장 정보", "전략", "site",
			"SECURED", "사업장 정보", "SITE-1", "사업장 정보", null, "auto", false);

	@Test
	void 문서분석은_기업공통과_사업장별_미충족_기업입력의_정의만_반환한다() {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON, SITE_SCOPED, DIAG, FILE));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD"))
				.thenReturn(Map.of(4L, Map.of(0L, new Explanation("NOT_MATERIAL", "설명 완료", null, null, null, null, NOW))));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장")));
		when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);

		var targets = service.openInputTargets(consultant, 3L, "TNFD", 10L);

		assertThat(targets).extracting(ReportItemQueryService.AnalysisTarget::id).containsExactly(1L, 2L);
		assertThat(targets).extracting(ReportItemQueryService.AnalysisTarget::siteScoped).containsExactly(false, true);
		// 기존 사업장별 조회 계약과 비공개 근거 원문 접근 범위는 그대로 둔다.
		assertThat(service.openSiteInputTargets(consultant, 3L, "TNFD", 10L))
				.extracting(ReportItemQueryService.AnalysisTarget::id).containsExactly(2L);
		verifyNoInteractions(materialAccess);
	}

	@Test
	void 분석_정의_조회도_선택_기업의_사업장인지_먼저_검사한다() {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(false);

		assertThatThrownBy(() -> service.openInputTargets(consultant, 3L, "TNFD", 20L))
				.isInstanceOfSatisfying(CustomException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
		verifyNoInteractions(indicatorInputService, evidenceReportQueryService);
	}

	@Test
	void 다른_사업장의_비공개_첨부는_선택한_사업장의_정상_근거_조회와_대응률을_막지_않는다() {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		var privateA = new EvidenceItem(2L, 10L, "MANUAL", "기업 입력", "CORP_INPUT", "PREDICTED",
				"비공개 조사", null, null, 71L, "사후조사.pdf", true, NOW, "manual");
		var legacyB = new EvidenceItem(2L, 20L, "MANUAL", "기업 입력", "CORP_INPUT", "VERIFIED",
				"기존 일반 근거", null, null, 72L, "기존.pdf", true, NOW, "manual");
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(privateA, legacyB));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);
		lenient().when(materialAccess.canReadReportEvidence(eq(consultant), anyLong(), nullable(Long.class), anyLong(), eq(71L), any())).thenReturn(false);

		var result = service.items(consultant, "TNFD", 3L, 20L, null);
		assertThat(result).singleElement().satisfies(item -> {
			assertThat(item.status()).isEqualTo(Status.FULFILLED);
			assertThat(item.evidence().uploadId()).isEqualTo(72L);
			assertThat(item.sites()).extracting(ReportItemQueryService.SiteView::siteId).containsExactly(20L);
		});
		assertThat(service.summary(consultant, "TNFD", 3L, 20L).met()).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void 실제_비공개_근거가_포함되는_기업전체와_사업장_조회는_403을_유지한다(boolean wholeOrg) {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		var privateA = new EvidenceItem(2L, 10L, "MANUAL", "기업 입력", "CORP_INPUT", "PREDICTED",
				"비공개 조사", null, null, 71L, "사후조사.pdf", true, NOW, "manual");
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(privateA));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장")));
		if (!wholeOrg) when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);
		when(materialAccess.canReadReportEvidence(eq(consultant), anyLong(), nullable(Long.class), anyLong(), eq(71L), any())).thenReturn(false);
		Long selected = wholeOrg ? null : 10L;

		assertThatThrownBy(() -> service.items(consultant, "TNFD", 3L, selected, null))
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.REPORT_PRIVATE_EVIDENCE);
		assertThatThrownBy(() -> service.summary(consultant, "TNFD", 3L, selected))
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.REPORT_PRIVATE_EVIDENCE);
	}

	@Test
	void 사업장을_선택해도_기업공통_비공개_첨부는_함께_보이므로_403이다() {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		var privateCommon = new EvidenceItem(1L, null, "MANUAL", "기업 입력", "CORP_INPUT", "PREDICTED",
				"과거 비공개 연결", null, null, 71L, "사후조사.pdf", true, NOW, "manual");
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(privateCommon));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(20L, "B공장")));
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);
		when(materialAccess.canReadReportEvidence(eq(consultant), anyLong(), nullable(Long.class), anyLong(), eq(71L), any())).thenReturn(false);

		assertThatThrownBy(() -> service.items(consultant, "TNFD", 3L, 20L, null))
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.REPORT_PRIVATE_EVIDENCE);
	}

	@Test
	void 삭제된_사업장의_비공개_과거근거는_현재_사업장의_기업전체_판정을_막지_않는다() {
		var consultant = new Actor(9L, MemberRole.CONSULTANT, null);
		var deletedA = new EvidenceItem(2L, 10L, "MANUAL", "기업 입력", "CORP_INPUT", "PREDICTED",
				"삭제 사업장의 비공개 조사", null, null, 71L, "사후조사.pdf", true, NOW, "manual");
		var legacyB = new EvidenceItem(2L, 20L, "MANUAL", "기업 입력", "CORP_INPUT", "VERIFIED",
				"기존 일반 근거", null, null, 72L, "기존.pdf", true, NOW, "manual");
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(deletedA, legacyB));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(20L, "B공장")));
		lenient().when(materialAccess.canReadReportEvidence(eq(consultant), anyLong(), nullable(Long.class), anyLong(), eq(71L), any())).thenReturn(false);

		assertThat(service.items(consultant, "TNFD", 3L, null, null)).singleElement()
				.satisfies(item -> assertThat(item.sites()).extracting(ReportItemQueryService.SiteView::siteId).containsExactly(20L));
		assertThat(service.summary(consultant, "TNFD", 3L, null).met()).isEqualTo(1L);
	}

	@Test
	void 기업_담당자는_org_파라미터와_무관하게_자기_기업_것만_본다() {
		// 준비(Given): 3번 기업에 공통 근거항목 한 건, 근거 · 설명 없음
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		// 실행(When): org=9 를 줘도 기업 담당자는 자기 기업(3번)을 본다
		List<Item> result = service.items(CORP, "TNFD", 9L, null, null);

		// 검증(Then): 3번 기업 조회만 일어나고, 미충족 항목 하나가 나온다
		assertThat(result).hasSize(1);
		assertThat(result.get(0).status()).isEqualTo(Status.OPEN);
	}

	@Test
	void 소속_기업이_없는_기업_담당자는_403이다() {
		Actor noOrg = new Actor(1L, MemberRole.CORP, null);

		assertThatThrownBy(() -> service.items(noOrg, "TNFD", null, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN);
	}

	@Test
	void 직원이_기업을_고르지_않으면_400이다() {
		Actor consultant = new Actor(1L, MemberRole.CONSULTANT, null);

		assertThatThrownBy(() -> service.items(consultant, "TNFD", null, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("기업을 먼저 골라 주세요.");
	}

	@Test
	void 다른_기업_사업장으로_좁히면_404다() {
		when(siteAccess.belongsToOrg(99L, 3L)).thenReturn(false);

		assertThatThrownBy(() -> service.items(CORP, "TNFD", null, 99L, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SITE_NOT_FOUND);
	}

	@Test
	void 없는_공시_기준이면_404이고_근거를_읽지_않는다() {
		// 준비(Given): 기준표에 없는 코드
		when(frameworkService.exists("UNKNOWN114")).thenReturn(false);

		// 실행(When)+검증(Then): 빈 목록(200 [])이 아니라 404 FRAMEWORK_NOT_FOUND 다
		assertThatThrownBy(() -> service.items(CORP, "UNKNOWN114", null, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FRAMEWORK_NOT_FOUND);
		verifyNoInteractions(evidenceReportQueryService);
	}

	@Test
	void 있는_공시_기준에_근거항목이_하나도_없으면_빈_목록이다() {
		// 준비(Given): 있는 기준(TNFD)인데 지금 쓰는 근거항목이 없다
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		// 실행(When)+검증(Then): 404 가 아니라 빈 목록(200 [])이다
		assertThat(service.items(CORP, "TNFD", null, null, null)).isEmpty();
	}

	@Test
	void 공통_근거항목은_충족하는_근거가_있으면_충족이고_그_근거를_담는다() {
		EvidenceItem qualifying = new EvidenceItem(1L, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "정책 있음", null,
				null, 7L, "정책.pdf", true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(qualifying));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		assertThat(item.evidence().valueText()).isEqualTo("정책 있음");
		assertThat(item.evidence().verification()).isEqualTo("VERIFIED");
		assertThat(item.evidence().uploadId()).isEqualTo(7L);
		assertThat(item.explanation()).isNull();
	}

	@Test
	void 공통_근거항목은_충족하지_않고_설명이_있으면_설명완료이고_설명을_담는다() {
		Explanation explanation = new Explanation("NOT_MATERIAL", "해당 없음", null, null, null, null, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(1L, Map.of(0L, explanation)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.EXPLAINED);
		assertThat(item.evidence()).isNull();
		assertThat(item.explanation().kind()).isEqualTo("NOT_MATERIAL");
		assertThat(item.explanation().reason()).isEqualTo("해당 없음");
	}

	@ParameterizedTest
	@ValueSource(booleans={false,true})
	void 최신_PDF_범위_승인으로_대표_숫자를_만들거나_기존_기업_입력을_덮지_않는다(boolean hasManual) {
		var numeric=new ActiveIndicator(7,"TNFD","BOD","BOD 농도",null,"corp","CORP_INPUT","조사 실측값",
				"BOD","BOD 농도",null,"number",false);
		var approvedRange=new EvidenceItem(7,null,"MANUAL","PDF 원문 검토","SECURED","VERIFIED",
				"BOD 1.2 ~ 4.5 mg/L (2025년, PDF 1쪽)",null,null,9L,"조사.pdf",true,NOW,"pdf-range:7:0");
		var manual=new EvidenceItem(7,null,"MANUAL","기업 입력","SECURED","PREDICTED","0 mg/L",
				BigDecimal.ZERO,"mg/L",8L,"기존.pdf",true,NOW.minusDays(1),"manual");
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(numeric));
		when(evidenceReportQueryService.evidenceOf(3,"TNFD"))
				.thenReturn(hasManual?List.of(approvedRange,manual):List.of(approvedRange));
		when(evidenceReportQueryService.explanationsOf(3,"TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3)).thenReturn(List.of());

		var item=service.items(CORP,"TNFD",null,null,null).get(0);
		assertThat(item.status()).isEqualTo(hasManual?Status.FULFILLED:Status.OPEN);
		if(hasManual) {
			assertThat(item.evidence().valueNum()).isEqualByComparingTo(BigDecimal.ZERO);
			assertThat(item.evidence().valueText()).isEqualTo("0 mg/L");
			assertThat(item.evidence().unit()).isEqualTo("mg/L");
			assertThat(item.evidence().verification()).isEqualTo("POTENTIAL");
			assertThat(item.evidence().uploadId()).isEqualTo(8L);
		} else assertThat(item.evidence()).isNull();
	}

	@Test
	void 공통_근거항목은_근거도_설명도_없으면_미충족이고_둘다_비운다() {
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.OPEN);
		assertThat(item.evidence()).isNull();
		assertThat(item.explanation()).isNull();
	}

	@Test
	void 사업장별_근거항목을_사업장으로_좁히면_그_사업장_근거만_본다() {
		EvidenceItem siteA = new EvidenceItem(2L, 10L, "MANUAL", "A공장", "SECURED", "PREDICTED", "값", null, null,
				null, null, true, true, NOW);
		EvidenceItem siteB = new EvidenceItem(2L, 20L, "MANUAL", "B공장", "CORP_INPUT", "PREDICTED", null, null, null,
				null, null, true, false, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(siteA, siteB));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);

		List<Item> result = service.items(CORP, "TNFD", null, 10L, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		assertThat(item.evidence().sourceLabel()).isEqualTo("A공장");
		assertThat(item.evidence().verification()).isEqualTo("POTENTIAL");
	}

	@Test
	void 사업장별_근거항목을_충족하지_못한_사업장으로_좁히고_그_사업장_설명이_있으면_설명완료다() {
		Explanation explanation = new Explanation("NOT_MEASURABLE", "측정 불가", "다음에 측정", null, null, null, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(2L, Map.of(20L, explanation)));
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);

		List<Item> result = service.items(CORP, "TNFD", null, 20L, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.EXPLAINED);
		assertThat(item.explanation().plan()).isEqualTo("다음에 측정");
	}

	@Test
	void 사업장별_근거항목을_기업_전체로_보면_등록한_사업장이_모두_충족해야_충족이고_근거는_비운다() {
		EvidenceItem siteA = new EvidenceItem(2L, 10L, "MANUAL", "A공장", "SECURED", "VERIFIED", "값", null, null, null,
				null, true, true, NOW);
		EvidenceItem siteB = new EvidenceItem(2L, 20L, "MANUAL", "B공장", "SECURED", "VERIFIED", "값", null, null, null,
				null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(siteA, siteB));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		// 기업 전체 보기에서는 사업장 여러 곳 중 대표를 고를 수 없어 근거 · 설명을 모두 비운다
		assertThat(item.evidence()).isNull();
		assertThat(item.explanation()).isNull();
	}

	@Test
	void 사업장별_근거항목을_기업_전체로_보면_미충족_사업장이_모두_설명했을때만_설명완료다() {
		Explanation explanation = new Explanation("NOT_MATERIAL", "해당 없음", null, null, null, null, NOW);
		EvidenceItem siteA = new EvidenceItem(2L, 10L, "MANUAL", "A공장", "SECURED", "VERIFIED", "값", null, null, null,
				null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(siteA));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(2L, Map.of(20L, explanation)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		Item item = result.get(0);
		assertThat(item.status()).isEqualTo(Status.EXPLAINED);
		assertThat(item.sites()).extracting(ReportItemQueryService.SiteView::status)
				.containsExactly(Status.FULFILLED, Status.EXPLAINED);
		assertThat(item.sites().get(0).evidence().valueText()).isEqualTo("값");
		assertThat(item.sites().get(1).explanation().reason()).isEqualTo("해당 없음");
	}

	@Test
	void 사업장별_근거항목인데_등록한_사업장이_없으면_기업_전체로_볼때_미충족이다() {
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		assertThat(result.get(0).status()).isEqualTo(Status.OPEN);
	}

	@Test
	void 상태_필터를_주면_그_상태인_항목만_남는다() {
		EvidenceItem qualifying = new EvidenceItem(1L, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "정책 있음", null,
				null, null, null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON, SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(qualifying));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		// COMMON 은 충족(FULFILLED), SITE_SCOPED 는 등록 사업장 없어 미충족(OPEN)
		List<Item> fulfilledOnly = service.items(CORP, "TNFD", null, null, Status.FULFILLED);
		List<Item> openOnly = service.items(CORP, "TNFD", null, null, Status.OPEN);

		assertThat(fulfilledOnly).extracting(Item::indicatorId).containsExactly(1L);
		assertThat(openOnly).extracting(Item::indicatorId).containsExactly(2L);
	}

	@Test
	void 사업장별_자동_지표는_siteScoped가_false여도_다른_사업장_진단을_빌리지_않는다() {
		// 준비: 지표 정의의 siteScoped는 기업 직접 입력 범위이고, A만 진단했다.
		EvidenceItem siteA = new EvidenceItem(3L, 10L, "DIAG", "A공장", "SECURED", "PREDICTED",
				"진단 결과", null, null, null, null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(DIAG));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(siteA));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);

		// 기업 전체와 B 사업장 모두 A의 근거로 충족하면 안 된다.
		assertThat(service.items(CORP, "TNFD", null, null, null).get(0).status()).isEqualTo(Status.OPEN);
		assertThat(service.items(CORP, "TNFD", null, 20L, null).get(0).status()).isEqualTo(Status.OPEN);
	}

	@Test
	void 지표가_파일_입력으로_바뀌면_과거_글_근거만으로는_충족하지_않는다() {
		// 준비: 과거 text 입력으로 SECURED가 된 행이지만 현재 지표는 file을 요구한다.
		EvidenceItem oldText = new EvidenceItem(4L, null, "MANUAL", "기업 입력", "SECURED", "PREDICTED",
				"과거 글", null, null, null, null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(FILE));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(oldText));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		assertThat(service.items(CORP, "TNFD", null, null, null).get(0).status()).isEqualTo(Status.OPEN);
	}

	@Test
	void 회사_전체_응답은_사업장별_실제_값과_출처를_모두_보존한다() {
		EvidenceItem siteA = new EvidenceItem(2L, 10L, "MANUAL", "A공장", "SECURED", "PREDICTED",
				"A의 값", null, null, null, null, true, true, NOW);
		EvidenceItem siteB = new EvidenceItem(2L, 20L, "MANUAL", "B공장", "SECURED", "PREDICTED",
				"B의 값", null, null, null, null, true, true, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(siteA, siteB));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));

		Item item = service.items(CORP, "TNFD", null, null, null).get(0);
		var mapper = new ObjectMapper();
		var json = mapper.readTree(mapper.writeValueAsString(ReportItemResponse.from(item)));
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		assertThat(json.at("/sites/0/evidence/valueText").asString()).isEqualTo("A의 값");
		assertThat(json.at("/sites/1/evidence/valueText").asString()).isEqualTo("B의 값");
		assertThat(json.at("/sites/0/evidence/sourceLabel").asString()).isEqualTo("A공장");
		assertThat(json.at("/sites/1/evidence/sourceLabel").asString()).isEqualTo("B공장");
	}

	@Test
	void 무료_플랜에_잠긴_이슈명은_자동_근거_문장에서_가린다() {
		EvidenceItem generated = new EvidenceItem(3L, 10L, "DIAG", "진단 결과", "SECURED", "PREDICTED",
				"우선 확인: Public Issue, Secret Issue A", null, null, null, null, true, true, NOW);
		var context = new IssueAccessService.Context(true, "FREE", true, "AVAILABLE", List.of(), 0);
		AssessmentView assessment = new AssessmentView(100L, NOW, false, null, null, Map.of(), Map.of(), Map.of(),
				Map.of("issues", List.of(
						Map.of("code", "ISSUE-P", "name", "Public Issue", "group", "FIRST"),
						Map.of("code", "ISSUE-A", "name", "Secret Issue A", "group", "CHECK"))));
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(DIAG));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(generated));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장")));
		lenient().when(issueAccessService.context(CORP)).thenReturn(context);
		lenient().when(assessmentService.latest(CORP, 10L)).thenReturn(java.util.Optional.of(assessment));
		lenient().when(issueAccessService.select(org.mockito.ArgumentMatchers.eq(CORP), org.mockito.ArgumentMatchers.anyList()))
				.thenReturn(new IssueAccessService.Selection(context, List.of("ISSUE-P")));

		Item item = service.items(CORP, "TNFD", null, null, null).get(0);
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		assertThat(item.sites().get(0).evidence().valueText()).doesNotContain("Secret Issue A");
		assertThat(item.sites().get(0).evidence().valueText()).contains("Public Issue");
		assertThat(generated.valueText()).contains("Secret Issue A");
	}

	@Test
	void 자동_지표의_기업_공통_설명은_회사_전체와_미충족_사업장에서_설명완료이고_충족한_사업장은_충족이다() {
		// 준비: 자동 3규칙 지표마다 A 사업장만 자동 근거가 있고, 못 채운 이유는 기업 공통(0L)으로만 저장돼 있다(쓰기 계약)
		Explanation common = new Explanation("NOT_MATERIAL", "공통 사유", null, null, null, null, NOW);
		List<ActiveIndicator> autos = List.of(MAP, DIAG, SITE_AUTO);
		List<EvidenceItem> siteAOnly = autos.stream().map(a -> new EvidenceItem(a.id(), 10L, "DIAG", "A공장",
				"SECURED", "PREDICTED", "자동 문장", null, null, null, null, true, true, NOW)).toList();
		when(indicatorInputService.listActive("TNFD")).thenReturn(autos);
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(siteAOnly);
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(5L, Map.of(0L, common),
				3L, Map.of(0L, common), 6L, Map.of(0L, common)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));
		lenient().when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);
		lenient().when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);

		// 회사 전체: B 가 못 채웠지만 공통 사유가 있어 설명 완료이고, 그 공통 사유를 대표 설명으로 담는다
		for (Item item : service.items(CORP, "TNFD", null, null, null)) {
			assertThat(item.status()).as(item.code()).isEqualTo(Status.EXPLAINED);
			assertThat(item.explanation().reason()).as(item.code()).isEqualTo("공통 사유");
			assertThat(item.sites()).extracting(ReportItemQueryService.SiteView::status)
					.containsExactly(Status.FULFILLED, Status.EXPLAINED);
			assertThat(item.sites().get(1).explanation().reason()).isEqualTo("공통 사유");
		}
		// B 사업장으로 좁히면 공통 사유로 설명 완료다
		for (Item item : service.items(CORP, "TNFD", null, 20L, null)) {
			assertThat(item.status()).as(item.code()).isEqualTo(Status.EXPLAINED);
			assertThat(item.explanation().kind()).as(item.code()).isEqualTo("NOT_MATERIAL");
		}
		// A 사업장으로 좁히면 유효 근거가 있어 설명보다 충족이 먼저다
		for (Item item : service.items(CORP, "TNFD", null, 10L, null)) {
			assertThat(item.status()).as(item.code()).isEqualTo(Status.FULFILLED);
			assertThat(item.explanation()).as(item.code()).isNull();
		}
		// 설명 완료 필터에 세 지표가 모두 들어간다
		assertThat(service.items(CORP, "TNFD", null, null, Status.EXPLAINED)).hasSize(3);
	}

	@Test
	void 자동_지표는_등록한_사업장이_없어도_기업_공통_설명이_있으면_설명완료다() {
		// 준비: 사업장 0개, DIAG 만 공통 사유가 있다(MAP 은 사유도 없다)
		Explanation estimate = new Explanation("ESTIMATE", null, null, "약 10 ha", "위성 판독", "변화 없음", NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(DIAG, MAP));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(3L, Map.of(0L, estimate)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		List<Item> result = service.items(CORP, "TNFD", null, null, null);

		// 검증: 사유가 있는 DIAG 는 설명 완료(추정값 그대로), 사유가 없는 MAP 은 미충족
		assertThat(result.get(0).status()).isEqualTo(Status.EXPLAINED);
		assertThat(result.get(0).explanation().estimateValue()).isEqualTo("약 10 ha");
		assertThat(result.get(1).status()).isEqualTo(Status.OPEN);
		assertThat(result.get(1).explanation()).isNull();
	}

	@Test
	void 자동_지표는_등록한_사업장이_모두_충족하면_공통_설명이_있어도_충족이다() {
		// 준비: A · B 모두 자동 근거가 있고 공통 사유도 남아 있다
		Explanation common = new Explanation("NOT_MEASURABLE", "공통 사유", "다음 해", null, null, null, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(DIAG));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(
				new EvidenceItem(3L, 10L, "DIAG", "A공장", "SECURED", "PREDICTED", "A 문장", null, null, null, null, true,
						true, NOW),
				new EvidenceItem(3L, 20L, "DIAG", "B공장", "SECURED", "PREDICTED", "B 문장", null, null, null, null, true,
						true, NOW)));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(3L, Map.of(0L, common)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));

		Item item = service.items(CORP, "TNFD", null, null, null).get(0);

		// 검증: 충족이 설명보다 먼저이고, 설명은 내보내지 않는다
		assertThat(item.status()).isEqualTo(Status.FULFILLED);
		assertThat(item.explanation()).isNull();
	}

	@Test
	void 대응률은_설명완료를_분자에서_빼고_분모에는_넣는다() {
		// 준비(Given): 전체 10, 충족 4, 설명완료 2, 미충족 4 → 대응률 40%(설명완료가 분자에 안 들어가야 나오는 값)
		List<ActiveIndicator> indicators = new ArrayList<>();
		for (long id = 1; id <= 10; id++) {
			indicators.add(new ActiveIndicator(id, "TNFD", "IND-" + id, "지표" + id, null, "corp", "CORP_INPUT", null,
					null, null, null, "text", false));
		}
		List<EvidenceItem> fulfilled = new ArrayList<>();
		for (long id = 1; id <= 4; id++) {
			fulfilled.add(new EvidenceItem(id, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "값", null, null, null,
					null, true, true, NOW));
		}
		Map<Long, Map<Long, Explanation>> explanations = new HashMap<>();
		for (long id = 5; id <= 6; id++) {
			explanations.put(id, Map.of(0L, new Explanation("NOT_MATERIAL", "해당 없음", null, null, null, null, NOW)));
		}
		when(indicatorInputService.listActive("TNFD")).thenReturn(indicators);
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(fulfilled);
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(explanations);
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		ReportItemQueryService.Summary summary = service.summary(CORP, "TNFD", null, null);

		assertThat(summary.totalItems()).isEqualTo(10L);
		assertThat(summary.met()).isEqualTo(4L);
		assertThat(summary.explained()).isEqualTo(2L);
		assertThat(summary.unmet()).isEqualTo(4L);
		assertThat(summary.met() + summary.explained() + summary.unmet()).isEqualTo(summary.totalItems());
		assertThat(summary.responseRate()).isEqualTo(0.4);
	}

	@Test
	void 근거항목이_없으면_대응률은_0이_아니라_null이다() {
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		ReportItemQueryService.Summary summary = service.summary(CORP, "TNFD", null, null);

		assertThat(summary.totalItems()).isEqualTo(0L);
		assertThat(summary.responseRate()).isNull();
	}

	@Test
	void 근거_3분류별_개수를_센다() {
		// 준비(Given): COMMON·SITE_SCOPED 는 정의상 CORP_INPUT, OBTAINABLE 지표 하나를 더 둔다
		ActiveIndicator obtainable = new ActiveIndicator(3L, "TNFD", "RIM-1", "위험 관리", "위험·영향 관리", "diag",
				"OBTAINABLE", "위험 관리 절차", "RIM-1", "위험 관리", null, null, false);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON, SITE_SCOPED, obtainable));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		ReportItemQueryService.Summary summary = service.summary(CORP, "TNFD", null, null);

		assertThat(summary.evidenceClassCounts()).containsEntry("CORP_INPUT", 2L).containsEntry("OBTAINABLE", 1L);
	}

	@Test
	void 마지막_근거_변경_시각은_사업장으로_좁히면_다른_사업장_근거를_빼고_기업공통_근거는_포함한다() {
		OffsetDateTime oldest = NOW.minusDays(2);
		OffsetDateTime older = NOW.minusDays(1);
		OffsetDateTime newest = NOW;
		// 10번 사업장 근거(older) · 20번 사업장 근거(newest, 더 최근이지만 다른 사업장이라 빠져야 한다) · 기업 공통 근거(oldest)
		EvidenceItem site10 = new EvidenceItem(2L, 10L, "MANUAL", "A공장", "SECURED", "PREDICTED", "값", null, null,
				null, null, true, true, older);
		EvidenceItem site20 = new EvidenceItem(2L, 20L, "MANUAL", "B공장", "SECURED", "PREDICTED", "값", null, null,
				null, null, true, true, newest);
		EvidenceItem common = new EvidenceItem(1L, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "정책", null, null,
				null, null, true, true, oldest);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON, SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(site10, site20, common));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));

		ReportItemQueryService.Summary summary = service.summary(CORP, "TNFD", null, 10L);

		// 20번 사업장이 더 최근이어도 다른 사업장이라 빠지고, 10번(older)과 기업 공통(oldest) 중 더 최근인 older 가 나와야 한다
		assertThat(summary.updatedAt()).isEqualTo(older);
	}

	@Test
	void 마지막_변경_시각은_보이는_설명_사유의_시각을_넣고_충족으로_숨은_사유는_뺀다() {
		// 준비(Given): COMMON 은 직접 입력(3일 전)으로 충족이고 더 최근(지금) 사유가 숨어 있다. FILE 은 근거 없이 사유(1일 전)로 설명 완료다
		EvidenceItem manual = new EvidenceItem(1L, null, "MANUAL", "기업 입력", "SECURED", "VERIFIED", "정책", null, null,
				null, null, true, true, NOW.minusDays(3));
		Explanation hidden = new Explanation("NOT_MATERIAL", "숨은 사유", null, null, null, null, NOW);
		Explanation shown = new Explanation("NOT_MATERIAL", "보이는 사유", null, null, null, null, NOW.minusDays(1));
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(COMMON, FILE));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(manual));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD"))
				.thenReturn(Map.of(1L, Map.of(0L, hidden), 4L, Map.of(0L, shown)));
		when(siteAccess.sitesOf(3L)).thenReturn(List.of());

		// 실행(When)
		ReportItemQueryService.Summary summary = service.summary(CORP, "TNFD", null, null);

		// 검증(Then): 직접 입력(3일 전)보다 새 설명 사유(1일 전)가 나오고, 충족 때문에 화면에 안 보이는 사유(지금)는 빠진다
		assertThat(summary.updatedAt()).isEqualTo(NOW.minusDays(1));
	}

	@Test
	void 사업장별_사유는_기업_전체가_미충족이어도_반영하고_사업장으로_좁히면_다른_사업장_사유는_뺀다() {
		// 준비(Given): 사업장별 기업 입력 지표. 10번은 사유(2일 전), 20번은 사유(1일 전), 30번은 아무것도 없어 기업 전체는 미충족이다
		Explanation at10 = new Explanation("NOT_MATERIAL", "10번 사유", null, null, null, null, NOW.minusDays(2));
		Explanation at20 = new Explanation("NOT_MATERIAL", "20번 사유", null, null, null, null, NOW.minusDays(1));
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(SITE_SCOPED));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of());
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of(2L, Map.of(10L, at10, 20L, at20)));
		when(siteAccess.sitesOf(3L)).thenReturn(
				List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장"), new SiteRef(30L, "C공장")));
		when(siteAccess.belongsToOrg(10L, 3L)).thenReturn(true);

		// 실행(When)
		ReportItemQueryService.Summary whole = service.summary(CORP, "TNFD", null, null);
		ReportItemQueryService.Summary site10 = service.summary(CORP, "TNFD", null, 10L);

		// 검증(Then): 기업 전체는 미충족이어도 사업장 줄(sites[])에 보이는 사유 중 최신(1일 전), 10번으로 좁히면 10번 사유(2일 전)만 본다
		assertThat(whole.unmet()).isEqualTo(1L);
		assertThat(whole.updatedAt()).isEqualTo(NOW.minusDays(1));
		assertThat(site10.updatedAt()).isEqualTo(NOW.minusDays(2));
	}

	@Test
	void 만료된_진단_근거는_마지막_변경_시각에서_빼고_부분_충족_사업장의_현재_근거는_남긴다() {
		// 준비(Given): 진단 지표. 10번은 현재 근거(2일 전), 20번은 입력이 바뀌어 만료된 근거(지금, current=false)다. 사유는 없다
		EvidenceItem current10 = new EvidenceItem(3L, 10L, "DIAG", "A공장", "SECURED", "PREDICTED", "진단 문장", null,
				null, null, null, true, true, NOW.minusDays(2));
		EvidenceItem expired20 = new EvidenceItem(3L, 20L, "DIAG", "B공장", "SECURED", "PREDICTED", "옛 진단 문장", null,
				null, null, null, false, false, NOW);
		when(indicatorInputService.listActive("TNFD")).thenReturn(List.of(DIAG));
		when(evidenceReportQueryService.evidenceOf(3L, "TNFD")).thenReturn(List.of(current10, expired20));
		when(evidenceReportQueryService.explanationsOf(3L, "TNFD")).thenReturn(Map.of());
		when(siteAccess.sitesOf(3L)).thenReturn(List.of(new SiteRef(10L, "A공장"), new SiteRef(20L, "B공장")));
		when(siteAccess.belongsToOrg(20L, 3L)).thenReturn(true);

		// 실행(When)
		ReportItemQueryService.Summary whole = service.summary(CORP, "TNFD", null, null);
		ReportItemQueryService.Summary site20 = service.summary(CORP, "TNFD", null, 20L);

		// 검증(Then): 기업 전체는 부분 충족(대표 근거 없음)이어도 10번의 현재 근거 시각을 남기고, 더 최근인 만료 근거는 뺀다
		assertThat(whole.updatedAt()).isEqualTo(NOW.minusDays(2));
		// 만료 근거만 있는 20번으로 좁히면 보이는 근거 · 사유가 없으므로 null 이다
		assertThat(site20.updatedAt()).isNull();
	}

	@Test
	void 요약도_다른_기업_사업장으로_좁히면_404다() {
		when(siteAccess.belongsToOrg(99L, 3L)).thenReturn(false);

		assertThatThrownBy(() -> service.summary(CORP, "TNFD", null, 99L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SITE_NOT_FOUND);
	}
}
