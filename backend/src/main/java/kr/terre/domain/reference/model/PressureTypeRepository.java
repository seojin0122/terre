package kr.terre.domain.reference.model;

import java.util.List;

/** 압력 종류 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface PressureTypeRepository {

    /** 압력 종류 전체를 정렬 순서(sort)대로 돌려준다. */
    List<PressureType> findAllOrderedBySort();
}
