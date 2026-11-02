package kr.terre.domain.setting.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.setting.model.ServiceSettingsRepository;
import kr.terre.domain.species.application.SpeciesDisplaySettings;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class ServiceSettingsService {
    private final ServiceSettingsRepository repository;
    private final Settings settings;
    private final SpeciesDisplaySettings species;
    private final ObjectMapper json;
    public record View(boolean speciesFreeAccess, Map<String,List<String>> speciesFieldsByRole,
                       List<SpeciesDisplaySettings.Field> availableSpeciesFields,String status) {}

    public View get(Actor actor) {
        requireAdmin(actor);
        var selection=species.current(); String free=settings.get("species.free_access");
        boolean valid=selection.valid() && (free==null || free.equals("true") || free.equals("false"));
        return new View(free==null || free.equals("true"),selection.speciesFieldsByRole(),selection.availableSpeciesFields(),
                valid?"AVAILABLE":"INVALID");
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View update(Actor actor,Boolean free,Map<String,List<String>> roles) {
        requireAdmin(actor);
        if (free==null) throw new CustomException(ErrorCode.INVALID_REQUEST);
        var selection=species.validate(roles);
        Map<String,String> values=new LinkedHashMap<>();
        values.put("species.free_access",free.toString());
        for (String role:SpeciesDisplaySettings.ROLES)
            values.put(SpeciesDisplaySettings.key(role),json.writeValueAsString(selection.speciesFieldsByRole().get(role)));
        repository.upsertAll(values);
        return new View(free,selection.speciesFieldsByRole(),selection.availableSpeciesFields(),"AVAILABLE");
    }
    private void requireAdmin(Actor actor) {
        if (actor==null || actor.role()==null || !actor.role().name().equals("ADMIN")) throw new CustomException(ErrorCode.FORBIDDEN);
    }
}
