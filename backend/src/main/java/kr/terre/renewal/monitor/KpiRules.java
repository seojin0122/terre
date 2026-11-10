package kr.terre.renewal.monitor;

import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.monitor.dto.KpiRequest;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * 모니터링 KPI 입력 규칙과 성과 계산(DB 없이). 기능명세 29행: 기준선 대비 변화율 · 목표 대비 달성률.
 * <pre>
 * 변화율 = (최근 측정값 − 기준선) ÷ |기준선|          기준선이 0 이면 계산하지 않는다(null)
 * 달성률 = (최근 측정값 − 기준선) ÷ (목표치 − 기준선)   목표치가 기준선과 같으면 계산하지 않는다(null)
 * </pre>
 * 달성률은 목표 쪽으로 간 만큼이라, 목표가 기준선보다 작은 지표(줄여야 하는 지표)도 같은 식으로 맞게 나온다.
 */
public final class KpiRules {

    static final int MAX_NAME = 100;
    static final int MAX_UNIT = 30;
    static final Pattern MONTH = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    private KpiRules() {
    }

    static void validate(KpiRequest r) {
        if (r.name() == null || r.name().isBlank()) {
            throw bad("KPI 이름을 적어 주세요");
        }
        if (r.unit() == null || r.unit().isBlank()) {
            throw bad("단위를 적어 주세요(예: ha, 종, mg/L)");
        }
        if (r.name().trim().length() > MAX_NAME || r.unit().trim().length() > MAX_UNIT) {
            throw bad("KPI 이름은 100자, 단위는 30자까지입니다");
        }
        if (r.baseline() == null || r.target() == null) {
            throw bad("기준선(측정 시작값)과 목표치를 적어 주세요");
        }
        if (!month(r.baselineMonth())) {
            throw bad("기준선 측정 연월을 2026-10 처럼 적어 주세요");
        }
        if (r.targetMonth() != null && !r.targetMonth().isBlank()) {
            if (!month(r.targetMonth())) {
                throw bad("목표 연월을 2027-12 처럼 적어 주세요");
            }
            if (r.targetMonth().compareTo(r.baselineMonth()) < 0) {
                throw bad("목표 연월은 기준선 연월보다 뒤여야 합니다");
            }
        }
    }

    static boolean month(String m) {
        return m != null && MONTH.matcher(m).matches();
    }

    /** 기준선 대비 변화율(0.12 = 12% 늘어남). 기준선이 0 이거나 측정값이 없으면 null */
    public static Double changeRate(BigDecimal baseline, BigDecimal latest) {
        if (latest == null || baseline == null || baseline.signum() == 0) {
            return null;
        }
        return latest.subtract(baseline).divide(baseline.abs(), 6, RoundingMode.HALF_UP).doubleValue();
    }

    /** 목표 대비 달성률(1.0 = 목표 달성). 목표치가 기준선과 같거나 측정값이 없으면 null */
    public static Double achievement(BigDecimal baseline, BigDecimal target, BigDecimal latest) {
        if (latest == null || baseline == null || target == null || target.compareTo(baseline) == 0) {
            return null;
        }
        return latest.subtract(baseline).divide(target.subtract(baseline), 6, RoundingMode.HALF_UP).doubleValue();
    }

    /** 숫자를 화면 · 근거 문장에 쓰는 모양으로(끝의 0 은 뺌) */
    public static String num(BigDecimal v) {
        return v == null ? "-" : v.stripTrailingZeros().toPlainString();
    }

    /** 0.123 → "12.3%" */
    public static String pct(Double v) {
        return v == null ? "계산 안 함" : String.format("%.1f%%", v * 100);
    }

    static ApiException bad(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
