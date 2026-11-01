package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkEntity;
import kr.terre.domain.disclosure.infrastructure.entity.OrgFrameworkId;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 기업 공시 기준 저장소 포트의 JPA 구현(어댑터). 코드마다 (기업, 코드) 한 줄씩 저장한다. */
@Repository
@RequiredArgsConstructor
class OrgFrameworkRepositoryAdapter implements OrgFrameworkRepository {

	// 기업마다 다른 권고 잠금 번호의 기준값. 기준값 + 기업 번호로 쓴다.
	// 다른 권고 잠금(공시 기준 등록 8_045_107_016, 대조표 적용 8_045_107_080)과 겹치지 않게 훨씬 큰 값에서 시작하고 이슈 번호(101)를 넣는다.
	private static final long ORG_LOCK_BASE = 8_045_101_000_000_000L;

	private final OrgFrameworkJpaRepository orgFrameworkJpaRepository;
	// 권고 잠금 SQL 한 줄을 부르는 데만 쓴다(JPA 트랜잭션과 같은 연결을 쓴다).
	private final JdbcTemplate jdbcTemplate;

	@Override
	public void saveAll(long orgId, List<String> frameworkCodes) {
		// 1) 코드마다 복합키 (orgId, code) 를 가진 엔티티로 바꾼다
		List<OrgFrameworkEntity> entities = frameworkCodes.stream()
				.map(code -> OrgFrameworkEntity.builder().id(new OrgFrameworkId(orgId, code)).build())
				.toList();
		// 2) 한꺼번에 저장한다
		orgFrameworkJpaRepository.saveAll(entities);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void lockOrg(long orgId) {
		// 1) 그 기업 몫의 트랜잭션 단위 권고 잠금을 건다. 같은 기업의 다른 바꾸기가 쥐고 있으면 그 트랜잭션이 끝날 때까지 기다린다.
		// 2) 트랜잭션이 끝나면(커밋 · 롤백) DB 가 알아서 푼다. 트랜잭션 밖에서 부르면 바로 풀려 의미가 없으므로 MANDATORY 로 막는다.
		jdbcTemplate.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, ORG_LOCK_BASE + orgId);
	}

	@Override
	public void replaceAll(long orgId, List<String> frameworkCodes) {
		// 1) 받은 목록에 없는 기존 코드를 지운다. 예: 기존 [TNFD, GRI101], 받은 [TNFD, ESRS_E4] → GRI101 줄을 지운다
		orgFrameworkJpaRepository.deleteByOrgIdExcept(orgId, frameworkCodes);
		// 2) 남은 코드를 읽고, 받은 목록 중 아직 없는 코드만 고른다. 예: 남은 [TNFD] → 넣을 [ESRS_E4]
		Set<String> kept = new HashSet<>(orgFrameworkJpaRepository.findCodesByOrgId(orgId));
		List<OrgFrameworkEntity> added = frameworkCodes.stream()
				.filter(code -> !kept.contains(code))
				.map(code -> OrgFrameworkEntity.builder().id(new OrgFrameworkId(orgId, code)).build())
				.toList();
		// 3) 바로 DB 에 반영한다. 넣다가 실패하면 여기서 예외가 나고, 부르는 쪽 트랜잭션이 1) 의 지우기까지 함께 되돌린다
		orgFrameworkJpaRepository.saveAllAndFlush(added);
	}

	@Override
	public List<Framework> findByOrgId(long orgId) {
		// 1) 기업이 고른 코드의 기준표 줄을 정렬 순서(sort) 순으로 읽는다
		// 2) 엔티티를 도메인 Framework 로 바꿔 돌려준다 (고른 것이 없으면 빈 목록)
		return orgFrameworkJpaRepository.findFrameworksByOrgId(orgId).stream()
				.map(e -> new Framework(e.getCode(), e.getName(), e.getVersion(), e.getSort()))
				.toList();
	}
}
