package kr.terre.domain.setting.infrastructure.repository;

import kr.terre.domain.setting.infrastructure.entity.AppSettingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 기준 숫자 설정 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface AppSettingJpaRepository extends JpaRepository<AppSettingEntity, String> {
}
