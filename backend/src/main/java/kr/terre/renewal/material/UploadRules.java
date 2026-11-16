package kr.terre.renewal.material;

import javax.imageio.ImageIO;
import javax.imageio.stream.FileImageInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

/** 근거 파일 첨부 규칙: 받을 수 있는 파일과 크기, 내용 확인 */
public final class UploadRules {

    /** 받을 수 있는 확장자와 저장할 MIME 형식 */
    public static final Map<String, String> TYPES = Map.of(
            "csv", "text/csv",
            "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "pdf", "application/pdf",
            "jpg", "image/jpeg", "jpeg", "image/jpeg", "png", "image/png",
            "doc", "application/msword",
            "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    static final long MAX_BYTES = 30L * 1024 * 1024;

    private UploadRules() {
    }

    /** 올린 파일 이름에서 폴더 부분을 뺀 이름 (이름이 없으면 "file") */
    public static String fileName(String original) {
        return Paths.get(Objects.requireNonNullElse(original, "file")).getFileName().toString();
    }

    /** 소문자 확장자 (점이 없으면 빈 문자열) */
    public static String extension(String fileName) {
        return fileName.contains(".") ? fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase() : "";
    }

    /**
     * 파일 앞부분이 확장자와 맞는지. 이름만 바꾼 다른 파일을 막는다.
     * PDF 는 "%PDF", XLSX·DOCX 는 ZIP 묶음이라 "PK" 로 시작한다. CSV 는 글자 파일이라 확인하지 않는다.
     *
     * @param head 파일 앞 4바이트를 읽은 칸
     * @param read 실제로 읽은 바이트 수
     */
    public static boolean contentMatches(String ext, byte[] head, int read) {
        return switch (ext) {
            case "pdf" -> read >= 4 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F';
            case "doc" -> read >= 8 && java.util.Arrays.equals(java.util.Arrays.copyOf(head, 8),
                    new byte[]{(byte) 0xd0, (byte) 0xcf, 0x11, (byte) 0xe0, (byte) 0xa1, (byte) 0xb1, 0x1a, (byte) 0xe1});
            case "xlsx", "docx" -> read >= 2 && head[0] == 'P' && head[1] == 'K';
            default -> true;
        };
    }

    public static boolean isOcrImage(String mime) {
        return "image/jpeg".equals(mime) || "image/png".equals(mime);
    }

    static boolean validImage(Path path, String mime) throws IOException {
        boolean png = "image/png".equals(mime);
        try (var input = new FileImageInputStream(path.toFile())) {
            if (png) {
                if (!completePng(input)) return false;
                input.seek(0);
            }
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                if (!(png ? "png" : "jpeg").equalsIgnoreCase(reader.getFormatName())) return false;
                reader.setInput(input, false, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 25_000_000L) return false;
                var warning = new AtomicBoolean();
                reader.addIIOReadWarningListener((source, message) -> warning.set(true));
                reader.read(0).flush();
                return !warning.get();
            } catch (IOException | IllegalArgumentException e) {
                return false;
            } finally {
                reader.dispose();
            }
        }
    }

    // ImageIO can decode pixels from a PNG with damaged or missing chunk checksums.
    private static boolean completePng(FileImageInputStream input) throws IOException {
        input.seek(8);
        byte[] buffer = new byte[8192];
        while (input.length() - input.getStreamPosition() >= 12) {
            long remaining = input.readUnsignedInt();
            if (remaining > input.length() - input.getStreamPosition() - 8) return false;
            input.readFully(buffer, 0, 4);
            boolean end = buffer[0] == 'I' && buffer[1] == 'E' && buffer[2] == 'N' && buffer[3] == 'D';
            boolean empty = remaining == 0;
            var crc = new java.util.zip.CRC32();
            crc.update(buffer, 0, 4);
            while (remaining > 0) {
                int size = (int) Math.min(buffer.length, remaining);
                input.readFully(buffer, 0, size);
                crc.update(buffer, 0, size);
                remaining -= size;
            }
            if (input.readUnsignedInt() != crc.getValue()) return false;
            if (end) return empty && input.getStreamPosition() == input.length();
        }
        return false;
    }

    /** 파일 내용의 SHA-256 (같은 파일을 다시 올렸는지 알아보는 데 쓴다) */
    public static String sha256(Path path) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(path)) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    md.update(buf, 0, r);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
