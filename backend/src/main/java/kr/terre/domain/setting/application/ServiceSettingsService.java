package kr.terre.domain.setting.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import kr.terre.domain.setting.model.FreeIssuePolicy;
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
    public record View(boolean paywallEnabled,List<String> freeIssueGroups,int freeIssueLimit,Map<String,List<String>> speciesFieldsByRole,
                       List<SpeciesDisplaySettings.Field> availableSpeciesFields,String status) {}

    public View get(Actor actor) {
        requireAdmin(actor);
        var selection=species.current();
        var policy=FreeIssuePolicy.read(settings.get("plan.paywall_enabled"),settings.get("plan.free.issue_groups"),settings.get("plan.free.issue_limit"));
        boolean valid=selection.valid() && policy.valid();
        return new View(policy.paywallEnabled(),policy.freeIssueGroups(),policy.freeIssueLimit(),selection.speciesFieldsByRole(),selection.availableSpeciesFields(),
                valid?"AVAILABLE":"INVALID");
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View update(Actor actor,Boolean enabled,List<String> groups,BigDecimal limit,Map<String,List<String>> roles) {
        requireAdmin(actor);
        FreeIssuePolicy policy;
        try { policy=FreeIssuePolicy.validated(enabled,groups,limit); }
        catch(IllegalArgumentException ex) { throw new CustomException(ErrorCode.INVALID_REQUEST,ex.getMessage()); }
        var selection=species.validate(roles);
        Map<String,String> values=new LinkedHashMap<>();
        values.put("plan.paywall_enabled",Boolean.toString(policy.paywallEnabled()));
        values.put("plan.free.issue_groups",String.join(",",policy.freeIssueGroups()));
        values.put("plan.free.issue_limit",Integer.toString(policy.freeIssueLimit()));
        for (String role:SpeciesDisplaySettings.ROLES)
            values.put(SpeciesDisplaySettings.key(role),json.writeValueAsString(selection.speciesFieldsByRole().get(role)));
        repository.upsertAll(values);
        return new View(policy.paywallEnabled(),policy.freeIssueGroups(),policy.freeIssueLimit(),selection.speciesFieldsByRole(),selection.availableSpeciesFields(),"AVAILABLE");
    }
    private void requireAdmin(Actor actor) {
        if (actor==null || actor.role()==null || !actor.role().name().equals("ADMIN")) throw new CustomException(ErrorCode.FORBIDDEN);
    }
}
