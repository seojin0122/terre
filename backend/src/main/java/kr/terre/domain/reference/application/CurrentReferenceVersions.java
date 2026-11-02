package kr.terre.domain.reference.application;

import java.util.Map;
import java.util.Optional;
import kr.terre.domain.reference.model.CompanyTableKind;
import kr.terre.domain.reference.model.CompanyTableVersion;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 진단 도메인은 이 공개 서비스로 같은 읽기 시점의 유효 버전을 받는다. */
@Service
@RequiredArgsConstructor
public class CurrentReferenceVersions {
    private final CompanyWorkbookApplyRepository repository;
    public Map<String, Long> active() { return repository.activeVersionIds(); }

    /** 대조표 종류(kind)의 지금 활성 버전과 그 메타데이터(이름·올린 시각·데이터버전·기준일 등)를 돌려준다. */
    public Optional<CompanyTableVersion> activeVersion(CompanyTableKind kind) {
        Long id = repository.activeVersionIds().get(kind.name());
        return id == null ? Optional.empty() : repository.tableVersion(kind, id);
    }
}
