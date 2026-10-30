package kr.terre.domain.project.model;

import static org.assertj.core.api.Assertions.assertThat;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ObservationCsvTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 10, 30);
    private static final String HEADER = "종명,위도,경도,관측일\n";
    private ObservationCsv.Parsed parse(String text) { return ObservationCsv.parse(text.getBytes(StandardCharsets.UTF_8), TODAY); }

    @Test void 인코딩과_머리줄_순서를_보존한다() {
        String csv = "관측일,기타,경도,종명,위도\r\n2024/5/17,무시,127.1,합성종,35.1\r\n";
        for (byte[] bytes : new byte[][] { csv.getBytes(StandardCharsets.UTF_8), ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8), csv.getBytes(Charset.forName("MS949")) }) {
            var parsed = ObservationCsv.parse(bytes, TODAY);
            assertThat(parsed.ok()).isTrue();
            assertThat(parsed.rows().get(0)).isEqualTo(new ObservationCsv.Row(2, "합성종", 35.1, 127.1,
                    LocalDate.of(2024, 5, 17), ObservationCsv.Precision.DAY));
        }
    }
    @Test void 인용된_쉼표와_따옴표와_개행은_논리_행으로_보존한다() {
        var parsed = parse(HEADER + "\"합성,\"\"종\"\"\n둘\",,,2024\r\n\n일반종,,,2024-05\n");
        assertThat(parsed.ok()).isTrue();
        assertThat(parsed.rows()).hasSize(2);
        assertThat(parsed.rows().get(0).speciesName()).isEqualTo("합성,\"종\"\n둘");
        assertThat(parsed.rows().get(1).rowNo()).isEqualTo(4);
        assertThat(parsed.rows().get(0).lat()).isNull();
    }
    @Test void 틀린_행이_하나라도_있으면_유효한_행도_반환하지_않는다() {
        var parsed = parse(HEADER + "정상,35,127,2024\n오류,35,,2024\n");
        assertThat(parsed.ok()).isFalse(); assertThat(parsed.rows()).isEmpty();
        assertThat(parsed.errors().get(0).row()).isEqualTo(3);
    }
    @ParameterizedTest @ValueSource(strings = {"", "종명,위도,경도\n", "종명,위도,경도,관측일,종명\n", "종명,위도,경도,관측일\n", "종명,위도,경도,관측일\n,, , \n"})
    void 빈_파일과_머리줄_오류와_기록_없음을_거절한다(String text) { assertThat(parse(text).ok()).isFalse(); }
    @ParameterizedTest @ValueSource(strings = {"\"종,,,2024", "종\"명,,,2024", "\"종\"추가,,,2024", "종\u0000명,,,2024"})
    void 인용_규칙과_NUL을_검사한다(String row) { assertThat(parse(HEADER + row).ok()).isFalse(); }
    @Test void 잘못된_인코딩은_대체문자로_바꾸지_않는다() {
        assertThat(ObservationCsv.parse(new byte[]{(byte)0xff}, TODAY).ok()).isFalse();
    }
    @ParameterizedTest @ValueSource(strings = {",35,127,2024", "종,NaN,127,2024", "종,Infinity,127,2024", "종,35,-Infinity,2024", "종,32.9,127,2024", "종,39.1,127,2024", "종,35,123.9,2024", "종,35,132.1,2024", "종,,127,2024", "종,35,,2024", "종,문자,127,2024"})
    void 잘못된_종명과_좌표는_거절한다(String row) { assertThat(parse(HEADER + row).ok()).isFalse(); }
    @ParameterizedTest @ValueSource(strings = {"", "2024-02-30", "2023-02-29", "2024-13", "0000-01-01", "0000-01", "1799", "2026-10-31", "2026-11", "2027", "2024-01-01x"})
    void 잘못된_날짜와_미래_관측은_거절한다(String date) { assertThat(parse(HEADER + "종,,," + date).ok()).isFalse(); }
    @ParameterizedTest @MethodSource("dates")
    void 실제_날짜와_정밀도를_유지한다(String input, LocalDate expected, ObservationCsv.Precision precision) {
        var parsed = parse(HEADER + "종,,," + input);
        assertThat(parsed.ok()).isTrue(); assertThat(parsed.rows().get(0).observedOn()).isEqualTo(expected);
        assertThat(parsed.rows().get(0).precision()).isEqualTo(precision);
    }
    static Stream<Arguments> dates() { return Stream.of(
            Arguments.of("2024-2-29", LocalDate.of(2024, 2, 29), ObservationCsv.Precision.DAY),
            Arguments.of("2024.5", LocalDate.of(2024, 5, 1), ObservationCsv.Precision.MONTH),
            Arguments.of("2024", LocalDate.of(2024, 1, 1), ObservationCsv.Precision.YEAR),
            Arguments.of("2026-10-30", TODAY, ObservationCsv.Precision.DAY)); }
    @Test void 긴_종명과_오류_응답의_상한을_검사한다() {
        var parsed = parse(HEADER + ("가".repeat(201) + ",,,2024\n").repeat(130));
        assertThat(parsed.errors()).hasSize(100); assertThat(parsed.errorCount()).isEqualTo(130); assertThat(parsed.rows()).isEmpty();
    }
    @Test void 오만행은_허용하고_오만일행은_전체_거절한다() {
        String csv = HEADER + "합성종,35,127,2024\n".repeat(50_000);
        assertThat(parse(csv).rows()).hasSize(50_000);
        var tooMany = parse(csv + "합성종,35,127,2024\n");
        assertThat(tooMany.ok()).isFalse(); assertThat(tooMany.rows()).isEmpty(); assertThat(tooMany.errors().get(0).row()).isEqualTo(50_002);
    }
}
