package kr.terre.domain.organization.application;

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
}
