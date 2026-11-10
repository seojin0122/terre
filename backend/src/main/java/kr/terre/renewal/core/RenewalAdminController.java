package kr.terre.renewal.core;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import kr.terre.domain.disclosure.presentation.AdminFrameworkController;
import kr.terre.domain.disclosure.presentation.AdminFrameworkRequest;
import kr.terre.domain.disclosure.presentation.AdminFrameworkUpdateRequest;
import kr.terre.domain.reference.presentation.AdminCompanyTablesController;
import kr.terre.domain.reference.presentation.AdminIndustryMappingController;
import kr.terre.domain.setting.presentation.ServiceSettingsController;
import kr.terre.renewal.admin.ReferenceStatusService;
import kr.terre.renewal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 기준표를 별도 복제하지 않고 기존 검증·버전·롤백 서비스를 재사용한다. */
@RestController
@RequestMapping("/api/v1/renewal/admin")
@RequiredArgsConstructor
public class RenewalAdminController {
    private final CurrentUser current;
    private final JdbcTemplate db;
    private final AdminCompanyTablesController tables;
    private final AdminIndustryMappingController mappings;
    private final AdminFrameworkController frameworks;
    private final ServiceSettingsController settings;
    private final ReferenceStatusService status;

    @GetMapping("/tables") public Object tables() { return tables.list(current.actor().toNative()).getBody(); }
    @PostMapping(value="/tables/company",consumes="multipart/form-data")
    public Object upload(@RequestParam MultipartFile file,@RequestParam(required=false) String label,@RequestParam(defaultValue="false") boolean apply) {
        return tables.upload(current.actor().toNative(),file,label,apply).getBody();
    }
    @PostMapping("/tables/{kind}/versions/{id}/activate")
    public Object activate(@PathVariable String kind,@PathVariable long id) { return tables.activate(current.actor().toNative(),kind,id).getBody(); }
    @PostMapping(value="/isic5-mappings",consumes="multipart/form-data")
    public Object mappingUpload(@RequestParam MultipartFile file,@RequestParam(required=false) String label,@RequestParam(defaultValue="false") boolean apply) { return mappings.upload(current.actor().toNative(),file,label,apply); }
    @GetMapping("/isic5-mappings/versions") public Object versions() { return mappings.versions(current.actor().toNative()); }
    @PostMapping("/isic5-mappings/{id}/activate") public Object mappingActivate(@PathVariable long id) { return mappings.activate(current.actor().toNative(),id); }
    @GetMapping("/service-settings") public Object settings() { return settings.get(current.actor().toNative()).getBody(); }
    @PutMapping("/service-settings") public Object settingsUpdate(@RequestBody ServiceSettingsController.Update body) { return settings.update(current.actor().toNative(),body).getBody(); }
    @GetMapping("/reference-status") public Object referenceStatus() { return status.list(); }
    @GetMapping("/frameworks") public List<Map<String,Object>> frameworkList() {
        return db.queryForList("SELECT f.code,f.name,f.version,f.sort,count(i.id) AS \"indicatorCount\" FROM framework f LEFT JOIN indicator i ON i.framework_code=f.code AND i.active GROUP BY f.code,f.name,f.version,f.sort ORDER BY f.sort,f.code");
    }
    @PostMapping("/frameworks") public Object frameworkCreate(@Valid @RequestBody AdminFrameworkRequest body) { return frameworks.register(body); }
    @PutMapping("/frameworks/{code}") public Object frameworkUpdate(@PathVariable String code,@Valid @RequestBody AdminFrameworkUpdateRequest body) { return frameworks.update(code,body); }
}
