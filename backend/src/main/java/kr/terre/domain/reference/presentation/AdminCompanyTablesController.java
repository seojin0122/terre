package kr.terre.domain.reference.presentation;

import java.io.IOException;
import java.util.List;
import kr.terre.domain.reference.application.AdminCompanyTablesService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/tables")
public class AdminCompanyTablesController {
    private final AdminCompanyTablesService service;
    public record ActiveVersion(long active) {}

    @GetMapping
    public ResponseEntity<List<CompanyTableDetails>> list(@CurrentActor Actor actor) {
        return fresh(service.list(actor).stream().map(CompanyTableDetails::from).toList());
    }

    @PostMapping(value = "/company", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CompanyTableUploadDetails> upload(@CurrentActor Actor actor, @RequestParam("file") MultipartFile file,
            @RequestParam(name = "label", required = false) String label,
            @RequestParam(name = "apply", defaultValue = "false") boolean apply) {
        try (var input = file.getInputStream()) {
            return fresh(CompanyTableUploadDetails.from(service.upload(actor, input, file.getOriginalFilename(), file.getSize(), label, apply)));
        } catch (IOException e) { throw new CustomException(ErrorCode.COMPANY_TABLE_INVALID); }
    }

    @PostMapping("/{kind}/versions/{id}/activate")
    public ResponseEntity<ActiveVersion> activate(@CurrentActor Actor actor, @PathVariable("kind") String kind, @PathVariable("id") long id) {
        return fresh(new ActiveVersion(service.activate(actor, kind, id)));
    }

    private <T> ResponseEntity<T> fresh(T value) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value); }
}
