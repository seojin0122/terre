package kr.terre.domain.evidence.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * 근거 한 줄이 어느 상태인지.
 *
 * <p>PDF 구간이 붙어 있으면 거기 적힌 진술 종류를 그대로 쓴다. 구간이 없으면 값이나 첨부가
 * 하나라도 있는지로 {@link #DOCUMENTED} 와 {@link #EMPTY} 를 가른다.
 */
public enum EvidenceState {

    /** 근거가 문서로 확인됐다. PDF 구간에 적혔거나, 값·첨부가 있다. */
    DOCUMENTED(true),
    /** 해당 사항이 없다고 적혀 있다. */
    NEGATIVE(true),
    /** 앞으로 하겠다고 적혀 있다. */
    PLANNED(true),
    /** 측정하지 않았다고 적혀 있다. */
    NOT_MEASURED(true),
    /** PDF 구간은 있으나 무엇을 말하는지 가릴 수 없다. */
    UNCLEAR(true),
    /** 값도 첨부도 PDF 구간도 없다. PDF 구간에는 적힐 수 없는 상태다. */
    EMPTY(false);

    /** PDF 구간의 진술 종류로 적힐 수 있는 값인지. */
    private final boolean statementKind;

    EvidenceState(boolean statementKind) {
        this.statementKind = statementKind;
    }

    /**
     * 근거 한 줄의 상태를 정한다.
     *
     * @param hasPdfRange   PDF 구간 상세가 붙어 있는지
     * @param statementKind 그 구간에 적힌 진술 종류. 비어 있거나 모르는 값이면 {@link #UNCLEAR}
     * @param hasValue      값(숫자·문자)이나 첨부가 하나라도 있는지
     */
    public static EvidenceState of(boolean hasPdfRange, String statementKind, boolean hasValue) {
        if (hasPdfRange) {
            return fromStatementKind(statementKind).orElse(UNCLEAR);
        }
        return hasValue ? DOCUMENTED : EMPTY;
    }

    /**
     * PDF 구간에 적힌 진술 종류 문자열을 상태로 바꾼다. 아는 종류가 아니면 빈 Optional.
     *
     * <p>{@code null} 도 빈 Optional 이다. 예전 자료에는 종류가 적히지 않은 구간이 있다.
     */
    public static Optional<EvidenceState> fromStatementKind(String statementKind) {
        if (statementKind == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(state -> state.statementKind && state.name().equals(statementKind))
                .findFirst();
    }
}
