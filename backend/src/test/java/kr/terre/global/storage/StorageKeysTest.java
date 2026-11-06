package kr.terre.global.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** 저장소 키 규칙. 저장소 밖을 가리키는 키를 막는 보안 경계라 값마다 확인한다. */
class StorageKeysTest {

	@TempDir
	Path root;

	@ParameterizedTest
	@ValueSource(strings = { "7/a1b2.pdf", "7/하위/a.pdf", "0/x.docx", "a.pdf" })
	void 저장소_안을_가리키는_키는_받는다(String key) {
		assertThat(StorageKeys.isValid(key)).isTrue();
		assertThat(StorageKeys.resolve(root, key)).isPresent();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
			"   ",                       // 공백뿐
			"../바깥.pdf",                // 위로 올라가기
			"7/../../바깥.pdf",           // 한참 올라가기
			"..",                        // 상위 그 자체
			"7\\..\\..\\바깥.pdf",        // 역슬래시 구분자(윈도우)
			"7/a\u0000.pdf",             // NUL
	})
	void 저장소_밖을_가리키거나_잘못된_키는_거절한다(String key) {
		assertThat(StorageKeys.isValid(key)).isFalse();
		assertThat(StorageKeys.resolve(root, key)).isEmpty();
	}

	@Test
	void 절대_경로는_거절한다() {
		String absolute = root.resolve("a.pdf").toAbsolutePath().toString();

		assertThat(StorageKeys.isValid(absolute)).isFalse();
		assertThat(StorageKeys.resolve(root, absolute)).isEmpty();
	}

	@Test
	void 받은_키는_저장소_아래의_위치로_푼다() {
		assertThat(StorageKeys.resolve(root, "7/a1b2.pdf"))
				.contains(root.toAbsolutePath().normalize().resolve("7").resolve("a1b2.pdf"));
	}

	@Test
	void 파일이_없어도_위치는_돌려준다() {
		// 존재 여부는 저장소 구현이 본다. 여기서는 키가 가리키는 자리만 정한다
		assertThat(StorageKeys.resolve(root, "7/없는파일.pdf")).isPresent();
	}
}
