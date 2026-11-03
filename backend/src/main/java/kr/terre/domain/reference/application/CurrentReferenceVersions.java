package kr.terre.domain.reference.application;

import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.model.ActiveTableVersion;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.TableVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 진단 도메인은 이 공개 서비스로 같은 읽기 시점의 유효 버전을 받는다. */
@Service
@RequiredArgsConstructor
public class CurrentReferenceVersions {
    private final CompanyWorkbookApplyRepository repository;
    private final TableVersionRepository tableVersions;
    public Map<String, Long> active() { return repository.activeVersionIds(); }

    /** 지금 활성인 대조표 버전 전체(종류별 메타데이터)를 종류(kind)순으로 돌려준다. ISIC5 연결 등 별도 계열도 포함한다. */
    public List<ActiveTableVersion> allActive() { return tableVersions.findAllActive(); }
}
