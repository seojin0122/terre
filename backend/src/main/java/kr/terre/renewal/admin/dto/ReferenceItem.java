package kr.terre.renewal.admin.dto;

/**
 * 기준 자료 한 종류의 현황. 값이 없으면 null 이고 화면은 "데이터 없음"으로 보여 준다.
 *
 * @param group        REFERENCE(내부 기준표) · SPATIAL(공간 자료) · EXTERNAL(외부 서비스)
 * @param state        ACTIVE(사용 중) · EMPTY(자료 없음) · NOT_CONNECTED(연결 안 됨)
 * @param source       출처
 * @param version      적용 중인 버전 이름
 * @param refDate      자료 기준일
 * @param appliedAt    이 서비스에 적용한 시각. 적용 기록이 없는 예전 자료는 null
 * @param registeredAt 파일을 올린 시각. 올린 뒤 나중에 적용하거나 예전 버전으로 되돌리면 적용 시각과 다르다
 * @param rows         적용 중인 행 수
 * @param change       바꾸는 방법: FILE(화면에서 파일 교체) · SETTING(값 수정) · CODE(코드 수정 필요)
 * @param changeNote   바꾸는 방법 설명
 * @param preservation 바꿔도 과거 결과가 어떻게 남는지
 * @param usage        사업장별 최신 진단이 이 자료의 어느 버전을 썼는지. 진단에 버전을 남기지 않는 자료는 null
 */
public record ReferenceItem(String code, String name, String group, String state, String source, String version,
                            String refDate, String appliedAt, String registeredAt, Long rows, String change, String changeNote,
                            String preservation, Usage usage) {

    /** 사업장 수: 지금 적용 중인 버전으로 진단한 곳과 이전 버전으로 진단한 곳 */
    public record Usage(long current, long older) {
    }
}
