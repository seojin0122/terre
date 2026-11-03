package kr.terre.domain.evidence.model;

public class CompanyReviewBusy extends RuntimeException {
    public CompanyReviewBusy() { super("이 기업의 다른 자료 검토가 진행 중입니다."); }
}
