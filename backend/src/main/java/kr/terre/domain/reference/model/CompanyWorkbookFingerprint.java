package kr.terre.domain.reference.model;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 시작 적용과 관리자 업로드가 검증한 동일 바이트의 파일 정체성을 함께 사용한다. */
public final class CompanyWorkbookFingerprint {
    private CompanyWorkbookFingerprint() {}

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("파일 지문을 계산할 수 없습니다");
        }
    }
}
