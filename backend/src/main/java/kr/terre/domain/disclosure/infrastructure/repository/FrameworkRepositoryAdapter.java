package kr.terre.domain.disclosure.infrastructure.repository;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.domain.disclosure.infrastructure.entity.FrameworkEntity;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkAlreadyExistsException;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

/** 공시 기준 기준표 저장소 포트의 JPA 구현(어댑터). 엔티티를 도메인 값으로 바꿔 돌려준다. */
@Repository
@RequiredArgsConstructor
class FrameworkRepositoryAdapter implements FrameworkRepository {

	// 유니크 제약 위반의 표준 SQLState (제약 이름에 기대지 않으려고 이 값으로 구분한다). 23505 = unique_violation
	private static final String UNIQUE_VIOLATION = "23505";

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
	public void insert(Framework framework) {
		try {
			// 1) INSERT 만 한다. 같은 코드가 이미 있으면(동시에 먼저 등록된 경우 포함) 기존 값을 덮지 않고 기본키 위반으로 실패한다.
			frameworkJpaRepository.insertOnly(framework.code(), framework.name(), framework.version(), framework.sort());
		} catch (DataIntegrityViolationException e) {
			// 2) 유니크(기본키) 위반이면 도메인 예외로 바꾼다. framework 의 유니크 제약은 기본키(code)뿐이다.
			//    not null 같은 다른 제약 위반은 그대로 던진다.
			if (e.getCause() instanceof ConstraintViolationException cve && UNIQUE_VIOLATION.equals(cve.getSQLState())) {
				throw new FrameworkAlreadyExistsException();
			}
			throw e;
		}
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
		// 2) 바꾼 엔티티를 저장한다. 기본키(code)가 이미 있으면 갱신, 없으면 새로 추가된다.
		frameworkJpaRepository.save(entity);
	}
}
