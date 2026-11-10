package kr.terre.renewal.project.dto;

import java.util.List;

/**
 * 종 관측 기록 CSV 올리기 결과. saved 가 false 면 틀린 행이 있어 아무것도 저장하지 않았다.
 *
 * @param errors     틀린 행(행 번호 · 이유), 많으면 앞의 100개만
 * @param errorCount 틀린 행 수(전부)
 * @param graded     보호등급을 붙인 행 수(멸종위기종 목록과 국명이 같은 행)
 * @param unmatched  국가생물종목록에서 찾지 못한 종명 수(저장은 하지만 지도 · 진단에는 쓰지 않음)
 */
public record ObservationUpload(boolean saved, int uploadNo, int rows, int withCoordinates, int withoutCoordinates, int graded,
                                int unmatched, List<RowError> errors, int errorCount) {

    public record RowError(int row, String reason) {
    }
}
