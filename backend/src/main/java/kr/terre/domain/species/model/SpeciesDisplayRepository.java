package kr.terre.domain.species.model;

import java.util.List;

/** 원본 셀 값이 아닌 공개 가능한 분류 열의 정의만 읽는다. */
public interface SpeciesDisplayRepository {
    List<SpeciesDisplaySelection.Field> availableFields();
}
