package kr.terre.renewal.docai;

/**
 * 일시적인 작업 오류에만 적용하는 운영상 제한. 같은 오류의 무한 요청을 막되 회복 기회는 남긴다.
 * 연속 실패 세 번이면 사용자 재시도로 넘긴다. 그 전에는 30초, 60초를 기다려 다른 문서/OCR에 차례를 준다.
 * 상한 120초는 정책값이 바뀌어도 과도한 지연을 만들지 않는 안전 경계다. 공시 판정/점수에는 쓰지 않는다.
 */
final class DocAnalysisRetryPolicy {
    static final int MAX_CONSECUTIVE_FAILURES = 3;
    static final int FIRST_DELAY_SECONDS = 30;
    static final int MAX_DELAY_SECONDS = 120;

    private DocAnalysisRetryPolicy() {}
}
