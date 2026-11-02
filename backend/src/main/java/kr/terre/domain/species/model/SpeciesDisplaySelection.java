package kr.terre.domain.species.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 보관된 원본 전체가 아니라 관리자가 고른 공개 분류 항목만 투영한다. */
public record SpeciesDisplaySelection(List<String> selected, List<Field> available, boolean valid) {
    public static final List<String> DEFAULT = List.of("ktsn", "koreanName", "scientificName", "taxonGroup");
    public static final List<Field> BASE = List.of(new Field("ktsn", "종 번호"), new Field("koreanName", "국명"),
            new Field("scientificName", "학명"), new Field("taxonGroup", "분류군"));
    public record Field(String key, String label) {}

    public SpeciesDisplaySelection {
        available = List.copyOf(available);
        selected = valid ? validate(selected,available) : List.of();
    }

    public static List<String> validate(List<String> fields, List<Field> available) {
        Set<String> allowed = available.stream().map(Field::key).collect(Collectors.toSet());
        if (fields == null || fields.size() > allowed.size() || fields.stream().anyMatch(k -> k == null || !allowed.contains(k))
                || fields.stream().distinct().count() != fields.size()) {
            throw new IllegalArgumentException("표시할 종 정보 항목을 목록에서 골라 주세요.");
        }
        return List.copyOf(fields);
    }

    public RegionSpecies.VisibleCard project(RegionSpecies.Card original, RegionSpecies.VisibleCard legacy, boolean includeFields) {
        if (!valid || legacy.fields().isEmpty()) return new RegionSpecies.VisibleCard(Map.of());
        Map<String,Object> result = new LinkedHashMap<>(legacy.fields());
        DEFAULT.stream().filter(key -> !selected.contains(key)).forEach(result::remove);
        if (includeFields) {
            Map<String,String> basic = new LinkedHashMap<>();
            basic.put("ktsn", original.ktsn()); basic.put("koreanName", original.koreanName());
            basic.put("scientificName", original.scientificName()); basic.put("taxonGroup", original.taxonGroup());
            Map<String,String> labels = available.stream().collect(Collectors.toMap(Field::key, Field::label));
            List<Map<String,String>> projected = new ArrayList<>();
            for (String key : selected) {
                // 이전 카드 정책에서 숨긴 기본 항목을 새 표시 목록으로 되살리지 않는다.
                if (DEFAULT.contains(key) && !legacy.fields().containsKey(key)) continue;
                if (!DEFAULT.contains(key) && !original.sourceFields().containsKey(key)) continue;
                Map<String,String> field = new LinkedHashMap<>();
                field.put("key", key); field.put("label", labels.get(key));
                field.put("value", DEFAULT.contains(key) ? basic.get(key) : original.sourceFields().get(key));
                projected.add(Collections.unmodifiableMap(field));
            }
            result.put("displayFields", List.copyOf(projected));
        }
        return new RegionSpecies.VisibleCard(Collections.unmodifiableMap(result));
    }
}
