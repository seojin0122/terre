package kr.terre.domain.reference.presentation;

import java.io.IOException;
import java.util.List;
import kr.terre.domain.reference.application.AdminIndustryMappingService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 관리자의 연계 파일 검증·적용·이력·활성화. 권한과 적용 판단은 application에 위임한다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/isic5-mappings")
public class AdminIndustryMappingController {
    private final AdminIndustryMappingService service;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public IndustryMappingUploadDetails upload(@CurrentActor Actor actor, @RequestParam("file") MultipartFile file,
            @RequestParam(name = "label", required = false) String label,
            @RequestParam(name = "apply", defaultValue = "false") boolean apply) {
        try (var input = file.getInputStream()) {
            return IndustryMappingUploadDetails.from(service.upload(actor, input, file.getOriginalFilename(),
                    file.getSize(), label, apply));
        } catch (IOException e) {
            throw new CustomException(ErrorCode.INDUSTRY_MAPPING_INVALID);
        }
    }

    @GetMapping("/versions")
    public List<IndustryMappingVersionDetails> versions(@CurrentActor Actor actor) {
        return service.versions(actor).stream().map(IndustryMappingVersionDetails::from).toList();
    }

    @PostMapping("/{id}/activate")
    public IndustryMappingVersionDetails activate(@CurrentActor Actor actor, @PathVariable("id") long id) {
        return IndustryMappingVersionDetails.from(service.activate(actor, id));
    }
}
