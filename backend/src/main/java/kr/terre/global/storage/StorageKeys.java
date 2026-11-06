package kr.terre.global.storage;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * 저장소 키 규칙. 키는 {@code "<기업번호>/<UUID>.<확장자>"} 꼴의 상대 위치다.
 *
 * <p>키를 로컬 경로로 바꾸는 일이 여러 구현(서버 디스크 · 캐시)에 나오므로, 저장소 밖으로 나가는
 * 키를 막는 판단을 여기 한 곳에 둔다. 호출부가 각자 경로를 검사하지 않게 하는 것이 목적이다.
 */
public final class StorageKeys {

	private StorageKeys() {
	}

	/** 저장소 키로 쓸 수 있는 값인지. 빈 값 · 역슬래시 · NUL · 절대 경로 · 저장소 밖을 거절한다. */
	public static boolean isValid(String storageKey) {
		// 우리가 짓는 키에는 역슬래시가 들어갈 일이 없다. 바꾸지 않고 바로 거절한다
		// (리눅스에서는 역슬래시가 보통 글자라, 바꾸면 멀쩡한 이름을 망가뜨린다)
		if (storageKey == null || storageKey.isBlank() || storageKey.indexOf('\\') >= 0
				|| storageKey.indexOf('\0') >= 0) {
			return false;
		}
		try {
			Path relative = Path.of(storageKey);
			// ".." 를 정리한 뒤에도 앞으로 올라가지 않아야 한다
			return !relative.isAbsolute() && !relative.normalize().startsWith("..");
		} catch (InvalidPathException e) {
			return false;
		}
	}

	/**
	 * 키가 가리키는 폴더 안의 실제 위치. 파일이 있는지는 보지 않는다.
	 *
	 * @return 저장소 밖을 가리키는 키면 빈 Optional
	 */
	public static Optional<Path> resolve(Path root, String storageKey) {
		if (!isValid(storageKey)) {
			return Optional.empty();
		}
		Path base = root.toAbsolutePath().normalize();
		Path path = base.resolve(storageKey).normalize();
		return path.startsWith(base) ? Optional.of(path) : Optional.empty();
	}
}
