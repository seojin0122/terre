package kr.terre.domain.inquiry.model;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 원본과 같은 일별 접수번호. 1000번째부터는 세 자리를 넘겨도 잘라 내지 않는다. */
public final class TicketNumber {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT);
    private TicketNumber() {}
    public static String prefix(LocalDate day) { return "TR-" + day.format(DAY) + "-"; }
    public static String of(LocalDate day, long sequence) {
        if (sequence <= 0) throw new IllegalArgumentException("접수 순번은 양수여야 합니다.");
        return prefix(day) + String.format(Locale.ROOT, "%03d", sequence);
    }
}
