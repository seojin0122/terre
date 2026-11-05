package kr.terre.global.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;

/** 근거 첨부 파일을 저장소에 두는 포트. 구현은 infrastructure 가 맡는다(서버 디스크 또는 오브젝트 스토리지). */
public interface AttachmentStore {

	/**
	 * 지문을 셀 때 읽는 최대 크기. 첨부로 받을 수 있는 가장 큰 파일(PDF 500MiB)과 맞춘다.
	 *
	 * <p>포트에 두는 까닭은 구현마다 다르면 안 되기 때문이다. 상한을 넘으면 호출부가 그 파일을
	 * "없음"으로 처리하므로, 상한이 엇갈리면 같은 파일이 저장소 종류에 따라 분석되거나 안 된다.
	 */
	long MAX_FINGERPRINT_BYTES = 500L * 1024 * 1024;

	/**
	 * 분석 중복 판정에 쓰는 실제 파일 지문. 파일 내용을 응답에 싣지 않는다.
	 *
	 * <p>어느 구현이든 {@link #MAX_FINGERPRINT_BYTES} 까지만 읽고, 넘으면 IOException 이다.
	 */
	String fingerprint(Path path) throws IOException;

	/**
	 * 파일을 기업별 폴더에 새 이름으로 저장한다(원래 이름은 DB 에 둔다).
	 *
	 * @return 저장소 키와 내용의 SHA-256 · 실제 크기
	 */
	Stored save(long orgId, String extension, InputStream content) throws IOException;

	/** 저장한 파일을 지운다. 없으면 아무것도 하지 않는다(DB 저장이 실패했을 때 남은 파일을 치울 때 쓴다). */
	void delete(String storageKey);

	/**
	 * 저장한 파일을 로컬에서 읽을 수 있게 연다.
	 *
	 * <p>키는 저장소 안의 상대 위치다(예: {@code "7/a1b2.pdf"}). 절대 경로나 저장소 밖을 가리키는 키,
	 * 파일이 없는 키는 빈 Optional 이다. 호출부가 경로를 직접 검사하지 않도록 이 한 곳에서 막는다.
	 *
	 * <p>돌려주는 사본의 수거는 구현이 맡는다. {@code close()} 는 "다 썼다"는 표시일 뿐이고,
	 * 닫는다고 파일이 곧바로 사라진다고 가정하면 안 된다(서버 디스크는 원본이라 지우지 않고,
	 * 오브젝트 스토리지는 캐시라 용량 정리가 수거한다).
	 */
	Optional<LocalCopy> open(String storageKey);

	/**
	 * 저장한 파일의 키 · 지문 · 크기.
	 *
	 * @param storagePath 저장소 안의 상대 키(예: {@code "7/a1b2.pdf"}). 서버 디스크 경로가 아니다
	 */
	record Stored(String storagePath, String sha256, long sizeBytes) {
	}

	/**
	 * 로컬에서 읽을 수 있게 준비된 파일.
	 *
	 * <p>다 쓰면 닫는다. 지금 두 구현 모두 {@code close()} 가 하는 일이 없지만(원본이거나 캐시라서),
	 * 요청마다 임시 파일을 만드는 구현이 생길 수 있어 호출부는 닫는 쪽으로 쓴다.
	 */
	interface LocalCopy extends AutoCloseable {

		/** 읽을 수 있는 실제 파일 위치 */
		Path path();

		@Override
		void close();
	}
}
