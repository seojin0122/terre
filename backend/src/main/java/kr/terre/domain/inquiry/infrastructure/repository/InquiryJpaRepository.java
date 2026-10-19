package kr.terre.domain.inquiry.infrastructure.repository;

import kr.terre.domain.inquiry.infrastructure.entity.InquiryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 프로젝트 문의 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface InquiryJpaRepository extends JpaRepository<InquiryEntity, Long> {
}
