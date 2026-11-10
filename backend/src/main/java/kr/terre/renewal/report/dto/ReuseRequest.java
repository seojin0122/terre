package kr.terre.renewal.report.dto;

import java.util.List;

/** 한 근거항목의 기업 입력 근거를 이어진 근거항목에 재사용(기능명세 23행) */
public record ReuseRequest(List<Long> targetIds) {
}
