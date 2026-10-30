package kr.terre.domain.disclosure.infrastructure.repository;

import kr.terre.domain.disclosure.infrastructure.entity.FrameworkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/** 공시 기준 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface FrameworkJpaRepository extends JpaRepository<FrameworkEntity, String> {

	/**
	 * INSERT 만 한다. 기본키(code)를 직접 정하는 엔티티는 save 가 merge(있으면 UPDATE)라서,
	 * 등록이 기존 값을 덮지 않도록 같은 코드가 있으면 기본키 위반으로 실패하게 한다.
	 */
	@Transactional
	@Modifying
	@Query(value = "insert into framework (code, name, version, sort) values (:code, :name, :version, :sort)",
			nativeQuery = true)
	void insertOnly(@Param("code") String code, @Param("name") String name, @Param("version") String version,
			@Param("sort") int sort);
}
