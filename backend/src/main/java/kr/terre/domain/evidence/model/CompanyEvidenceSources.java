package kr.terre.domain.evidence.model;

import java.nio.file.Path;
import java.util.Optional;

/** 회사별 자료의 읽기 경계. 외부 입력 경로는 받지 않는다. */
public interface CompanyEvidenceSources {
    class InputTooLarge extends RuntimeException {
        public InputTooLarge() { super("전체 자료가 분석 한도를 넘었습니다. 검토 범위를 나눠 주세요."); }
    }
    CompanyEvidenceReview.Captured capture(long orgId,CompanyEvidenceReview.Criteria criteria,String analyzerVersion);
    Optional<Path> open(long orgId,CompanyEvidenceReview.Document document);
}
