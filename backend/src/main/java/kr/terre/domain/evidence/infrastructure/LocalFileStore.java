package kr.terre.domain.evidence.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import kr.terre.TerreProperties;
import kr.terre.domain.evidence.model.FileStore;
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
		Path dir = Path.of(properties.uploadDir()).toAbsolutePath().normalize().resolve(String.valueOf(orgId));
		Files.createDirectories(dir);
		// 2) 겹치지 않는 새 이름으로 내용을 옮겨 적으면서 SHA-256 을 함께 센다
		Path target = dir.resolve(UUID.randomUUID() + "." + extension);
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
			return new Stored(target.toString(), HexFormat.of().formatHex(digest.digest()), size);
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
	public void delete(String storagePath) {
		try {
			Files.deleteIfExists(Path.of(storagePath));
		} catch (IOException e) {
			// 지우지 못해도 요청 결과(실패)는 바꾸지 않는다. 남은 파일은 로그로 알 수 있게 한다
			log.warn("첨부 파일을 지우지 못했습니다 path={}", storagePath, e);
		}
	}

	@Override
	public Optional<Path> find(String storagePath) {
		// 저장 위치에 일반 파일이 있을 때만 돌려준다(사라졌거나 폴더면 빈 값)
		Path path = Path.of(storagePath);
		return Files.isRegularFile(path) ? Optional.of(path) : Optional.empty();
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
