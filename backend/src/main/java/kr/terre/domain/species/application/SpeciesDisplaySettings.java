package kr.terre.domain.species.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.species.model.SpeciesDisplayRepository;
import kr.terre.domain.species.model.SpeciesDisplaySelection;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class SpeciesDisplaySettings {
    public static final List<String> ROLES = List.of("CORP", "CONSULTANT", "ADMIN");
    private final SpeciesDisplayRepository repository;
    private final Settings settings;
    private final ObjectMapper json;

    public record Field(String key, String label) {}
    public record View(Map<String,List<String>> speciesFieldsByRole, List<Field> availableSpeciesFields, boolean valid) {}

    private List<SpeciesDisplaySelection.Field> catalog() {
        var fields = new ArrayList<>(SpeciesDisplaySelection.BASE);
        fields.addAll(repository.availableFields());
        return List.copyOf(fields);
    }
    public View current() {
        var available = catalog();
        Map<String,List<String>> roles = new LinkedHashMap<>();
        boolean valid = true;
        for (String role : ROLES) {
            var selection = selected(settings.get(key(role)), available);
            roles.put(role, selection.selected()); valid &= selection.valid();
        }
        return view(roles,available,valid);
    }
    public View validate(Map<String,List<String>> roles) {
        var available = catalog();
        if (roles == null || !roles.keySet().equals(Set.copyOf(ROLES))) throw bad();
        Map<String,List<String>> validated = new LinkedHashMap<>();
        try { for (String role : ROLES) validated.put(role,SpeciesDisplaySelection.validate(roles.get(role),available)); }
        catch (IllegalArgumentException ex) { throw bad(); }
        return view(validated,available,true);
    }
    SpeciesDisplaySelection selection(String role) { return selected(settings.get(key(role)),catalog()); }
    private SpeciesDisplaySelection selected(String raw, List<SpeciesDisplaySelection.Field> available) {
        if (raw == null) return new SpeciesDisplaySelection(SpeciesDisplaySelection.DEFAULT,available,true);
        try {
            var node = json.readTree(raw);
            if (!node.isArray()) throw new IllegalArgumentException();
            List<String> fields = new ArrayList<>();
            for (var item : node) {
                if (!item.isString()) throw new IllegalArgumentException();
                fields.add(item.asString());
            }
            return new SpeciesDisplaySelection(SpeciesDisplaySelection.validate(fields,available),available,true);
        } catch (RuntimeException ex) { return new SpeciesDisplaySelection(List.of(),available,false); }
    }
    private View view(Map<String,List<String>> roles,List<SpeciesDisplaySelection.Field> available,boolean valid) {
        return new View(Map.copyOf(roles),available.stream().map(f -> new Field(f.key(),f.label())).toList(),valid);
    }
    public static String key(String role) { return "species.display_fields."+role; }
    private CustomException bad() { return new CustomException(ErrorCode.INVALID_REQUEST,"역할별 표시 항목을 허용 목록에서 골라 주세요."); }
}
