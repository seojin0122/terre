package kr.terre.domain.reference.application;

import java.util.Map;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 진단 도메인은 이 공개 서비스로 같은 읽기 시점의 유효 버전을 받는다. */
@Service
@RequiredArgsConstructor
public class CurrentReferenceVersions {
    private final CompanyWorkbookApplyRepository repository;
    public Map<String, Long> active() { return repository.activeVersionIds(); }
}
