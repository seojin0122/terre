package kr.terre.renewal.material.extract;

/** 파일을 읽지 못했거나 찾는 시트 · 머리글이 없을 때. 메시지는 화면에 그대로 보인다(파일 안의 값을 넣지 않는다) */
public class ExtractionFailed extends Exception {
    public ExtractionFailed(String message) {
        super(message);
    }

    public ExtractionFailed(String message, Throwable cause) {
        super(message, cause);
    }
}
