package kr.terre.domain.reference.model;

/** ISIC5 연결은 별도 계열이며 회사 압력 대조표의 되돌리기에 포함하지 않는다. */
public enum CompanyTableKind {
    INDUSTRY_PRESSURE("업종-압력 대조표", true),
    ISSUE_ACTIVITY("이슈-활동 대조표", true),
    FRAMEWORK_INDICATOR("공시 지표 대조표", false);

    private final String title;
    private final boolean restorable;

    CompanyTableKind(String title, boolean restorable) {
        this.title = title;
        this.restorable = restorable;
    }

    public String title() { return title; }
    public boolean restorable() { return restorable; }
}
