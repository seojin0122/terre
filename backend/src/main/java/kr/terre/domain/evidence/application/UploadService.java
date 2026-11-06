package kr.terre.domain.evidence.application;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.domain.evidence.model.UploadFileType;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;

/**
 * 근거 파일 첨부. 파일은 서버 저장소에만 두고, 근거 입력(PUT /report/items/{id}/evidence)에서 uploadId 로 연결한다.
 * 파일 내용을 읽어 근거를 찾지는 않는다(기업이 근거항목에 직접 연결한다). 올린 기업과 직원만 내려받을 수 있다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadService {

	// 파일 이름 칸(upload.file_name)의 최대 길이
	private static final int MAX_FILE_NAME = 300;

	// 첨부 파일 표 저장소 포트
	private final UploadRepository uploadRepository;
	// 파일을 디스크에 두는 포트
	private final AttachmentStore fileStore;
	private final MaterialAccessService materialAccess;

	/** 올린 결과: 번호 · 원래 파일 이름 · 크기 · 올린 시각 */
	public record Uploaded(long id, String fileName, long sizeBytes, OffsetDateTime uploadedAt) {
	}

	/**
	 * 내려받을 파일: 저장소가 열어 준 사본(응답으로 내보내지 않는다) · 원래 파일 이름 · 파일 형식.
	 *
	 * <p>다 쓰면 닫아야 한다. 오브젝트 저장에서는 캐시 사본이라, 닫기 전까지는 용량 정리가 건드리지
	 * 않는다. 닫지 않으면 그 사본이 영영 정리되지 않는다.
	 */
	public record Download(AttachmentStore.LocalCopy file, String fileName, String mime) implements AutoCloseable {

		/** 읽을 수 있는 실제 파일 위치 */
		public Path path() {
			return file.path();
		}

		@Override
		public void close() {
			file.close();
		}
	}

	/**
	 * 첨부 파일을 내려받는다. 기업 담당자는 자기 기업 파일만, 컨설턴트 · 관리자는 모든 기업 파일을 받을 수 있다.
	 * 없는 번호 · 다른 기업 파일 · 디스크에서 사라진 파일은 구분하지 않고 404 다(다른 기업 파일이 있는지 알려 주지 않는다).
	 */
	public Download download(Actor actor, long uploadId) {
		materialAccess.checkUploadRead(actor, uploadId);
		// 1) 표에서 찾고, 볼 수 있는 기업의 파일인지 본다
		UploadRepository.StoredUpload upload = uploadRepository.find(uploadId)
				.filter(found -> canSee(actor, found.orgId()))
				.orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
		// 2) 저장소에 파일이 남아 있어야 한다. 키로만 열어 호출부가 경로를 다루지 않게 한다
		AttachmentStore.LocalCopy file = fileStore.open(upload.storagePath())
				.orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
		// 3) 사본과 원래 이름 · 형식을 돌려준다. 닫는 책임은 받는 쪽에 있다
		//    (컨트롤러는 응답을 다 보낸 뒤, 분석은 다 쓴 뒤 닫는다)
		return new Download(file, upload.fileName(), upload.mime());
	}

	/** 기업 담당자는 자기 기업 것만, 직원(컨설턴트 · 관리자)은 모든 기업 것을 볼 수 있다. */
	private static boolean canSee(Actor actor, long orgId) {
		return actor.role() != MemberRole.CORP || (actor.orgId() != null && actor.orgId() == orgId);
	}

	/**
	 * 파일을 받아 저장한다. 기업 담당자(소속 기업 있음)만 올릴 수 있다.
	 * 파일을 저장한 뒤 표에 넣다가 실패하면 저장한 파일을 지워, 표에 없는 파일이 남지 않게 한다.
	 *
	 * @param originalName 올린 파일 이름(폴더 부분은 버린다)
	 * @param sizeBytes    올린 파일 크기
	 * @param content      파일 내용(앞부분 확인과 저장에 두 번 연다)
	 */
	public Uploaded upload(Actor actor, String originalName, long sizeBytes, InputStreamSource content) {
		Prepared prepared = stage(actor, originalName, sizeBytes, content);
		try {
			return persist(actor, prepared);
		} catch (RuntimeException e) {
			discard(prepared);
			throw e;
		}
	}

	/** 원본 전송은 DB 트랜잭션 밖에서 끝내고 신규 등록과 같은 파일 검사를 재사용한다. */
	Prepared stage(Actor actor, String originalName, long sizeBytes, InputStreamSource content) {
		// 1) 기업 담당자이면서 소속 기업이 있어야 한다
		if (actor.role() != MemberRole.CORP || actor.orgId() == null) {
			throw new CustomException(ErrorCode.FORBIDDEN, "기업 담당자만 근거 파일을 올릴 수 있습니다.");
		}
		// 2) 빈 파일은 받지 않고, 시험 상한을 넘으면 413
		if (sizeBytes <= 0) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "빈 파일은 올릴 수 없습니다.");
		}
		String fileName = fileNameOf(originalName);
		String extension = UploadFileType.extension(fileName);
		long maxBytes = extension.equals("pdf") ? UploadFileType.PDF_MAX_BYTES : UploadFileType.MAX_BYTES;
		if (sizeBytes > maxBytes) {
			throw new CustomException(ErrorCode.UPLOAD_TOO_LARGE);
		}
		// 3) 파일 이름에서 폴더 부분을 버리고, 받을 수 있는 확장자인지 본다(아니면 415)
		String mime = UploadFileType.mimeOf(extension).orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_TYPE_INVALID));
		// 4) 파일 앞부분이 확장자와 맞는지 본다(이름만 바꾼 다른 파일은 415)
		if (!UploadFileType.contentMatches(extension, head(content))) {
			throw new CustomException(ErrorCode.UPLOAD_TYPE_INVALID, "파일 내용이 확장자와 맞지 않습니다.");
		}
		// 5) 기업별 폴더에 새 이름으로 저장한다
		AttachmentStore.Stored stored = store(actor.orgId(), extension, content);
		Prepared prepared = new Prepared(fileName, mime, stored);
		if (stored.sizeBytes() <= 0 || stored.sizeBytes() > maxBytes) {
			discard(prepared);
			throw new CustomException(stored.sizeBytes() <= 0 ? ErrorCode.INVALID_REQUEST : ErrorCode.UPLOAD_TOO_LARGE);
		}
		return prepared;
	}

	Uploaded persist(Actor actor, Prepared prepared) {
		var stored = prepared.stored();
		UploadRepository.Saved saved = uploadRepository.insert(actor.orgId(), prepared.fileName(), prepared.mime(),
				stored.sizeBytes(), stored.storagePath(), actor.memberId(), stored.sha256());
		return new Uploaded(saved.id(), prepared.fileName(), stored.sizeBytes(), saved.uploadedAt());
	}

	void discard(Prepared prepared) {
		try { fileStore.delete(prepared.stored().storagePath()); }
		catch (RuntimeException cleanupFailure) { log.warn("실패한 신규 첨부 파일 정리 실패"); }
	}

	record Prepared(String fileName, String mime, AttachmentStore.Stored stored) {}

	/** 폴더 부분을 뺀 파일 이름. 이름이 없으면 "file", 너무 길면 400 */
	private static String fileNameOf(String originalName) {
		// 1) 마지막 / 또는 \ 뒤만 남긴다(경로 문자로 저장 위치를 바꿀 수 없게). 예: "C:\\a\\근거.pdf" → "근거.pdf"
		String path = originalName == null ? "" : originalName.replace('\\', '/');
		String name = path.substring(path.lastIndexOf('/') + 1).trim();
		if (name.isEmpty()) {
			name = "file";
		}
		// 2) 표의 칸 길이를 넘으면 400
		if (name.length() > MAX_FILE_NAME) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "파일 이름은 300자 이하여야 합니다.");
		}
		return name;
	}

	/** 파일 앞 8바이트(형식 확인용) */
	private static byte[] head(InputStreamSource content) {
		try (InputStream in = content.getInputStream()) {
			return in.readNBytes(8);
		} catch (IOException e) {
			throw new UncheckedIOException("올린 파일을 읽지 못했습니다", e);
		}
	}

	/** 파일을 저장소에 둔다 */
	private AttachmentStore.Stored store(long orgId, String extension, InputStreamSource content) {
		try (InputStream in = content.getInputStream()) {
			return fileStore.save(orgId, extension, in);
		} catch (IOException e) {
			throw new UncheckedIOException("올린 파일을 저장하지 못했습니다", e);
		}
	}
}
