package kr.terre.domain.site.infrastructure;

import java.util.Optional;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.site.model.OrganizationNames;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 기업 이름 포트의 구현(어댑터). 기업 표는 organization 도메인 소속이라 직접 읽지 않고,
 * organization 의 공개 서비스(OrganizationService)로만 묻는다. 업무 판단은 하지 않는다.
 */
@Component
@RequiredArgsConstructor
class OrganizationServiceNames implements OrganizationNames {

	// 기업 도메인(organization)의 공개 서비스
	private final OrganizationService organizationService;

	@Override
	public Optional<String> nameOf(long orgId) {
		// 1) 공개 서비스에 그대로 묻는다. 기업이 없으면 빈 Optional 이 돌아온다
		return organizationService.nameOf(orgId);
	}
}
