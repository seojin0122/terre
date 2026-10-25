package kr.terre.domain.organization.application;

import java.util.Optional;
import kr.terre.domain.organization.model.OrganizationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 기업 공개 서비스. 다른 도메인(회원 가입 등)은 기업을 이 서비스로만 만든다. */
@Service
@RequiredArgsConstructor
public class OrganizationService {

	// 기업 저장소 포트(구현은 infrastructure)
	private final OrganizationRepository organizationRepository;

	/** 새 기업을 만들고 그 기업 번호를 돌려준다. 이름이 같아도 묶지 않고 항상 새로 만든다. */
	public long createOrganization(String name) {
		// 1) 저장소에 새 기업을 저장하고, 매겨진 기업 번호를 그대로 돌려준다
		return organizationRepository.create(name);
	}

	/** 기업 번호로 기업 이름을 찾는다. 그 번호의 기업이 없으면 빈 Optional. 다른 도메인(사업장 등)은 기업 이름을 이 메서드로만 읽는다. */
	public Optional<String> nameOf(long orgId) {
		// 1) 저장소에 그대로 묻는다. 예: 기업 3 이 있으면 Optional.of("테르전자"), 없으면 Optional.empty()
		return organizationRepository.findNameById(orgId);
	}
}
