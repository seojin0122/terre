package kr.terre.domain.reference.infrastructure.repository;

import java.util.Collection;
import java.util.List;
import kr.terre.domain.reference.infrastructure.entity.IndustryIsicEntity;
import kr.terre.domain.reference.infrastructure.entity.IndustryIsicId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 업종-국제 업종 연결 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IndustryIsicJpaRepository extends JpaRepository<IndustryIsicEntity, IndustryIsicId> {

	/** 여러 업종 코드에 연결된 국제 업종 줄을 한 번에 읽는다. */
	List<IndustryIsicEntity> findByIdIndustryCodeIn(Collection<String> industryCodes);
}
