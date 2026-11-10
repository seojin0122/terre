package kr.terre.renewal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import kr.terre.TerreProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RenewalConfigurationTest {
    @ParameterizedTest
    @CsvSource(value={"|api|true","|rules|false","false|api|false","true|rules|true"},delimiter='|',nullValues="")
    void 명시값을_우선하고_빈값은_기존_API_설정을_따른다(String explicit,String provider,boolean expected) {
        var props=new RenewalConfiguration().renewalProperties(mock(TerreProperties.class),"",explicit==null?"":explicit,provider,"");
        assertThat(props.docAnalysisEnabled()).isEqualTo(expected);
    }
}
