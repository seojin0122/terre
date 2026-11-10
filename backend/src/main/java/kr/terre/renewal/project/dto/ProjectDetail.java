package kr.terre.renewal.project.dto;

import java.util.List;

/**
 * 고객 프로젝트 상세: 프로젝트 값, 관측 기록 수(전체 · 좌표 있음 · 보호등급 있음), 최근에 올린 기록(앞의 200줄)
 */
public record ProjectDetail(ProjectRow project, long records, long withCoordinates, long graded, List<ObservationRow> recent) {
}
