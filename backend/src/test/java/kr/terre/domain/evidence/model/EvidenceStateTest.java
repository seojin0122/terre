package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class EvidenceStateTest {

    @Test
    void PDF_구간이_없으면_값이나_첨부가_있는지로_가른다() {
        assertThat(EvidenceState.of(false, null, true)).isEqualTo(EvidenceState.DOCUMENTED);
        assertThat(EvidenceState.of(false, null, false)).isEqualTo(EvidenceState.EMPTY);
    }

    @Test
    void PDF_구간이_있으면_거기_적힌_진술_종류를_그대로_쓴다() {
        assertThat(EvidenceState.of(true, "DOCUMENTED", false)).isEqualTo(EvidenceState.DOCUMENTED);
        assertThat(EvidenceState.of(true, "NEGATIVE", false)).isEqualTo(EvidenceState.NEGATIVE);
        assertThat(EvidenceState.of(true, "PLANNED", false)).isEqualTo(EvidenceState.PLANNED);
        assertThat(EvidenceState.of(true, "NOT_MEASURED", false)).isEqualTo(EvidenceState.NOT_MEASURED);
        assertThat(EvidenceState.of(true, "UNCLEAR", false)).isEqualTo(EvidenceState.UNCLEAR);
    }

    @Test
    void PDF_구간이_있으면_값이나_첨부가_있어도_진술_종류가_이긴다() {
        assertThat(EvidenceState.of(true, "NEGATIVE", true)).isEqualTo(EvidenceState.NEGATIVE);
    }

    @Test
    void 종류가_비었거나_모르는_값이면_불명확이다() {
        // 종류를 안 적던 과거 자료다. 예전 SQL 의 NULL IN (...) 도 조용히 거짓이라 UNCLEAR 였다.
        assertThat(EvidenceState.of(true, null, false)).isEqualTo(EvidenceState.UNCLEAR);
        assertThat(EvidenceState.of(true, "", false)).isEqualTo(EvidenceState.UNCLEAR);
        assertThat(EvidenceState.of(true, "WHATEVER", true)).isEqualTo(EvidenceState.UNCLEAR);
    }

    @Test
    void 값없음은_PDF_구간의_진술_종류로는_쓰이지_않는다() {
        // EMPTY 는 "구간도 값도 없다" 는 뜻이라 구간 안에 적힐 수 없다.
        assertThat(EvidenceState.fromStatementKind("EMPTY")).isEmpty();
        assertThat(EvidenceState.of(true, "EMPTY", false)).isEqualTo(EvidenceState.UNCLEAR);
    }

    @Test
    void 아는_진술_종류는_그대로_돌려주고_모르는_값은_빈_Optional_이다() {
        assertThat(EvidenceState.fromStatementKind("PLANNED")).contains(EvidenceState.PLANNED);
        assertThat(EvidenceState.fromStatementKind("planned")).isEmpty();
        assertThat(EvidenceState.fromStatementKind(null)).isEmpty();
    }
}
