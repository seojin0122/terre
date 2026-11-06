package kr.terre.global.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 파일 내용의 SHA-256. 저장소 구현마다 같은 값이 나와야 해서 한 곳에 둔다. */
public final class FileDigest {

	private static final int BLOCK = 8192;

	private FileDigest() {
	}

	/**
	 * 파일을 끝까지 읽어 SHA-256 을 센다.
	 *
	 * @param maxBytes 여기까지만 읽는다. 넘으면 IOException. 상한이 없으면 {@link Long#MAX_VALUE}
	 */
	public static String sha256(Path path, long maxBytes) throws IOException {
		MessageDigest digest = newDigest();
		try (InputStream in = Files.newInputStream(path)) {
			byte[] block = new byte[BLOCK];
			long size = 0;
			int read;
			while ((read = in.read(block)) != -1) {
				size += read;
				if (size > maxBytes) {
					throw new IOException("파일 크기 제한 초과");
				}
				digest.update(block, 0, read);
			}
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	/** 내용을 흘려보내면서 함께 셀 때 쓴다. */
	public static MessageDigest newDigest() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String hex(MessageDigest digest) {
		return HexFormat.of().formatHex(digest.digest());
	}
}
