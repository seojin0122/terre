package kr.terre.domain.region.presentation;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Map;

/** 표시 설정에서 허용한 항목만 카드의 JSON 필드로 반환한다. */
public record SpeciesCardResponse(@JsonValue Map<String,String> fields) {}
