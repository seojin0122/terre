package kr.terre.domain.evidence.model;

import java.nio.file.Path;
import java.util.List;

/** 내부 분석 서비스 포트. 외부 오류의 본문·키·경로를 업무 응답에 전달하지 않는다. */
public interface PdfScreener {
    String version();
    PdfAnalysis.Result analyze(Path file, String fileName, List<PdfAnalysis.Definition> indicators);
    default PdfAnalysis.Result analyze(Path file, String fileName, List<PdfAnalysis.Definition> indicators, PdfAnalysis.Resume resume) {
        return analyze(file, fileName, indicators);
    }
    java.util.Optional<byte[]> renderPage(Path file, String fileName, int page, String expectedSha256);
}
