package kr.terre.domain.species.model;

import java.nio.file.Path;
import java.util.List;

/** 내부 분석 서비스의 종명 규칙 추출 계약. */
public interface DocumentSpeciesScreener {
    String EXTRACTOR = "rules:species-name-match/1";
    int MAX_MENTIONS = 2000;

    Result extract(Path file, String fileName, List<Name> species);

    record Name(String ktsn, String name, String grade) {}
    record Mention(String ktsn, String name, String grade, String page, int count, String quote) {}
    record Result(String fileKind, int units, String extractor, List<Mention> mentions, List<String> warnings) {}
}
