package kr.terre.domain.inquiry.model;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class InquiryDraftTest {
    @Test void 연락처만_정리하고_본문과_선택_맥락은_보존한다() {
        var draft = draft(" 담당자 ", " qa@example.invalid ", "  첫 줄\n둘째 줄  ", true, 11L, "I1", "A1", "G1");
        assertThat(draft.contactName()).isEqualTo("담당자");
        assertThat(draft.email()).isEqualTo("qa@example.invalid");
        assertThat(draft.message()).isEqualTo("  첫 줄\n둘째 줄  ");
        assertThat(draft.assessmentId()).isEqualTo(11);
        assertThat(draft.contextual()).isTrue();
        assertThat(draft.activityCode()).isEqualTo("A1");
    }

    @Test void 일반_상담은_진단과_관심활동이_없어도_된다() {
        var draft = draft("담당자", "qa@example.invalid", "상담", true, null, null, null, null);
        assertThat(draft.contextual()).isFalse();
        assertThat(draft.activityGroup()).isNull();
    }

    @Test void 미동의와_공백연락처_잘못된형식_길이는_거절한다() {
        assertThatIllegalArgumentException().isThrownBy(() -> draft("담당자", "qa@example.invalid", "문의", false, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> draft(" ", "qa@example.invalid", "문의", true, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> draft("담당자", "invalid", "문의", true, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> draft("가".repeat(101), "qa@example.invalid", "문의", true, null, null, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> draft("담당자", "qa@example.invalid", "가".repeat(3001), true, null, null, null, null));
    }

    @Test void 활동_코드만_보내거나_사업장없이_진단을_연결할_수_없다() {
        assertThatIllegalArgumentException().isThrownBy(() -> draft("담당자", "qa@example.invalid", "문의", true, null, null, "A1", "G1"));
        assertThatIllegalArgumentException().isThrownBy(() -> new InquiryDraft(InquiryType.PROJECT, null, null,
                "담당자", "qa@example.invalid", null, null, true, 11L, "I1", null));
        assertThatIllegalArgumentException().isThrownBy(() -> new InquiryDraft(InquiryType.PROJECT, null, -1L,
                "담당자", "qa@example.invalid", null, null, true, null, null, null));
    }

    @Test void 접수번호는_원본형식을_유지하고_천번째도_잘리지_않는다() {
        LocalDate day = LocalDate.of(2026, 11, 4);
        assertThat(TicketNumber.of(day, 1)).isEqualTo("TR-261104-001");
        assertThat(TicketNumber.of(day, 1000)).isEqualTo("TR-261104-1000");
        assertThat(TicketNumber.prefix(day)).isEqualTo("TR-261104-");
        assertThatIllegalArgumentException().isThrownBy(() -> TicketNumber.of(day, 0));
    }

    private static InquiryDraft draft(String name, String email, String message, boolean agree,
            Long assessment, String issue, String activity, String group) {
        return new InquiryDraft(InquiryType.PROJECT, group, 7L, name, email, "미정", message, agree, assessment, issue, activity);
    }
}
