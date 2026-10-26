package kr.terre.domain.reference.infrastructure.repository;

import java.util.List;
import kr.terre.domain.reference.infrastructure.entity.IndustryEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 업종 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndustryJpaRepository extends JpaRepository<IndustryEntity, String> {

	/**
	 * 분류 체계가 KSIC11 인 업종 가운데, 업종 코드가 검색어로 시작하거나 업종 이름 · 연결된 국제 업종의 한글 이름에
	 * 검색어가 들어 있거나 국제 업종의 영문 이름에 검색어(소문자)가 들어 있는 것을 코드순으로 찾는다.
	 * KSIC 선택 화면용이라 다른 분류 체계(기본값 BASIC)는 어떤 검색어로도 뺀다. 분류 조건은 아래 OR 조건 전체를 괄호로 묶어 AND 로 잇는다.
	 * 검색어는 LIKE 용으로 미리 바꿔 넘긴다(느낌표가 이스케이프 문자). Pageable 로 개수를 제한한다.
	 */
	@Query("""
			select i from IndustryEntity i
			where i.scheme = 'KSIC11'
			  and (i.code like concat(:keyword, '%') escape '!'
			       or i.name like concat('%', :keyword, '%') escape '!'
			       or exists (
			           select 1 from IndustryIsicEntity l, IsicEntity s
			           where l.id.industryCode = i.code and s.code = l.id.isicCode
			             and (s.nameKo like concat('%', :keyword, '%') escape '!'
			                  or lower(s.nameEn) like concat('%', :lowerKeyword, '%') escape '!')))
			order by i.code
			""")
	List<IndustryEntity> search(@Param("keyword") String keyword, @Param("lowerKeyword") String lowerKeyword,
			Pageable pageable);
}
