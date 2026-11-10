package kr.terre.renewal.admin.dto;

/**
 * 지도 레이어 하나(= 보호지역 종류 하나, 기능명세 33행).
 *
 * @param sort          등록 순서. 지도 레이어 목록 · 범례가 이 순서다
 * @param defaultOn     지도를 처음 열 때 켜져 있는지
 * @param isPublic      공개 여부. 공개 전 레이어는 등록만 되고 지도 · 지역 요약 · 반경 집계 · 진단에 쓰지 않는다
 * @param sensitiveArea 민감지역 내 · 근접 판정에 쓰는지
 * @param sensitiveType 민감지역 유형(GRI 101 Table 1 기준, 글로 적음). 유형 목록은 회사 전체 대조표에 있어 아직 고르게 하지 않는다
 * @param features      들어 있는 도형 수
 * @param uploaded      관리자 화면에서 파일로 올린 레이어인지(지울 수 있음). 처음부터 넣은 기본 레이어는 숨기기만 한다
 */
public record LayerRow(String code, String name, String color, int sort, boolean defaultOn, boolean isPublic,
                       boolean sensitiveArea, String sensitiveType, String source, String refDate, long features,
                       String fileName, String registeredBy, String registeredAt, boolean uploaded) {
}
