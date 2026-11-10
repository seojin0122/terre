package kr.terre.renewal.common;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** CSV 글자 다루기: 글자 인코딩 맞추기, 따옴표를 지키며 줄 · 칸으로 나누기(종 관측 기록 · 모니터링 CSV 가 함께 쓴다) */
public final class CsvText {

    private CsvText() {
    }

    /** UTF-8 로 읽고, 틀린 글자가 있으면 CP949 로 다시 읽는다 */
    public static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("MS949"));
        }
    }

    /** 나눈 줄 · 칸. unclosedRow: 따옴표가 끝까지 닫히지 않은 줄(엑셀 행 번호), 없으면 0 */
    public record Split(List<List<String>> rows, int unclosedRow) {
    }

    /** 따옴표("…")로 감싼 칸 안의 쉼표 · 줄바꿈을 지키며 CSV 를 줄 · 칸으로 나눈다 */
    public static List<List<String>> splitCsv(String text) {
        return split(text).rows();
    }

    public static Split split(String text) {
        int openedAt = 0;
        List<List<String>> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
                openedAt = out.size() + 1;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString());
                cell.setLength(0);
                out.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (cell.length() > 0 || !row.isEmpty()) {
            row.add(cell.toString());
            out.add(row);
        }
        return new Split(out, quoted ? openedAt : 0);
    }

}
