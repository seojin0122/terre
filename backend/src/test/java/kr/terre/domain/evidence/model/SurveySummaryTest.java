package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SurveySummaryTest {
    @ParameterizedTest
    @ValueSource(strings={"0","1.0~2.0","불검출","미측정"," 해당 없음 ","-0.010"})
    void 원문_값은_숫자로_축약하거나_정리하지_않는다(String value) {
        var row=new SurveySummary("BOD","2025년 상반기",2020,"3",value,"mg/L","기준 만족","저감시설 운영","공정시험",2);
        assertThat(row.currentValue()).isEqualTo(value);
        assertThat(row.baselineValue()).isEqualTo("3");
        assertThat(row.sourcePage()).isEqualTo(2);
    }
    @Test void 없는_값과_실제_영은_다르다() {
        var row=new SurveySummary("BOD","2025년",null,null,"0","mg/L",null,null,null,1);
        assertThat(row.baselineValue()).isNull();
        assertThat(row.currentValue()).isEqualTo("0");
    }
    @Test void 항목_시기_원문쪽은_필수다() {
        assertThatThrownBy(()->new SurveySummary(" ","2025년",null,null,null,null,null,null,null,1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SurveySummary("BOD",null,null,null,null,null,null,null,null,1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SurveySummary("BOD","2025년",null,null,null,null,null,null,null,0)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 차년도는_해석하지_않고_원문표기를_보존한다() {
        var metadata=new SiteMaterial.Metadata(SiteMaterial.Type.POST_SURVEY,2025,"제2차년도",null,"사업지구 전체");
        assertThat(metadata.surveyYearLabel()).isEqualTo("제2차년도");
        assertThat(metadata.referenceDate()).isNull();
    }
    @Test void 사후조사는_보고연도와_범위_다른자료는_분석또는내보낸날짜가_필수다() {
        assertThatThrownBy(()->new SiteMaterial.Metadata(SiteMaterial.Type.POST_SURVEY,null,null,null,"전체")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SiteMaterial.Metadata(SiteMaterial.Type.POST_SURVEY,2025,null,null," ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SiteMaterial.Metadata(SiteMaterial.Type.IBAT,null,null,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new SiteMaterial.Metadata(SiteMaterial.Type.WWF_BRF,null,null,LocalDate.of(2025,1,1),null).reportYear()).isNull();
    }

    @ParameterizedTest @ValueSource(ints={0,1,2,3,4,5,6,7})
    void 요약표의_모든_문자열에서_DB에_저장할수없는_NUL을_거절한다(int field) {
        String[] values={"BOD","2025년","불검출","1~2","mg/L","기준 만족","저감시설 운영","공정시험"};
        values[field]+="\0";
        assertThatThrownBy(()->new SurveySummary(values[0],values[1],2020,values[2],values[3],values[4],
                values[5],values[6],values[7],1)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest @ValueSource(ints={0,1})
    void 등록정보의_문자열에서도_NUL을_거절한다(int field) {
        String[] values={"2차년도","사업지구 전체"};
        values[field]+="\0";
        assertThatThrownBy(()->new SiteMaterial.Metadata(SiteMaterial.Type.POST_SURVEY,2025,values[0],null,values[1]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
