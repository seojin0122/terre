package kr.terre.renewal.monitor.dto;

import java.math.BigDecimal;

/** 한 달 측정값 직접 넣기(같은 달이 있으면 고친다) */
public record ValueRequest(BigDecimal value, String note) {
}
