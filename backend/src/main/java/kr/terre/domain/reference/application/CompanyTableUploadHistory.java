package kr.terre.domain.reference.application;

import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 적용 실패 기록도 기준표 트랜잭션의 롤백과 독립적으로 남긴다. */
@Service
@RequiredArgsConstructor
public class CompanyTableUploadHistory {
    private final CompanyWorkbookApplyRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(long memberId, String name, long size, boolean saved, Integer rows, String message) {
        try { repository.recordWorkbookUpload(memberId, name, size, saved, rows, message); }
        catch (RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
}
