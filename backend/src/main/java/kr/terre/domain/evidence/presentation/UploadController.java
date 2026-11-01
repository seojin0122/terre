package kr.terre.domain.evidence.presentation;

import java.time.OffsetDateTime;
import kr.terre.domain.evidence.application.UploadService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 근거 파일 첨부 API(#60). 올린 뒤 받은 번호를 근거 입력의 uploadId 로 연결한다. */
@RestController
@RequestMapping("/api/v1/uploads")
@RequiredArgsConstructor
public class UploadController {

	private final UploadService uploadService;

	/**
	 * POST /uploads 응답. frontend/src/lib/api.ts 의 UploadedFile 과 같다(uploadedAt 은 더 준다).
	 *
	 * @param id 근거 입력의 uploadId 로 쓸 번호
	 */
	public record UploadResponse(long id, String fileName, long sizeBytes, OffsetDateTime uploadedAt) {
	}

	/** 파일 하나를 올린다(multipart, 필드 이름 file). 201 과 올린 파일 정보를 돌려준다. */
	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public UploadResponse upload(@CurrentActor Actor actor,
			@RequestParam(name = "file", required = false) MultipartFile file) {
		// 1) 파일 칸이 없으면 400
		if (file == null) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "올릴 파일을 골라 주세요.");
		}
		// 2) 저장하고 3) 응답 DTO 로 바꿔 돌려준다
		UploadService.Uploaded saved = uploadService.upload(actor, file.getOriginalFilename(), file.getSize(), file);
		return new UploadResponse(saved.id(), saved.fileName(), saved.sizeBytes(), saved.uploadedAt());
	}
}
