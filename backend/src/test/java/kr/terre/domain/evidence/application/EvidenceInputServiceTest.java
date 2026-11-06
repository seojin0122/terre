package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.disclosure.application.IndicatorInputService.Definition;
import kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand;
import kr.terre.domain.evidence.application.EvidenceInputService.ExplanationCommand;
import kr.terre.domain.evidence.model.CorpEvidence;
import kr.terre.domain.evidence.model.EvidenceInputRepository;
import kr.terre.domain.evidence.model.Explanation;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** 근거 입력 · 못 채운 이유 저장의 권한 · 대상 기업 · 사업장 · 첨부 소유 확인과, 거절 시 저장하지 않는지. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EvidenceInputServiceTest {

	@Mock IndicatorInputService indicatorInputService;
	@Mock SiteAccess siteAccess;
	@Mock OrganizationService organizationService;
	@Mock EvidenceInputRepository evidenceInputRepository;
	@Mock UploadRepository uploadRepository;
	@Mock MaterialAccessService materialAccess;
	@InjectMocks EvidenceInputService service;

    @org.junit.jupiter.api.BeforeEach void legacyFilesRemainVisible() {
        when(materialAccess.canReadUpload(any(),anyLong())).thenReturn(true);
    }

	// 3번 기업의 기업 담당자(회원 10)
	private final Actor corp = new Actor(10L, MemberRole.CORP, 3L);
	private final Actor consultant = new Actor(20L, MemberRole.CONSULTANT, null);
	private final Actor admin = new Actor(30L, MemberRole.ADMIN, null);
	// 글로 받는 기업 공통 근거항목(12), 사업장별 근거항목(13), 진단으로 채우는 근거항목(14)
	private final Definition textItem = new Definition(12L, "TNFD", "corp", "text", false);
	private final Definition siteItem = new Definition(13L, "TNFD", "corp", "text", true);
	private final Definition diagItem = new Definition(14L, "TNFD", "diag", "auto", false);
	private final EvidenceCommand text = new EvidenceCommand("정책 있음", null, null, null);
	private final ExplanationCommand notMaterial = new ExplanationCommand("NOT_MATERIAL", "해당 없음", null, null, null,
			null);

	private void 근거항목(Definition... definitions) {
		for (Definition d : definitions) {
			when(indicatorInputService.activeDefinition(d.id())).thenReturn(Optional.of(d));
		}
	}

	@Test
	void 기업_담당자는_받은_org_와_상관없이_자기_기업에_기업_공통으로_저장한다() {
		근거항목(textItem);

		// 실행(When): 다른 기업 번호(9)를 주어도
		ItemInputView view = service.saveEvidence(corp, 12L, text, 9L, null);

		// 검증(Then): 3번 기업 · 사업장 없음으로 충족 근거를 저장하고, 다시 읽은 값을 돌려준다
		ArgumentCaptor<CorpEvidence> saved = ArgumentCaptor.forClass(CorpEvidence.class);
		verify(evidenceInputRepository).upsertManual(eq(3L), isNull(), eq(12L), saved.capture(), eq("기업 입력"));
		assertThat(saved.getValue().filled()).isTrue();
		// 검증(Then): 첨부 번호를 주지 않았으므로 붙여 둔 파일은 뗀다(팀 계약)
		assertThat(saved.getValue().removeFile()).isTrue();
		verify(evidenceInputRepository).findManual(3L, null, 12L);
		assertThat(view.indicatorId()).isEqualTo(12L);
		verify(organizationService, never()).nameOf(anyLong());
	}

	@Test
	void 근거_입력은_컨설턴트가_403이고_못_채운_이유는_직원도_고른_기업에_적는다() {
		근거항목(textItem);
		when(organizationService.nameOf(3L)).thenReturn(Optional.of("테르전자"));

		// 실행(When)+검증(Then): 컨설턴트의 근거 입력은 403 이고 저장하지 않는다
		assertThatThrownBy(() -> service.saveEvidence(consultant, 12L, text, 3L, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN)
				.hasMessage("기업 담당자만 근거를 입력할 수 있습니다.");
		verify(evidenceInputRepository, never()).upsertManual(anyLong(), any(), anyLong(), any(), any());
		// 실행(When)+검증(Then): 관리자는 고른 기업에 근거를 넣을 수 있다
		service.saveEvidence(admin, 12L, text, 3L, null);
		verify(evidenceInputRepository).upsertManual(eq(3L), isNull(), eq(12L), any(), any());
		// 실행(When)+검증(Then): 컨설턴트는 고른 기업에 못 채운 이유를 적을 수 있다(고친 사람은 컨설턴트)
		service.saveExplanation(consultant, 12L, notMaterial, 3L, null);
		verify(evidenceInputRepository).upsertExplanation(eq(3L), isNull(), eq(12L), any(Explanation.class), eq(20L));
	}

	@Test
	void 직원이_기업을_고르지_않았거나_없는_기업이면_400이고_소속_기업_없는_담당자는_403이다() {
		근거항목(textItem);
		when(organizationService.nameOf(99L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.saveExplanation(consultant, 12L, notMaterial, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("기업을 먼저 골라 주세요.");
		assertThatThrownBy(() -> service.saveEvidence(admin, 12L, text, 99L, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);
		assertThatThrownBy(() -> service.saveEvidence(new Actor(40L, MemberRole.CORP, null), 12L, text, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN);
		// 검증(Then): 어느 것도 저장하지 않는다
		verify(evidenceInputRepository, never()).upsertManual(anyLong(), any(), anyLong(), any(), any());
		verify(evidenceInputRepository, never()).upsertExplanation(anyLong(), any(), anyLong(), any(), anyLong());
	}

	@Test
	void 없는_근거항목은_404이고_진단으로_채우는_근거항목에는_근거를_넣지_않는다() {
		근거항목(diagItem);
		when(indicatorInputService.activeDefinition(77L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.saveEvidence(corp, 77L, text, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INDICATOR_NOT_FOUND);
		assertThatThrownBy(() -> service.saveExplanation(corp, 77L, notMaterial, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INDICATOR_NOT_FOUND);
		assertThatThrownBy(() -> service.saveEvidence(corp, 14L, text, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("이 근거항목은 진단 · 지도 · 모니터링으로 채워집니다. 기업이 직접 입력하지 않습니다.");
		verify(evidenceInputRepository, never()).upsertManual(anyLong(), any(), anyLong(), any(), any());
		// 실행(When)+검증(Then): 진단으로 채우는 근거항목이라도 못 채운 이유는 적을 수 있다
		service.saveExplanation(corp, 14L, notMaterial, null, null);
		verify(evidenceInputRepository).upsertExplanation(eq(3L), isNull(), eq(14L), any(), eq(10L));
	}

	@Test
	void 사업장별_근거항목은_자기_기업_사업장이_있어야_하고_기업_공통_근거항목은_사업장을_받지_않는다() {
		근거항목(textItem, siteItem);
		when(siteAccess.belongsToOrg(5L, 3L)).thenReturn(true);
		when(siteAccess.belongsToOrg(8L, 3L)).thenReturn(false);

		// 실행(When)+검증(Then): 자기 기업 사업장(5)이면 그 사업장으로 저장한다
		service.saveEvidence(corp, 13L, text, null, 5L);
		verify(evidenceInputRepository).upsertManual(eq(3L), eq(5L), eq(13L), any(), any());
		// 실행(When)+검증(Then): 사업장이 없으면 400, 다른 기업 사업장이면 404
		assertThatThrownBy(() -> service.saveEvidence(corp, 13L, text, null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("사업장별 근거항목입니다. 사업장을 골라 주세요.");
		assertThatThrownBy(() -> service.saveExplanation(corp, 13L, notMaterial, null, 8L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.SITE_NOT_FOUND);
		// 실행(When)+검증(Then): 기업 공통 근거항목에 사업장을 주면 400
		assertThatThrownBy(() -> service.saveEvidence(corp, 12L, text, null, 5L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("이 근거항목은 사업장 구분 없이 기업 공통으로 적습니다.");
		verify(evidenceInputRepository, never()).upsertExplanation(anyLong(), any(), anyLong(), any(), anyLong());
	}

	@Test
	void 다른_기업이_올린_첨부_파일이면_400이고_저장하지_않는다() {
		근거항목(textItem);
		when(uploadRepository.belongsTo(55L, 3L)).thenReturn(false);

		assertThatThrownBy(() -> service.saveEvidence(corp, 12L, new EvidenceCommand(null, null, null, 55L), null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("첨부한 파일을 찾을 수 없습니다. 파일을 다시 골라 주세요.");
		verify(evidenceInputRepository, never()).upsertManual(anyLong(), any(), anyLong(), any(), any());
	}

	@Test
	void 입력_규칙을_어기면_같은_문구의_400이고_저장하지_않는다() {
		근거항목(textItem);

		// 실행(When)+검증(Then): 글 근거항목에 숫자 값 → 400(모델 규칙 문구 그대로)
		assertThatThrownBy(() -> service.saveEvidence(corp, 12L,
				new EvidenceCommand(null, java.math.BigDecimal.TEN, null, null), null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("숫자 근거항목에서만 숫자 값을 입력합니다.");
		// 실행(When)+검증(Then): 측정 불가인데 개선 계획이 없으면 400
		assertThatThrownBy(() -> service.saveExplanation(corp, 12L,
				new ExplanationCommand("NOT_MEASURABLE", "장비 없음", null, null, null, null), null, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("측정 불가는 개선 계획도 적어 주세요.");
		verify(evidenceInputRepository, never()).upsertManual(anyLong(), any(), anyLong(), any(), any());
		verify(evidenceInputRepository, never()).upsertExplanation(anyLong(), any(), anyLong(), any(), anyLong());
	}
}
