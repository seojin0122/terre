package kr.terre.global.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

/**
 * 오브젝트 스토리지에서 내려받은 파일을 로컬에 두는 캐시.
 *
 * <p>캐시가 필요한 까닭은 두 가지다. screening(FastAPI)이 파일을 <b>경로</b>로 열고, 같은 문서를
 * 쪽 단위로 여러 번 다시 읽는다. 그리고 분석 한 건에서 지문(SHA-256) 확인이 여러 번 일어난다.
 * 캐시가 없으면 그때마다 파일 전체를 다시 받아야 한다.
 *
 * <p>키로 주소를 잡는다. 저장소 키가 UUID 라 이미 고유하고 덮어쓰지 않으므로, 내용 해시로
 * 주소를 잡아도 더 얻는 것이 없다.
 *
 * <p>용량이 상한을 넘으면 오래 안 쓴 파일부터 지운다. 지워져도 다음 호출이 다시 받으면 되므로
 * 정리 실패는 요청을 실패시키지 않는다.
 */
@Slf4j
class LocalFileCache {

	private final Path root;
	private final long maxBytes;
	// 정리는 한 번에 하나만 돈다. 여러 요청이 동시에 같은 파일을 지우려 들지 않게 한다
	private final Object sweepLock = new Object();

	LocalFileCache(Path root, long maxBytes) {
		this.root = root.toAbsolutePath().normalize();
		this.maxBytes = maxBytes;
	}

	/** 캐시에 있으면 그 위치. 없으면 빈 값이다. */
	Optional<Path> find(String storageKey) {
		return StorageKeys.resolve(root, storageKey).filter(Files::isRegularFile).map(path -> {
			touch(path);
			return path;
		});
	}

	/**
	 * 내용을 캐시에 담고 그 위치를 돌려준다.
	 *
	 * <p>임시 파일에 다 받은 뒤 옮긴다. 받다가 끊긴 파일을 다른 요청이 온전한 것으로 보면 안 된다.
	 */
	Path put(String storageKey, InputStream content) throws IOException {
		Path target = StorageKeys.resolve(root, storageKey)
				.orElseThrow(() -> new IOException("캐시에 쓸 수 없는 키입니다 key=" + storageKey));
		Files.createDirectories(target.getParent());
		Path partial = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".part");
		try {
			Files.copy(content, partial, StandardCopyOption.REPLACE_EXISTING);
			move(partial, target);
		} finally {
			deleteQuietly(partial);
		}
		sweep();
		return target;
	}

	private static void move(Path partial, Path target) throws IOException {
		try {
			Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (java.nio.file.AtomicMoveNotSupportedException e) {
			// 같은 파일시스템이 아니면 원자적 이동을 못 한다. 그때는 그냥 옮긴다
			Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/** 용량이 상한을 넘으면 오래 안 쓴 것부터 지운다. */
	private void sweep() {
		synchronized (sweepLock) {
			List<Entry> entries = new ArrayList<>();
			long total = 0;
			try (Stream<Path> files = Files.walk(root)) {
				for (Path path : files.filter(Files::isRegularFile).toList()) {
					try {
						BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
						entries.add(new Entry(path, attributes.size(), lastUsed(attributes)));
						total += attributes.size();
					} catch (IOException e) {
						// 세는 도중 사라진 파일은 그냥 넘어간다
					}
				}
			} catch (IOException e) {
				log.warn("캐시 용량을 세지 못했습니다 dir={}", root, e);
				return;
			}
			if (total <= maxBytes) {
				return;
			}
			entries.sort(Comparator.comparingLong(Entry::lastUsed));
			for (Entry entry : entries) {
				if (total <= maxBytes) {
					break;
				}
				if (deleteQuietly(entry.path())) {
					total -= entry.size();
				}
			}
			log.info("캐시를 정리했습니다 dir={} 남은크기={}바이트 상한={}바이트", root, total, maxBytes);
		}
	}

	/** 마지막으로 쓴 시각. 접근 시각을 기록하지 않는 파일시스템도 있어 수정 시각을 함께 본다. */
	private static long lastUsed(BasicFileAttributes attributes) {
		return Math.max(attributes.lastAccessTime().toMillis(), attributes.lastModifiedTime().toMillis());
	}

	/** LRU 가 최근에 쓴 파일을 지우지 않도록 접근 시각을 올린다. */
	private static void touch(Path path) {
		try {
			Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
		} catch (IOException e) {
			// 시각을 못 올려도 내용은 멀쩡하다. 정리 순서만 조금 불리해진다
		}
	}

	private static boolean deleteQuietly(Path path) {
		try {
			return Files.deleteIfExists(path);
		} catch (IOException e) {
			log.warn("캐시 파일을 지우지 못했습니다 path={}", path, e);
			return false;
		}
	}

	private record Entry(Path path, long size, long lastUsed) {
	}
}
