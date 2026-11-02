package kr.terre.domain.species.application;

import java.util.Set;
import kr.terre.domain.species.model.CandidateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 진단이 같은 트랜잭션에서 읽는 승인 종 목록. 실제 관측과 교집합인 종의 근거만 Verified로 저장한다. */
@Service
@RequiredArgsConstructor
public class CandidateApprovalService {
    private final CandidateRepository candidates;

    @Transactional(readOnly = true)
    public Set<String> approvedSpecies(String regionCode) {
        return regionCode == null || regionCode.isBlank() ? Set.of() : candidates.approvedSpecies(regionCode);
    }
}
