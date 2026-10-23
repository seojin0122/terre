package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.List;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkEntity;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkId;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/** 기업 공시 기준 저장소 포트의 JPA 구현(어댑터). 코드마다 (기업, 코드) 한 줄씩 저장한다. */
@Repository
@RequiredArgsConstructor
class OrgFrameworkRepositoryAdapter implements OrgFrameworkRepository {

	private final OrgFrameworkJpaRepository orgFrameworkJpaRepository;

	@Override
	public void saveAll(long orgId, List<String> frameworkCodes) {
		// 1) 코드마다 복합키 (orgId, code) 를 가진 엔티티로 바꾼다
		List<OrgFrameworkEntity> entities = frameworkCodes.stream()
				.map(code -> OrgFrameworkEntity.builder().id(new OrgFrameworkId(orgId, code)).build())
				.toList();
		// 2) 한꺼번에 저장한다
		orgFrameworkJpaRepository.saveAll(entities);
	}
}
