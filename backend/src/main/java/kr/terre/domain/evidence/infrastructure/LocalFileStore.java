package kr.terre.domain.evidence.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import kr.terre.TerreProperties;
import kr.terre.global.storage.FileStore;
import kr.terre.domain.evidence.model.UploadFileType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 근거 첨부 파일을 서버 디스크(terre.upload-dir, 컨테이너에서는 /data/uploads)에 두는 구현.
 * 기업마다 폴더를 나누고 파일 이름은 겹치지 않게 새로 짓는다(원래 이름은 DB 에 둔다).
 */
@Slf4j
@Component
@RequiredArgsConstructor
class LocalFileStore implements FileStore {

    @Override
    public String fingerprint(Path path) throws IOException {
        MessageDigest digest = sha256();
        try (InputStream in = Files.newInputStream(path)) {
            byte[] block = new byte[8192];
            long size = 0;
            int read;
            while ((read = in.read(block)) != -1) {
                size += read;
                if (size > UploadFileType.PDF_MAX_BYTES) throw new IOException("파일 크기 제한 초과");
                digest.update(block, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

	private final TerreProperties properties;

	@Override
	public Stored save(long orgId, String extension, InputStream content) throws IOException {
		// 1) 기업별 폴더를 만든다. 예: ./uploads/3
		Path dir = root().resolve(String.valueOf(orgId));
		Files.createDirectories(dir);
		// 2) 겹치지 않는 새 이름으로 내용을 옮겨 적으면서 SHA-256 을 함께 센다
		String name = UUID.randomUUID() + "." + extension;
		// DB 에는 서버 디스크 경로가 아니라 저장소 안의 상대 키를 남긴다(오브젝트 스토리지도 같은 값을 쓴다)
		String key = orgId + "/" + name;
		Path target = dir.resolve(name);
		MessageDigest digest = sha256();
		boolean created = false;
		try {
			long size;
			// 새 파일을 만든 경우에만 정리 권한을 갖는다. 이름이 겹쳐도 기존 파일은 덮어쓰거나 지우지 않는다.
			try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW,
					StandardOpenOption.WRITE)) {
				created = true;
				try (DigestInputStream in = new DigestInputStream(content, digest)) {
					size = in.transferTo(out);
				}
			}
			return new Stored(key, HexFormat.of().formatHex(digest.digest()), size);
		} catch (IOException | RuntimeException failure) {
			if (created) {
				try {
					Files.deleteIfExists(target);
				} catch (IOException | RuntimeException cleanupFailure) {
					// 정리 실패가 처음 발생한 복사 오류를 덮지 않게 한다.
					failure.addSuppressed(cleanupFailure);
					log.warn("실패한 첨부 파일을 지우지 못했습니다 path={}", target, cleanupFailure);
				}
			}
			throw failure;
		}
	}

	@Override
	public void delete(String storageKey) {
		try {
			Path path = resolve(storageKey).orElse(null);
			if (path != null) {
				Files.deleteIfExists(path);
			}
		} catch (IOException e) {
			// 지우지 못해도 요청 결과(실패)는 바꾸지 않는다. 남은 파일은 로그로 알 수 있게 한다
			log.warn("첨부 파일을 지우지 못했습니다 key={}", storageKey, e);
		}
	}

	/**
	 * 저장소 키를 실제 파일 위치로 바꾼다. 저장소 밖을 가리키거나 파일이 없으면 빈 값이다.
	 * 경로 조작 차단을 이 한 곳에 모아 둔다(호출부가 각자 검사하지 않게).
	 */
	private Optional<Path> resolve(String storageKey) {
		// 1) 키는 저장소 안의 상대 위치다. 빈 값 · 역슬래시 · 절대 경로는 받지 않는다
		//    (우리가 짓는 키는 "<기업번호>/<UUID>.<확장자>" 뿐이라 역슬래시가 들어갈 일이 없다)
		if (storageKey == null || storageKey.isBlank() || storageKey.indexOf('\\') >= 0
				|| storageKey.indexOf('\0') >= 0) {
			return Optional.empty();
		}
		try {
			Path root = root();
			Path relative = Path.of(storageKey);
			if (relative.isAbsolute()) {
				return Optional.empty();
			}
			// 2) ".." 를 정리한 뒤에도 저장소 안이어야 하고, 일반 파일이어야 한다
			Path path = root.resolve(relative).normalize();
			if (!path.startsWith(root) || !Files.isRegularFile(path)) {
				return Optional.empty();
			}
			// 3) 심볼릭 링크로 밖을 가리키는 것도 막는다(실제 경로로 한 번 더 본다)
			Path real = path.toRealPath();
			return real.startsWith(root.toRealPath()) ? Optional.of(real) : Optional.empty();
		} catch (IOException | InvalidPathException | SecurityException e) {
			// 열 수 없으면 "없는 것"으로 본다. 다른 기업 파일이 있는지 알려 주지 않는다
			return Optional.empty();
		}
	}

	private Path root() {
		return Path.of(properties.uploadDir()).toAbsolutePath().normalize();
	}

	@Override
	public Optional<LocalCopy> open(String storageKey) {
		return resolve(storageKey).map(real ->
			// 서버 디스크라 원본을 그대로 준다. 내려받은 사본이 아니므로 닫아도 지우지 않는다
			new LocalCopy() {

				@Override
				public Path path() {
					return real;
				}

				@Override
				public void close() {
					// 원본 파일이라 치울 것이 없다(오브젝트 스토리지 구현에서는 사본을 지운다)
				}
			});
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
