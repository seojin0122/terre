package kr.terre.domain.evidence.presentation;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.OffsetDateTime;
import kr.terre.domain.evidence.application.UploadService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 근거 파일 첨부 API(#60). 올린 뒤 받은 번호를 근거 입력의 uploadId 로 연결하고, 같은 번호로 내려받는다. */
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

	/** 첨부한 파일을 원래 이름과 형식으로 내려받는다. 저장 위치는 응답에 싣지 않는다. */
	@GetMapping("/{id}/file")
	public ResponseEntity<Resource> file(@CurrentActor Actor actor, @PathVariable("id") long id) {
		// 1) 권한을 확인하고 파일을 연다(없거나 볼 수 없으면 404)
		UploadService.Download download = uploadService.download(actor, id);
		try {
			// 2) 본문을 다 쓴 뒤에 사본을 놓아 주도록, 닫으면 함께 놓아 주는 스트림으로 감싼다.
			//    본문을 쓰는 것은 이 메서드가 끝난 뒤라 여기서 닫으면 너무 이르고,
			//    안 닫으면 그 사본이 영영 정리되지 않는다. 스프링은 성공 · 예외 · 클라이언트 중단
			//    어느 쪽이든 본문 스트림을 닫아 준다
			long length = Files.size(download.path());
			InputStream body = releasing(Files.newInputStream(download.path()), download);
			// 3) 한글 이름도 그대로 받도록 UTF-8 로 이름을 싣고, 파일 형식과 함께 내용을 돌려준다
			return ResponseEntity.ok()
					.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
							.filename(download.fileName(), StandardCharsets.UTF_8).build().toString())
					.contentType(mediaTypeOf(download.mime()))
					// 길이를 직접 싣는다. 없으면 브라우저 진행률과 이어받기가 안 된다
					.contentLength(length)
					.body(new InputStreamResource(body));
		} catch (IOException | RuntimeException e) {
			// 본문을 넘기기 전에 실패했으면 여기서 놓아 준다(스프링이 닫아 줄 스트림이 없다)
			download.close();
			if (e instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
		}
	}

	/** 닫으면 사본까지 놓아 주는 스트림. 스프링이 본문을 다 쓴 뒤 닫는다. */
	private static InputStream releasing(InputStream content, UploadService.Download download) {
		return new FilterInputStream(content) {

			@Override
			public void close() throws IOException {
				try {
					super.close();
				} finally {
					download.close();
				}
			}
		};
	}

	/** 저장된 형식. 비어 있거나 읽을 수 없으면 일반 파일(application/octet-stream)로 준다. */
	private static MediaType mediaTypeOf(String mime) {
		try {
			return mime == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(mime);
		} catch (IllegalArgumentException e) {
			return MediaType.APPLICATION_OCTET_STREAM;
		}
	}
}
