package kr.terre.domain.evidence.model;

import java.nio.file.Path;
import java.util.Optional;

/** 회사별 자료의 읽기 경계. 외부 입력 경로는 받지 않는다. */
public interface CompanyEvidenceSources {
    CompanyEvidenceReview.Captured capture(long orgId,CompanyEvidenceReview.Criteria criteria,String analyzerVersion);
    Optional<Path> open(long orgId,CompanyEvidenceReview.Document document);
}
