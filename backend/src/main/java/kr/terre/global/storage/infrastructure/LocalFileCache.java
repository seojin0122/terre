package kr.terre.global.storage.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
 * <h2>왜 한 자물쇠로 묶는가</h2>
 *
 * 사용자 수를 세는 것만으로는 부족하다. "쓰는 사람이 있나" 를 보고 나서 지우면, 그 사이에 다른
 * 요청이 사본을 집어갈 수 있다. 확인과 행동이 떨어져 있으면 자료구조가 thread-safe 여도 소용없다.
 * 그래서 <b>얻기 · 놓기 · 지우기 · 공개 · 정리</b>가 모두 {@code state} 하나를 잡고 판단한다.
 *
 * <p>자물쇠를 잡은 동안에는 내려받기 같은 긴 작업을 하지 않는다. 받는 일은 밖에서 하고,
 * 공개(이름 바꾸기)와 상태 변경만 안에서 한다.
 *
 * <h2>지운 뒤</h2>
 *
 * 지울 때 쓰는 사람이 있으면 바로 지우지 않고 표식만 남긴다. 새로 여는 것은 막고, 마지막 사용자가
 * 놓아 줄 때 실제로 지운다. 받는 중이던 요청도 공개 직전에 표식을 보고 그만둔다. 표식은 사용자와
 * 받는 중인 작업이 모두 끝나면 치워서 쌓이지 않는다.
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

	/** 얻기 · 놓기 · 지우기 · 공개 · 정리가 모두 이 자물쇠 안에서 판단한다. */
	private final Object state = new Object();
	/** 지금 쓰고 있는 사본과 사용자 수 */
	private final Map<Path, Integer> readers = new HashMap<>();
	/** 받는 중인 사본과 그 수. 공개 전이라 아직 파일이 없다 */
	private final Map<Path, Integer> loading = new HashMap<>();
	/** 지워진 사본. 새로 여는 것을 막고, 마지막 사용자가 놓아 줄 때 실제로 지운다 */
	private final Set<Path> deleted = new HashSet<>();

	LocalFileCache(Path root, long maxBytes) {
		this.root = root.toAbsolutePath().normalize();
		this.maxBytes = maxBytes;
	}

	/**
	 * 캐시에 있으면 그것을 쥐고 위치를 돌려준다. 다 쓰면 {@link #release(Path)} 로 놓아 준다.
	 *
	 * <p>"있는지 보고" 와 "쥐기" 가 한 자물쇠 안에서 일어난다. 떨어져 있으면 그 사이에 정리가
	 * 지워 버릴 수 있다.
	 *
	 * @return 없거나 지워졌거나 캐시 밖을 가리키면 빈 값
	 */
	Optional<Path> acquire(String storageKey) {
		Optional<Path> resolved = StorageKeys.resolve(root, storageKey);
		if (resolved.isEmpty()) {
			return Optional.empty();
		}
		Path path = resolved.get();
		synchronized (state) {
			if (deleted.contains(path) || !usable(path)) {
				return Optional.empty();
			}
			readers.merge(path, 1, Integer::sum);
		}
		touch(path);
		return Optional.of(path);
	}

	/**
	 * 내용을 캐시에 담고, 공개와 동시에 쥔 채로 돌려준다. 다 쓰면 {@link #release(Path)} 로 놓아 준다.
	 *
	 * <p>받는 동안에는 자물쇠를 잡지 않는다. 임시 파일에 다 받은 뒤 공개(이름 바꾸기)만 자물쇠 안에서
	 * 한다. 받다가 끊긴 파일을 다른 요청이 온전한 것으로 보면 안 되고, 받는 사이에 지워졌다면
	 * 공개하면 안 되기 때문이다.
	 *
	 * @throws NoSuchFileException 받는 사이에 그 키가 지워졌을 때
	 */
	Path putAndAcquire(String storageKey, InputStream content) throws IOException {
		try (Loading download = beginLoading(storageKey)) {
			return download.putAndAcquire(content);
		}
	}

	/** 원격 GET을 시작하기 전에 등록해야 삭제가 늦은 GET 응답까지 무효화할 수 있다. */
	Loading beginLoading(String storageKey) throws IOException {
		Path target = StorageKeys.resolve(root, storageKey)
				.orElseThrow(() -> new IOException("캐시에 쓸 수 없는 키입니다 key=" + storageKey));
		synchronized (state) {
			if (deleted.contains(target)) {
				throw new NoSuchFileException("이미 지워진 키입니다 key=" + storageKey);
			}
			loading.merge(target, 1, Integer::sum);
		}
		return new Loading(storageKey, target);
	}

	final class Loading implements AutoCloseable {
		private final String storageKey;
		private final Path target;
		private boolean closed;
		private boolean consumed;

		private Loading(String storageKey, Path target) {
			this.storageKey = storageKey;
			this.target = target;
		}

		Path putAndAcquire(InputStream content) throws IOException {
			synchronized (state) {
				if (closed || consumed || deleted.contains(target)) {
					throw new NoSuchFileException("유효하지 않은 다운로드입니다 key=" + storageKey);
				}
				consumed = true;
			}
			return publish(this, content);
		}

		@Override public void close() {
			synchronized (state) {
				if (closed) return;
				closed = true;
				decrement(loading, target);
				forgetIfIdle(target);
			}
		}
	}

	private Path publish(Loading download, InputStream content) throws IOException {
		Path target = download.target;
		String storageKey = download.storageKey;
		Path partial = null;
		boolean acquired = false;
		try {
			Path parent;
			synchronized (state) {
				parent = safeParent(target, storageKey);
			}
			partial = parent.resolve(target.getFileName() + "." + UUID.randomUUID() + PART_SUFFIX);
			Files.copy(content, partial, StandardCopyOption.REPLACE_EXISTING);
			synchronized (state) {
				if (download.closed || deleted.contains(target)) {
					throw new NoSuchFileException("받는 사이에 지워졌습니다 key=" + storageKey);
				}
				// 같은 불변 키를 동시에 받았으면 이미 사용 중인 사본을 덮어쓰지 않는다.
				if (!usable(target)) {
					move(partial, target);
					partial = null;
				}
				readers.merge(target, 1, Integer::sum);
				acquired = true;
			}
			sweep();
			return target;
		} catch (IOException | RuntimeException e) {
			if (acquired) release(target);
			throw e;
		} finally {
			deleteQuietly(partial);
		}
	}

	/** 다 썼다고 알린다. 마지막 사용자가 놓아 줄 때, 지워진 사본이면 그때 실제로 지운다. */
	void release(Path path) {
		synchronized (state) {
			if (!decrement(readers, path)) {
				return;
			}
			if (deleted.contains(path)) {
				// 쓰는 사람이 있어 미뤄 둔 삭제를 지금 한다
				deleteQuietly(path);
			}
			forgetIfIdle(path);
		}
	}

	/**
	 * 캐시에 둔 사본을 치운다. 원본이 저장소에서 사라졌을 때 쓴다.
	 *
	 * <p>쓰는 사람이 있으면 바로 지우지 않는다. 표식만 남겨 새로 여는 것을 막고, 마지막 사용자가
	 * 놓아 줄 때 지운다. 쓰는 중에 경로를 없애면 그 요청이 멀쩡한 원본을 두고 실패한다.
	 */
	void evict(String storageKey) {
		StorageKeys.resolve(root, storageKey).ifPresent(path -> {
			synchronized (state) {
				deleted.add(path);
				if (!readers.containsKey(path)) {
					deleteQuietly(path);
				}
				forgetIfIdle(path);
			}
		});
	}

	/** 쓰는 사람도 받는 작업도 없으면 표식을 치운다. 상태가 무한히 쌓이지 않게 한다. */
	private void forgetIfIdle(Path path) {
		if (!readers.containsKey(path) && !loading.containsKey(path)) {
			deleted.remove(path);
		}
	}

	/** 수를 하나 줄이고, 0 이 되어 항목을 지웠으면 true */
	private static boolean decrement(Map<Path, Integer> counts, Path path) {
		Integer count = counts.get(path);
		if (count == null) {
			return false;
		}
		if (count > 1) {
			counts.put(path, count - 1);
			return false;
		}
		counts.remove(path);
		return true;
	}

	/** 읽을 수 있는 일반 파일이고 캐시 안인지. 심볼릭 링크는 따라가지 않는다. */
	private boolean usable(Path path) {
		return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && insideRoot(path);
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
	 * 받아 둘 폴더. 캐시 안임을 확인한 뒤에만 만든다.
	 *
	 * <p>먼저 만들고 나중에 확인하면, 부모가 밖을 가리키는 링크일 때 거절하기 전에 이미 바깥에
	 * 폴더가 생긴다. 한 칸씩 내려가며 링크가 아닌지 보고 그때그때 만든다.
	 */
	private Path safeParent(Path target, String storageKey) throws IOException {
		// 새 볼륨에는 uploads/.cache 자체도 없다. 먼저 모든 구성요소를 링크 없이 준비한다.
		createDirectoriesChecked(root);
		Path parent = target.getParent();
		Path current = root;
		for (Path name : root.relativize(parent)) {
			Path next = current.resolve(name);
			if (Files.isSymbolicLink(next)) {
				throw new IOException("캐시 폴더가 저장소 밖을 가리킵니다 key=" + storageKey);
			}
			if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
				try { Files.createDirectory(next); }
				catch (FileAlreadyExistsException e) {
					// 다른 캐시 인스턴스가 먼저 만들었어도 실제 디렉터리인지 다시 검사한다.
				}
			}
			if (!Files.isDirectory(next, LinkOption.NOFOLLOW_LINKS)) {
				throw new IOException("캐시 폴더 자리에 파일이 있습니다 key=" + storageKey);
			}
			current = next;
		}
		if (!insideRoot(current)) {
			throw new IOException("캐시 폴더가 저장소 밖을 가리킵니다 key=" + storageKey);
		}
		if (Files.isSymbolicLink(target)) {
			throw new IOException("캐시 자리에 심볼릭 링크가 있습니다 key=" + storageKey);
		}
		return current;
	}

	private static void createDirectoriesChecked(Path directory) throws IOException {
		Path current = directory.getRoot();
		for (Path component : directory) {
			current = current.resolve(component);
			if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
				try { Files.createDirectory(current); }
				catch (FileAlreadyExistsException e) { /* 동시에 생성됐으면 아래에서 재검사 */ }
			}
			if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
				throw new IOException("캐시 루트의 구성요소가 실제 디렉터리가 아닙니다: " + current);
			}
		}
	}

	private static void move(Path partial, Path target) throws IOException {
		try {
			Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (AtomicMoveNotSupportedException e) {
			// 같은 파일시스템이 아니면 원자적 이동을 못 한다. 그때는 그냥 옮긴다
			Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * 용량이 상한을 넘으면 오래 안 쓴 것부터 지운다.
	 *
	 * <p>상한의 {@value #SWEEP_TARGET_PERCENT}% 아래까지 내린다. 상한에 딱 맞춰 멈추면 다음 한 건만
	 * 받아도 다시 넘어서, 캐시를 쓸 때마다 전체 순회가 돈다.
	 *
	 * <p>훑는 일은 자물쇠 밖에서 하고, 지울지 말지는 파일마다 자물쇠를 잡고 정한다. 훑는 동안
	 * 누가 사본을 집어가도 그 판단은 자물쇠 안에서 다시 하므로 쓰는 중인 사본이 사라지지 않는다.
	 */
	private void sweep() {
		List<Entry> entries = new ArrayList<>();
		long total = 0;
		long now = System.currentTimeMillis();
		try (Stream<Path> files = Files.walk(root)) {
			for (Path path : files.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
				// 받는 중인 임시 파일은 세지도 지우지도 않는다. 지우면 그 요청의 공개가 깨진다
				if (path.getFileName().toString().endsWith(PART_SUFFIX)) {
					continue;
				}
				try {
					BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class,
							LinkOption.NOFOLLOW_LINKS);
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
		long target = maxBytes * SWEEP_TARGET_PERCENT / 100;
		entries.sort(Comparator.comparingLong(Entry::lastUsed));
		for (Entry entry : entries) {
			if (total <= target) {
				break;
			}
			// 방금 쓴 파일은 남긴다. 지금 이 요청이 막 넣은 것을 도로 지우지 않기 위해서다
			if (now - entry.lastUsed() < RECENT_MILLIS) {
				continue;
			}
			if (deleteIfUnused(entry.path())) {
				total -= entry.size();
			}
		}
		if (total > maxBytes) {
			// 지울 수 있는 것이 없는데 상한을 넘은 상태다(쓰는 중이거나 방금 받은 파일만 가득한 경우).
			// 이 줄이 자주 보이면 캐시 상한이 작거나 한꺼번에 너무 많이 받고 있다는 뜻이다
			log.warn("캐시가 상한을 넘었지만 지울 수 있는 파일이 없습니다 dir={} 크기={}바이트 상한={}바이트",
					root, total, maxBytes);
			return;
		}
		log.info("캐시를 정리했습니다 dir={} 남은크기={}바이트 상한={}바이트", root, total, maxBytes);
	}

	/** 쓰는 사람도 받는 작업도 없을 때만 지운다. 확인과 삭제가 한 자물쇠 안이라 그 사이가 없다. */
	private boolean deleteIfUnused(Path path) {
		synchronized (state) {
			if (readers.containsKey(path) || loading.containsKey(path)) {
				return false;
			}
			return deleteQuietly(path);
		}
	}

	/** 마지막으로 쓴 시각. 접근 시각을 기록하지 않는 파일시스템도 있어 수정 시각을 함께 본다. */
	private static long lastUsed(BasicFileAttributes attributes) {
		return Math.max(attributes.lastAccessTime().toMillis(), attributes.lastModifiedTime().toMillis());
	}

	/** LRU 가 최근에 쓴 파일을 지우지 않도록 접근 시각을 올린다. */
	private static void touch(Path path) {
		try {
			Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
		} catch (IOException e) {
			// 시각을 못 올려도 내용은 멀쩡하다. 정리 순서만 조금 불리해진다
		}
	}

	private static boolean deleteQuietly(Path path) {
		if (path == null) {
			return false;
		}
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
