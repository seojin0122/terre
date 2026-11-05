package kr.terre.global.storage.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import kr.terre.global.storage.StorageKeys;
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

	/** 받는 중인 임시 파일의 꼬리표. 정리 대상에서 뺀다. */
	static final String PART_SUFFIX = ".part";

	/** 정리를 멈출 지점(상한 대비 %). 상한에 딱 맞춰 멈추면 다음 한 건마다 다시 전체 순회가 돈다. */
	private static final int SWEEP_TARGET_PERCENT = 90;

	/** 이 시간 안에 쓴 파일은 지우지 않는다. 방금 넣은 것을 도로 지우지 않기 위해서다. */
	private static final long RECENT_MILLIS = 60_000;

	private final Path root;
	private final long maxBytes;
	/** 지금 쓰고 있는 사본과 사용자 수. 여기 있는 동안에는 용량 정리가 건드리지 않는다. */
	private final ConcurrentHashMap<Path, Integer> inUse = new ConcurrentHashMap<>();
	// 정리는 한 번에 하나만 돈다. 여러 요청이 동시에 같은 파일을 지우려 들지 않게 한다
	private final Object sweepLock = new Object();

	LocalFileCache(Path root, long maxBytes) {
		this.root = root.toAbsolutePath().normalize();
		this.maxBytes = maxBytes;
	}

	/**
	 * 캐시에 있으면 그 위치. 없으면 빈 값이다.
	 *
	 * <p>키 규칙({@link StorageKeys})은 글자만 보므로 심볼릭 링크를 막지 못한다. 링크 자체를 거절하고
	 * (부모가 링크인 경우까지) 실제 경로가 캐시 안인지 한 번 더 본다.
	 */
	Optional<Path> find(String storageKey) {
		return StorageKeys.resolve(root, storageKey)
				.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
				.filter(this::insideRoot)
				.map(path -> {
					touch(path);
					return path;
				});
	}

	/**
	 * 사본을 쓰는 동안 정리 대상에서 뺀다. 다 쓰면 {@link #release(Path)} 로 놓아 준다.
	 *
	 * <p>시간(마지막 사용 시각)으로는 "쓰는 중"을 표현할 수 없다. 분석은 900초까지 걸릴 수 있어
	 * 어떤 유예를 두어도 그보다 오래 쓰는 경우가 생긴다. 쓰는 사람이 있는지로 판단한다.
	 */
	void acquire(Path path) {
		inUse.merge(path, 1, Integer::sum);
	}

	/** 다 썼다고 알린다. 마지막 사용자가 놓아 주면 그때부터 정리 대상이 된다. */
	void release(Path path) {
		inUse.computeIfPresent(path, (key, count) -> count == 1 ? null : count - 1);
	}

	/** 캐시에 둔 사본을 치운다. 원본이 저장소에서 사라졌을 때 쓴다. */
	void evict(String storageKey) {
		StorageKeys.resolve(root, storageKey)
				.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
				.filter(this::insideRoot)
				.ifPresent(LocalFileCache::deleteQuietly);
	}

	/**
	 * 실제 경로가 캐시 안인지. 어휘적 검사만으로는 심볼릭 링크로 밖을 가리키는 것을 막을 수 없다.
	 *
	 * @param path 이미 존재하는 파일 또는 폴더
	 */
	private boolean insideRoot(Path path) {
		try {
			return path.toRealPath().startsWith(root.toRealPath());
		} catch (IOException | SecurityException e) {
			return false;
		}
	}

	/**
	 * 내용을 캐시에 담고 그 위치를 돌려준다.
	 *
	 * <p>임시 파일에 다 받은 뒤 옮긴다. 받다가 끊긴 파일을 다른 요청이 온전한 것으로 보면 안 된다.
	 */
	Path put(String storageKey, InputStream content) throws IOException {
		Path target = StorageKeys.resolve(root, storageKey)
				.orElseThrow(() -> new IOException("캐시에 쓸 수 없는 키입니다 key=" + storageKey));
		Path parent = target.getParent();
		Files.createDirectories(parent);
		// 만든(또는 이미 있던) 폴더가 심볼릭 링크로 밖을 가리키면 거기에 쓰면 안 된다.
		// 쓰기 전에 막는다. 쓴 뒤에 확인하면 이미 저장소 밖에 파일이 생긴 뒤다
		if (!insideRoot(parent)) {
			throw new IOException("캐시 폴더가 저장소 밖을 가리킵니다 key=" + storageKey);
		}
		if (Files.isSymbolicLink(target)) {
			throw new IOException("캐시 자리에 심볼릭 링크가 있습니다 key=" + storageKey);
		}
		Path partial = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + PART_SUFFIX);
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

	/**
	 * 용량이 상한을 넘으면 오래 안 쓴 것부터 지운다.
	 *
	 * <p>상한의 {@value #SWEEP_TARGET_PERCENT}% 아래까지 내린다. 상한에 딱 맞춰 멈추면 다음 한 건만
	 * 받아도 다시 넘어서, 캐시를 쓸 때마다 전체 순회가 돈다.
	 */
	private void sweep() {
		synchronized (sweepLock) {
			List<Entry> entries = new ArrayList<>();
			long total = 0;
			long now = System.currentTimeMillis();
			try (Stream<Path> files = Files.walk(root)) {
				for (Path path : files.filter(Files::isRegularFile).toList()) {
					// 받는 중인 임시 파일은 세지도, 지우지도 않는다.
					// 지우면 그 요청의 move 가 깨져 멀쩡한 파일이 "없음"이 된다
					// 받는 중인 임시 파일과 심볼릭 링크는 세지도 지우지도 않는다
					if (path.getFileName().toString().endsWith(PART_SUFFIX) || Files.isSymbolicLink(path)) {
						continue;
					}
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
			// 곱하기를 먼저 한다. 나누기를 먼저 하면 상한이 100 미만일 때 목표가 0 이 되어 다 지운다
			long target = maxBytes * SWEEP_TARGET_PERCENT / 100;
			entries.sort(Comparator.comparingLong(Entry::lastUsed));
			for (Entry entry : entries) {
				if (total <= target) {
					break;
				}
				// 지금 쓰고 있는 사본은 지우지 않는다. 분석은 900초까지 걸릴 수 있어
				// 시간 유예로는 사용 기간을 보장할 수 없다(S15P31C107-143 리뷰)
				if (inUse.containsKey(entry.path())) {
					continue;
				}
				// 방금 쓴 파일은 남긴다. 지금 이 요청이 막 넣은 것을 도로 지우지 않기 위해서다
				if (now - entry.lastUsed() < RECENT_MILLIS) {
					continue;
				}
				if (deleteQuietly(entry.path())) {
					total -= entry.size();
				}
			}
			if (total > maxBytes) {
				// 지울 수 있는 것이 없는데 상한을 넘은 상태다(방금 받은 파일만 가득한 경우).
				// 이 줄이 자주 보이면 캐시 상한이 작거나 한꺼번에 너무 많이 받고 있다는 뜻이다
				log.warn("캐시가 상한을 넘었지만 지울 수 있는 파일이 없습니다 dir={} 크기={}바이트 상한={}바이트",
						root, total, maxBytes);
				return;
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
