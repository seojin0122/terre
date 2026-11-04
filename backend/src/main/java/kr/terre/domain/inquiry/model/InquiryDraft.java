package kr.terre.domain.inquiry.model;

/** 상담 내용과 선택 맥락. 맥락은 현재 진단을 확인하는 데만 쓰며 진단·근거를 수정하지 않는다. */
public record InquiryDraft(InquiryType type, String activityGroup, Long siteId, String contactName, String email,
                           String wishPeriod, String message, boolean agree, Long assessmentId,
                           String issueCode, String activityCode) {
    public InquiryDraft {
        if (type == null) throw new IllegalArgumentException("문의 유형을 확인해 주세요.");
        if (!agree) throw new IllegalArgumentException("개인정보 수집·이용에 동의해 주세요.");
        contactName = required(contactName, 100, "담당자 이름");
        email = required(email, 320, "이메일");
        if (!email.matches("^[^\\s@]+@[^\\s@]+$")) throw new IllegalArgumentException("이메일 형식을 확인해 주세요.");
        activityGroup = optional(activityGroup, 40, "관심 활동");
        wishPeriod = optional(wishPeriod, 60, "희망 시기");
        // 작성한 문장·줄바꿈은 그대로 남긴다. 이름·이메일 외의 본문은 임의로 다시 작성하지 않는다.
        if (message != null && message.length() > 3000) throw new IllegalArgumentException("문의 내용은 3000자까지입니다.");
        issueCode = optional(issueCode, 40, "이슈 코드");
        activityCode = optional(activityCode, 40, "활동 코드");
        if (siteId != null && siteId <= 0 || assessmentId != null && assessmentId <= 0)
            throw new IllegalArgumentException("사업장과 진단 번호를 확인해 주세요.");
        if ((assessmentId != null || issueCode != null || activityCode != null || activityGroup != null) && siteId == null)
            throw new IllegalArgumentException("진단에 연결할 사업장을 골라 주세요.");
        if ((issueCode != null || activityCode != null) && assessmentId == null)
            throw new IllegalArgumentException("선택한 진단 번호를 함께 보내 주세요.");
        if (activityCode != null && (issueCode == null || activityGroup == null))
            throw new IllegalArgumentException("선택한 활동의 이슈와 활동 그룹을 함께 보내 주세요.");
    }

    public boolean contextual() {
        return assessmentId != null || issueCode != null || activityCode != null || activityGroup != null;
    }

    private static String required(String text, int limit, String label) {
        String value = optional(text, limit, label);
        if (value == null) throw new IllegalArgumentException(label + "을 입력해 주세요.");
        return value;
    }

    private static String optional(String text, int limit, String label) {
        if (text == null) return null;
        if (text.length() > limit) throw new IllegalArgumentException(label + " 길이를 확인해 주세요.");
        return text.isBlank() ? null : text.trim();
    }
}
