package kr.terre.domain.evidence.model;

import java.nio.file.Path;

/** 원본 보관의 쪽 수를 읽는다. OCR 분석의 500쪽 상한과 구분한다. */
public interface MaterialPdfReader {
    int pageCount(Path path);
}
