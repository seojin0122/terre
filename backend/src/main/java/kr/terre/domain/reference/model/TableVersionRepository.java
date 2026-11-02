package kr.terre.domain.reference.model;

import java.util.List;

/** 대조표 버전(table_version) 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface TableVersionRepository {

    /**
     * 지금 활성(active) 상태인 대조표 버전 전체를 종류(kind)순으로 읽는다. ISIC5 연결(INDUSTRY_MAPPING)처럼
     * {@link CompanyTableKind}에 없는 별도 계열도 포함한다 — kind 로 거르지 않고 표에 있는 그대로 읽는다.
     */
    List<ActiveTableVersion> findAllActive();
}
