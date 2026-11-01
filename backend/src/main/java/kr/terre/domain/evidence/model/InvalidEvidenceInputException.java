package kr.terre.domain.evidence.model;

/** 근거 · 못 채운 이유 입력이 규칙에 맞지 않을 때의 도메인 예외. 문구는 사용자에게 그대로 보여 줄 안내다. */
public class InvalidEvidenceInputException extends RuntimeException {

	public InvalidEvidenceInputException(String message) {
		super(message);
	}
}
