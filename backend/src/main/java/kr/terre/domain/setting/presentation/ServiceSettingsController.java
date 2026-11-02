package kr.terre.domain.setting.presentation;

import java.util.List;
import java.util.Map;
import kr.terre.domain.setting.application.ServiceSettingsService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/service-settings")
@RequiredArgsConstructor
public class ServiceSettingsController {
    private final ServiceSettingsService service;
    public record Update(Boolean speciesFreeAccess,Map<String,List<String>> speciesFieldsByRole) {}
    public record Field(String key,String label) {}
    public record View(boolean speciesFreeAccess,Map<String,List<String>> speciesFieldsByRole,List<Field> availableSpeciesFields,String status) {
        static View from(ServiceSettingsService.View v) {
            return new View(v.speciesFreeAccess(),v.speciesFieldsByRole(),
                    v.availableSpeciesFields().stream().map(f -> new Field(f.key(),f.label())).toList(),v.status());
        }
    }
    @GetMapping public ResponseEntity<View> get(@CurrentActor Actor actor) { return fresh(service.get(actor)); }
    @PutMapping public ResponseEntity<View> update(@CurrentActor Actor actor,@RequestBody(required=false) Update body) {
        if (body==null) throw new CustomException(ErrorCode.INVALID_REQUEST);
        return fresh(service.update(actor,body.speciesFreeAccess(),body.speciesFieldsByRole()));
    }
    private ResponseEntity<View> fresh(ServiceSettingsService.View v) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(View.from(v));
    }
}
