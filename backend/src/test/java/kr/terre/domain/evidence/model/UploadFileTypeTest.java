package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 근거 첨부 파일의 확장자 · 형식 · 내용 확인. */
class UploadFileTypeTest {

	@Test
	void 받을_수_있는_확장자만_형식을_돌려준다() {
		assertThat(UploadFileType.extension("근거.PDF")).isEqualTo("pdf");
		assertThat(UploadFileType.extension("이름없음")).isEmpty();
		assertThat(UploadFileType.mimeOf("pdf")).contains("application/pdf");
		assertThat(UploadFileType.mimeOf("csv")).contains("text/csv");
		assertThat(UploadFileType.mimeOf("exe")).isEmpty();
		assertThat(UploadFileType.mimeOf("")).isEmpty();
	}

	@Test
	void 파일_앞부분이_확장자와_맞아야_한다() {
		assertThat(UploadFileType.contentMatches("pdf", "%PDF-1.7".getBytes())).isTrue();
		assertThat(UploadFileType.contentMatches("pdf", "PK\3\4....".getBytes())).isFalse();
		assertThat(UploadFileType.contentMatches("xlsx", "PK\3\4....".getBytes())).isTrue();
		assertThat(UploadFileType.contentMatches("docx", "%PDF".getBytes())).isFalse();
		assertThat(UploadFileType.contentMatches("doc", new byte[] { (byte) 0xd0, (byte) 0xcf, 0x11, (byte) 0xe0,
				(byte) 0xa1, (byte) 0xb1, 0x1a, (byte) 0xe1 })).isTrue();
		assertThat(UploadFileType.contentMatches("doc", "%PDF-1.7".getBytes())).isFalse();
		// CSV 는 글자 파일이라 앞부분을 확인하지 않는다
		assertThat(UploadFileType.contentMatches("csv", "a,b\n".getBytes())).isTrue();
	}
}
