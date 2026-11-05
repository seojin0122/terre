package kr.terre.domain.evidence.model;

import java.util.Optional;
import kr.terre.global.storage.AttachmentStore;

/** 회사별 자료의 읽기 경계. 외부 입력 경로는 받지 않는다. */
public interface CompanyEvidenceSources {
    class InputTooLarge extends RuntimeException {
        public InputTooLarge() { super("전체 자료가 분석 한도를 넘었습니다. 검토 범위를 나눠 주세요."); }
    }
    CompanyEvidenceReview.Captured capture(long orgId,CompanyEvidenceReview.Criteria criteria,String analyzerVersion);

    /**
     * 검토 대상 문서를 로컬에서 읽을 수 있게 연다. 볼 수 없는 기업의 문서거나 파일이 없으면 빈 값이다.
     *
     * <p>경로가 아니라 사본을 돌려준다. 오브젝트 스토리지에서는 내려받은 사본이라 수명이 있어서,
     * 호출부가 경로만 들고 오래 머무르면 안 된다.
     */
    Optional<AttachmentStore.LocalCopy> open(long orgId,CompanyEvidenceReview.Document document);
}
