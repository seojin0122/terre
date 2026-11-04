package kr.terre.domain.inquiry.presentation;

import static org.assertj.core.api.Assertions.*;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class InquiryRequestTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final ObjectMapper json = new ObjectMapper();

    @Test void 기존_요청과_선택적_맥락_응답은_정확한_JSON계약을_사용한다() {
        InquiryRequest request = json.readValue("""
                {"type":"PROJECT","siteId":7,"activityGroup":"G1","contactName":"담당자","email":"qa@example.invalid",
                 "wishPeriod":"미정","message":"문의","agree":true,"assessmentId":11,"issueCode":"I1","activityCode":"A1"}
                """, InquiryRequest.class);
        assertThat(validator.validate(request)).isEmpty();
        assertThat(InquiryController.toDraft(request).activityCode()).isEqualTo("A1");
        var receipt = json.readTree(json.writeValueAsString(new InquiryCreated(31, "TR-261104-001", "NEW")));
        assertThat(receipt.propertyNames()).containsExactlyInAnyOrder("id", "ticketNo", "status");
        assertThat(receipt.has("cost")).isFalse();
    }

    @Test void 일반상담의_빈_선택맥락은_허용하고_잘못된값은_거절한다() {
        InquiryRequest request = request("PROJECT", "담당자", "qa@example.invalid", null, true, null);
        assertThat(validator.validate(request)).isEmpty();
        assertThat(InquiryController.toDraft(request).contextual()).isFalse();
        assertThatThrownBy(() -> InquiryController.toDraft(request("UNKNOWN", "담당자", "qa@example.invalid", null, true, null)))
                .isInstanceOfSatisfying(CustomException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThatThrownBy(() -> InquiryController.toDraft(request("PROJECT", "담당자", "qa@example.invalid", null, false, null)))
                .isInstanceOf(CustomException.class);
    }

    @Test void HTTP_검증은_필수항목_이메일_음수ID_문자수초과를_거절한다() {
        for (InquiryRequest request : new InquiryRequest[] {
                request("", "담당자", "qa@example.invalid", null, true, null),
                request("PROJECT", " ", "qa@example.invalid", null, true, null),
                request("PROJECT", "담당자", "invalid", null, true, null),
                request("PROJECT", "가".repeat(101), "qa@example.invalid", null, true, null),
                request("PROJECT", "담당자", "qa@example.invalid", -1L, true, null),
                request("PROJECT", "담당자", "qa@example.invalid", null, true, "가".repeat(3001)) }) {
            assertThat(validator.validate(request)).isNotEmpty();
        }
    }

    private static InquiryRequest request(String type, String name, String email, Long site, boolean agree, String message) {
        return new InquiryRequest(type, null, site, name, email, null, message, agree, null, null, null);
    }
}
