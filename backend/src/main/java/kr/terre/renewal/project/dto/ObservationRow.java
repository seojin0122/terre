package kr.terre.renewal.project.dto;

/**
 * 올린 관측 기록 한 줄(컨설턴트 화면용). lat · lng 가 null 이면 좌표 없는 행(표에만 남음).
 *
 * @param uploadNo 몇 번째로 올린 파일인지
 * @param rowNo    그 파일의 행 번호
 * @param grade    멸종위기 등급(I · II), 목록과 국명이 같지 않으면 null
 * @param matched  국가생물종목록의 국명과 맞았는지
 */
public record ObservationRow(int uploadNo, int rowNo, String speciesName, String grade, String observedOn, Double lat, Double lng,
                             boolean matched) {
}
