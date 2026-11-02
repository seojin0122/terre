package kr.terre.domain.assessment.model;

import static org.assertj.core.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SpeciesEvidenceTest {
    private final SpeciesEvidence.Input input = new SpeciesEvidence.Input(35,127,List.of(1000,3000,5000),1000);

    @Test void 같은_읍면동_승인은_실제_관측된_종의_신뢰도만_바꾼다() {
        var observations = List.of(observation("001", "I",100),observation("002", "II",2000),observation("003",null,0));
        var baseline = SpeciesEvidence.evaluate(input,"1101000100",observations,Set.of());
        var approved = SpeciesEvidence.evaluate(input,"1101000100",observations,Set.of("001","002","003","NO_OBSERVATION"));
        assertThat(baseline.summary()).isEqualTo(new SpeciesEvidence.Summary(2,1,0));
        assertThat(approved.summary()).isEqualTo(new SpeciesEvidence.Summary(2,1,1));
        assertThat(approved.species()).hasSize(3);
        assertThat(approved.species().get(0).verification()).isEqualTo(SpeciesEvidence.Verification.VERIFIED);
        assertThat(approved.species().get(1).withinRadiusM()).isEqualTo(3000);
        assertThat(approved.approvalReasons()).containsExactly("그중 1종은 컨설턴트가 검토 · 승인한 근거가 있습니다(Verified)");
        assertThat(approved.species().stream().map(s->s.nearestM().longValueExact())).containsExactly(100L,2000L,0L);
        assertThat(approved.species().stream().map(SpeciesEvidence.Finding::withinRadiusM))
                .containsExactlyElementsOf(baseline.species().stream().map(SpeciesEvidence.Finding::withinRadiusM).toList());
    }

    @Test void 반경_경계는_거리를_반올림하기_전에_선택한다() {
        var evidence=SpeciesEvidence.evaluate(input,"1101000100",List.of(observation("001","I",1000.4)),Set.of("001"));
        assertThat(evidence.species().get(0).nearestM()).isEqualByComparingTo("1000");
        assertThat(evidence.species().get(0).withinRadiusM()).isEqualTo(3000);
        assertThat(evidence.summary().endangeredVerified()).isZero();
        assertThat(evidence.approvalReasons()).isEmpty();
    }

    @Test void 승인_후보만_있으면_발견을_만들지_않는다() {
        var evidence=SpeciesEvidence.evaluate(input,"1101000100",List.of(),Set.of("001"));
        assertThat(evidence.species()).isEmpty();
        assertThat(evidence.summary()).isEqualTo(new SpeciesEvidence.Summary(0,0,0));
    }

    @Test void 읍면동을_확정하지_못하면_승인으로_올리지_않는다() {
        var evidence=SpeciesEvidence.evaluate(input,null,List.of(observation("001","I",0)),Set.of("001"));
        assertThat(evidence.species().get(0).verification()).isEqualTo(SpeciesEvidence.Verification.PREDICTED);
        assertThat(evidence.summary().endangeredVerified()).isZero();
    }

    @ParameterizedTest @ValueSource(doubles={-1,5001,Double.NaN,Double.POSITIVE_INFINITY})
    void 관측_거리가_잘못되었거나_분석반경_밖이면_거절한다(double nearest) {
        assertThatIllegalArgumentException().isThrownBy(() -> SpeciesEvidence.evaluate(input,"1101000100",
                List.of(observation("001","I",nearest)),Set.of()));
    }

    @Test void 입력_반경은_정렬과_중복제거_후_불변으로_남긴다() {
        var query=new SpeciesEvidence.Input(35,127,List.of(5000,1000,3000,1000),1000);
        assertThat(query.radiiM()).containsExactly(1000,3000,5000);
        assertThatThrownBy(() -> query.radiiM().add(6000)).isInstanceOf(UnsupportedOperationException.class);
        assertThatIllegalArgumentException().isThrownBy(() -> new SpeciesEvidence.Input(91,127,List.of(1000),1000));
        assertThatIllegalArgumentException().isThrownBy(() -> new SpeciesEvidence.Input(35,Double.NaN,List.of(1000),1000));
        assertThatIllegalArgumentException().isThrownBy(() -> new SpeciesEvidence.Input(35,127,List.of(0),1000));
        assertThatIllegalArgumentException().isThrownBy(() -> new SpeciesEvidence.Input(35,127,Arrays.asList(1000,null),1000));
        assertThatIllegalArgumentException().isThrownBy(() -> new SpeciesEvidence.Input(35,127,List.of(1000),3000));
    }

    @ParameterizedTest @NullSource @ValueSource(strings={"", " "})
    void KTSN이_없는_관측은_사용하지_않는다(String ktsn) {
        assertThatIllegalArgumentException().isThrownBy(() -> SpeciesEvidence.evaluate(input,"1101000100",
                List.of(observation(ktsn,"I",0)),Set.of()));
    }

    @Test void 중복_종을_중복으로_계산하지_않도록_입력을_거절한다() {
        assertThatIllegalArgumentException().isThrownBy(() -> SpeciesEvidence.evaluate(input,"1101000100",
                List.of(observation("001","I",0),observation("001","I",10)),Set.of()));
    }

    @Test void 보호종수와_승인수가_전체관측_범위를_넘을수없다() {
        assertThatIllegalArgumentException().isThrownBy(()->new SpeciesEvidence.Summary(1,2,1));
        assertThatIllegalArgumentException().isThrownBy(()->new SpeciesEvidence.Summary(1,1,2));
        assertThatIllegalArgumentException().isThrownBy(()->new SpeciesEvidence.Summary(0,0,-1));
    }

    private SpeciesEvidence.Observation observation(String ktsn,String grade,double nearest) {
        return new SpeciesEvidence.Observation(ktsn,"합성 종","Testus species","TEST",grade,nearest);
    }
}
