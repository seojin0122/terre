package kr.terre.domain.evidence.model;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

/** 근거 첨부 파일을 저장소에 두는 포트. 구현은 infrastructure 가 맡는다(서버 디스크 또는 오브젝트 스토리지). */
public interface FileStore {

    /** 분석 중복 판정에 쓰는 실제 파일 지문. 파일 내용을 응답에 싣지 않는다. */
    String fingerprint(Path path) throws IOException;

	/**
	 * 파일을 기업별 폴더에 새 이름으로 저장한다(원래 이름은 DB 에 둔다).
	 *
	 * @return 저장 위치와 내용의 SHA-256 · 실제 크기
	 */
	Stored save(long orgId, String extension, InputStream content) throws IOException;

	/** 저장한 파일을 지운다. 없으면 아무것도 하지 않는다(DB 저장이 실패했을 때 남은 파일을 치울 때 쓴다). */
	void delete(String storagePath);

	/** 저장한 파일의 위치. 파일이 사라졌으면(또는 파일이 아니면) 빈 Optional 이다. */
	Optional<Path> find(String storagePath);

	/**
	 * 저장한 파일을 로컬에서 읽을 수 있게 연다.
	 *
	 * <p>키는 저장소 안의 상대 위치다(예: {@code "7/a1b2.pdf"}). 절대 경로나 저장소 밖을 가리키는 키,
	 * 파일이 없는 키는 빈 Optional 이다. 호출부가 경로를 직접 검사하지 않도록 이 한 곳에서 막는다.
	 *
	 * <p>오브젝트 스토리지 구현에서는 내려받은 사본을 주므로 다 쓰면 닫아야 한다.
	 */
	default Optional<LocalCopy> open(String storageKey) {
		throw new UnsupportedOperationException("open 을 아직 구현하지 않았습니다");
	}

	/** 저장한 파일의 위치 · 지문 · 크기 */
	record Stored(String storagePath, String sha256, long sizeBytes) {
	}

	/** 로컬에서 읽을 수 있게 준비된 파일. 내려받은 사본일 수 있어 다 쓰면 닫는다. */
	interface LocalCopy extends AutoCloseable {

		/** 읽을 수 있는 실제 파일 위치 */
		Path path();

		@Override
		void close();
	}
}
