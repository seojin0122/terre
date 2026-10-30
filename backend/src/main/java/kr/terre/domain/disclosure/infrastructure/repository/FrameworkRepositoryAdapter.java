package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.domain.disclosure.infrastructure.entity.FrameworkEntity;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/** 공시 기준 기준표 저장소 포트의 JPA 구현(어댑터). 엔티티를 도메인 값으로 바꿔 돌려준다. */
@Repository
@RequiredArgsConstructor
class FrameworkRepositoryAdapter implements FrameworkRepository {

	private final FrameworkJpaRepository frameworkJpaRepository;

	@Override
	public Set<String> findExistingCodes(Collection<String> codes) {
		// 1) 코드(기본키) 목록으로 찾는다. 표에 없는 코드는 결과에서 빠진다
		// 2) 엔티티에서 코드 문자열만 뽑아 집합으로 돌려준다 (하나도 없으면 빈 집합)
		return frameworkJpaRepository.findAllById(codes).stream()
				.map(FrameworkEntity::getCode)
				.collect(Collectors.toSet());
	}

	@Override
	public boolean existsByCode(String code) {
		// 기본키(code)로 있는지만 확인한다. 엔티티 전체를 읽지 않는다.
		return frameworkJpaRepository.existsById(code);
	}

	@Override
	public List<Framework> findAll() {
		// 1) 정렬 순서(sort) 오름차순으로 모든 공시 기준을 읽는다
		// 2) 엔티티를 도메인 Framework 로 바꿔 돌려준다 (하나도 없으면 빈 목록)
		return frameworkJpaRepository.findAll(Sort.by("sort")).stream()
				.map(e -> new Framework(e.getCode(), e.getName(), e.getVersion(), e.getSort()))
				.toList();
	}

	@Override
	public void save(Framework framework) {
		// 1) 도메인 값(Framework)을 JPA 엔티티(FrameworkEntity)로 바꾼다.
		FrameworkEntity entity = FrameworkEntity.builder()
				.code(framework.code())
				.name(framework.name())
				.version(framework.version())
				.sort(framework.sort())
				.build();
		// 2) 바꾼 엔티티를 저장하고 즉시 DB 에 반영(flush)한다. 기본키(code)가 이미 있으면 갱신, 없으면 새로 추가된다.
		//    flush 를 안 하면 같은 트랜잭션에서 JdbcTemplate 같은 순수 SQL 조회가 아직 DB 에 안 간 변경을 못 볼 수 있다.
		frameworkJpaRepository.saveAndFlush(entity);
	}
}
