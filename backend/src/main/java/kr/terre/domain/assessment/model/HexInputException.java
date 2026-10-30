package kr.terre.domain.assessment.model;

/** 잘못된 칸 입력을 저장소 오류와 구분한다. HTTP 변환은 presentation에서 한다. */
public class HexInputException extends RuntimeException {
    public HexInputException(String message) { super(message); }
}
