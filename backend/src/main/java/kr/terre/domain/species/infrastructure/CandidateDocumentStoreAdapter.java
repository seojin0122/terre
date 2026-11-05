package kr.terre.domain.species.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Optional;
import kr.terre.domain.species.model.CandidateDocumentStore;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.storage.AttachmentStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 권한 확인을 마친 후보의 첨부를 저장소에서 읽는다.
 *
 * <p>저장소 키로만 연다. 저장소 밖을 가리키는 키를 막는 일은 {@link AttachmentStore} 가 하므로 여기서
 * 경로를 따로 검사하지 않는다. 서버 디스크든 오브젝트 스토리지든 같은 코드로 읽는다.
 */
@Component
@RequiredArgsConstructor
public class CandidateDocumentStoreAdapter implements CandidateDocumentStore {

	/** 한 번에 메모리로 읽어 응답에 싣는 상한. 넘으면 첨부로 주지 않는다. */
	public static final int MAX_BYTES = 30 * 1024 * 1024;

	private final AttachmentStore files;

	@Override
	public Optional<Document> read(String storageKey) {
		// 1) 받을 수 있는 확장자인지 키 이름으로 먼저 본다(저장소를 건드리기 전에 거른다)
		String extension = extensionOf(storageKey);
		if (extension == null) {
			return Optional.empty();
		}
		// 2) 저장소가 열어 준 파일만 읽는다
		Optional<AttachmentStore.LocalCopy> opened = files.open(storageKey);
		if (opened.isEmpty()) {
			return Optional.empty();
		}
		try (AttachmentStore.LocalCopy copy = opened.get(); InputStream in = Files.newInputStream(copy.path())) {
			// 3) 상한보다 한 바이트 더 읽어 초과를 가려낸다. 빈 파일도 첨부로 주지 않는다
			byte[] content = in.readNBytes(MAX_BYTES + 1);
			return content.length == 0 || content.length > MAX_BYTES
					? Optional.empty()
					: Optional.of(new Document(content, extension));
		} catch (IOException e) {
			throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
		}
	}

	/** 키가 가리키는 파일의 확장자. 후보 첨부로 받을 수 있는 것만 돌려주고 아니면 null. */
	private static String extensionOf(String storageKey) {
		if (storageKey == null || storageKey.isBlank()) {
			return null;
		}
		String name = storageKey.substring(storageKey.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
		if (name.endsWith(".pdf")) {
			return "pdf";
		}
		return name.endsWith(".docx") ? "docx" : null;
	}
}
