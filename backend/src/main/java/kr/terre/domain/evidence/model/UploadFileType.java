package kr.terre.domain.evidence.model;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 근거로 첨부할 수 있는 파일 규칙: 받을 수 있는 확장자 · 저장할 형식(MIME) · 크기 · 내용 확인.
 * 파일 앞부분을 확인해 이름만 바꾼 다른 파일을 막는다.
 */
public final class UploadFileType {

	/** 기본 파일 상한은 30MiB이며, 공시 근거 PDF는 별도 상한을 사용한다. */
	public static final long MAX_BYTES = 30L * 1024 * 1024;
	public static final long PDF_MAX_BYTES = 500L * 1024 * 1024;

	// 받을 수 있는 확장자와 저장할 형식
	private static final Map<String, String> TYPES = Map.of(
			"csv", "text/csv",
			"xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
			"pdf", "application/pdf",
			"doc", "application/msword",
			"docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

	// DOC(옛 Word) 파일의 앞 8바이트
	private static final byte[] OLE_HEADER = { (byte) 0xd0, (byte) 0xcf, 0x11, (byte) 0xe0, (byte) 0xa1, (byte) 0xb1,
			0x1a, (byte) 0xe1 };

	private UploadFileType() {
	}

	/** 소문자 확장자. 점이 없으면 빈 문자열이다. 예: "보고서.PDF" → "pdf" */
	public static String extension(String fileName) {
		return fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
	}

	/** 받을 수 있는 확장자면 저장할 형식(MIME), 아니면 빈 Optional */
	public static Optional<String> mimeOf(String extension) {
		return Optional.ofNullable(TYPES.get(extension));
	}

	/**
	 * 파일 앞부분이 확장자와 맞는지. PDF 는 "%PDF", XLSX · DOCX 는 ZIP 묶음이라 "PK", DOC 는 OLE 머리로 시작한다.
	 * CSV 는 글자 파일이라 확인하지 않는다.
	 *
	 * @param head 파일 앞부분(최대 8바이트)
	 */
	public static boolean contentMatches(String extension, byte[] head) {
		return switch (extension) {
			case "pdf" -> head.length >= 4 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F';
			case "doc" -> head.length >= 8 && Arrays.equals(Arrays.copyOf(head, 8), OLE_HEADER);
			case "xlsx", "docx" -> head.length >= 2 && head[0] == 'P' && head[1] == 'K';
			default -> true;
		};
	}
}
