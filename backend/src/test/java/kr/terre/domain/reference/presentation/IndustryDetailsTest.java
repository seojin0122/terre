package kr.terre.domain.reference.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.model.IndustryMapping;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import org.junit.jupiter.api.Test;

class IndustryDetailsTest {
    @Test
    void 기존_국제_업종이_여러_개이면_압력_근거_문자열과_복수_표시를_유지한다() {
        var response = IndustryDetails.from(new IndustryMatch("35111", "발전업",
                List.of(new Isic("3510", "전기 발전"), new Isic("3520", "가스 제조")), 2, "select"));
        assertThat(response.code()).isEqualTo("35111");
        assertThat(response.isicCodes()).isEqualTo("3510, 3520");
        assertThat(response.isicNames()).isEqualTo("전기 발전, 가스 제조");
        assertThat(response.multiIsic()).isTrue();
        assertThat(response.encoreRows()).isEqualTo(2);
        assertThat(response.energyMode()).isEqualTo("select");
        assertThat(response.industryMapping()).isNull();
        assertThat(response.candidates()).isEmpty();
        assertThat(response.mappingStatus().name()).isEqualTo("UNMAPPED");
        assertThat(response.isicRevision()).isNull();
    }

    @Test
    void 기존_국제_업종이_하나면_그대로_표시하고_ISIC5_자동연결로_해석하지_않는다() {
        var response = IndustryDetails.from(new IndustryMatch("10111", "도축업", List.of(new Isic("1011", "육류 가공")), 1, null));
        assertThat(response.isicCodes()).isEqualTo("1011");
        assertThat(response.isicNames()).isEqualTo("육류 가공");
        assertThat(response.multiIsic()).isFalse();
        assertThat(response.encoreRows()).isEqualTo(1);
        assertThat(response.energyMode()).isNull();
        assertThat(response.mappingStatus().name()).isEqualTo("UNMAPPED");
        assertThat(response.mappedCode()).isNull();
    }

    @Test
    void 기존_근거와_공식_매핑이_모두_없으면_각각_누락으로_반환한다() {
        var response = IndustryDetails.from(new IndustryMatch("72111", "연구업", List.of(), null, null));
        assertThat(response.isicCodes()).isNull();
        assertThat(response.isicNames()).isNull();
        assertThat(response.multiIsic()).isFalse();
        assertThat(response.industryMapping()).isNull();
        assertThat(response.candidates()).isEmpty();
        assertThat(response.mappingStatus().name()).isEqualTo("UNMAPPED");
    }

    @Test
    void ISIC4_복수와_ISIC5_단일을_분리하고_적용_근거를_함께_반환한다() {
        var response = IndustryDetails.from(new IndustryMatch("00123", "합성 업종",
                List.of(new Isic("0111", "기존 가"), new Isic("0112", "기존 나")), 2, null,
                mapping(List.of(new IndustryMapping.Candidate("9001", "First, title")))));
        assertThat(response.isicCodes()).isEqualTo("0111, 0112");
        assertThat(response.isicNames()).isEqualTo("기존 가, 기존 나");
        assertThat(response.multiIsic()).isTrue();
        var current = response.industryMapping();
        assertThat(current.edition()).isEqualTo("ISIC Rev.5");
        assertThat(current.status()).isEqualTo("AUTO_MAPPED");
        assertThat(current.mappedCode()).isEqualTo("9001");
        assertThat(current.candidates()).containsExactly(new IndustryDetails.Candidate("9001", "First, title"));
        assertThat(current.provenance()).isEqualTo(new IndustryDetails.Provenance(42, "합성 연결 B", "b".repeat(64),
                Map.of("ksic", "KSIC Rev.11 / 2024-07-01", "isic", "ISIC Rev.5")));
        assertThat(response.candidates()).isEqualTo(current.candidates());
        assertThat(response.mappingStatus().name()).isEqualTo(current.status());
        assertThat(response.isicRevision()).isEqualTo(5);
    }

    @Test
    void ISIC4_단일과_ISIC5_복수를_동시에_보존하고_쉼표가_포함된_이름도_나누지_않는다() {
        var response = IndustryDetails.from(new IndustryMatch("00123", "합성 업종", List.of(new Isic("0111", "기존 근거")), 1, null,
                mapping(List.of(new IndustryMapping.Candidate("9002", "Second, title"), new IndustryMapping.Candidate("9001", "First, title")))));
        assertThat(response.isicCodes()).isEqualTo("0111");
        assertThat(response.multiIsic()).isFalse();
        assertThat(response.industryMapping().candidates()).containsExactly(new IndustryDetails.Candidate("9001", "First, title"),
                new IndustryDetails.Candidate("9002", "Second, title"));
        assertThat(response.industryMapping().status()).isEqualTo("REQUIRES_ACTIVITY_DETAIL");
        assertThat(response.industryMapping().mappedCode()).isNull();
        assertThat(response.industryMapping().requiresActivityDetail()).isTrue();
        assertThat(response.mappedCode()).isNull();
    }

    @Test
    void 현재_후보가_있어도_누락된_압력_근거를_그_후보로_채우지_않는다() {
        var response = IndustryDetails.from(new IndustryMatch("00123", "합성 업종", List.of(), null, null,
                mapping(List.of(new IndustryMapping.Candidate("9001", "현재 후보")))));
        assertThat(response.isicCodes()).isNull();
        assertThat(response.isicNames()).isNull();
        assertThat(response.multiIsic()).isFalse();
        assertThat(response.industryMapping().mappedCode()).isEqualTo("9001");
    }

    private static IndustryMapping mapping(List<IndustryMapping.Candidate> candidates) {
        return new IndustryMapping(candidates, new IndustryMapping.Provenance(42, "합성 연결 B", "b".repeat(64),
                Map.of("ksic", "KSIC Rev.11 / 2024-07-01", "isic", "ISIC Rev.5")));
    }
}
