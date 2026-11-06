package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import kr.terre.domain.evidence.application.SiteMaterialService;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.json.JsonMapper;

class SiteMaterialControllerTest {
    private final SiteMaterialService service=mock(SiteMaterialService.class);
    private final SiteMaterialController controller=new SiteMaterialController(service);
    private final Actor owner=new Actor(1,MemberRole.CORP,2L);
    private final JsonMapper json=JsonMapper.builder().build();
    private final MockMultipartFile file=new MockMultipartFile("file","synthetic.pdf","application/pdf",
            "%PDF synthetic".getBytes(StandardCharsets.US_ASCII));

    @BeforeEach void prepare() {
        var material=new SiteMaterial(1,2,3,4,SiteMaterial.Type.POST_SURVEY,2025,null,null,"synthetic",2,1,null,null);
        var view=new SiteMaterialService.View(material,List.of());
        when(service.register(any(),anyLong(),any(),anyString(),anyLong(),any())).thenReturn(view);
        when(service.replaceSummary(any(),anyLong(),anyLong(),anyList())).thenReturn(view);
    }

    @ParameterizedTest @ValueSource(strings={"2025.75","2025.000000000000000000001"})
    void 보고연도의_소수부를_잘라서_등록하지_않는다(String year) {
        var request=json.readValue("{\"type\":\"POST_SURVEY\",\"reportYear\":"+year+",\"reportScope\":\"synthetic\"}",
                SiteMaterialController.MetadataRequest.class);
        assertThatThrownBy(()->controller.register(owner,3,request,file))
                .hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(service);
    }

    @ParameterizedTest @CsvSource({"revision,0.75","revision,-0.75","baselineYear,2020.75","sourcePage,1.75",
            "sourcePage,1.000000000000000000001"})
    void 수정번호_연도_원문쪽의_소수부를_잘라서_저장하지_않는다(String field,String value) {
        var request=json.readValue(summary(field.equals("revision")?value:"0",
                field.equals("baselineYear")?value:"2020",field.equals("sourcePage")?value:"1"),
                SiteMaterialController.SummaryRequest.class);
        assertThatThrownBy(()->controller.replace(owner,1,request))
                .hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
        verifyNoInteractions(service);
    }

    @Test void 정수와_같은_소수표기는_허용하고_측정값의_원문은_바꾸지_않는다() {
        var request=json.readValue(summary("0.0","2020.0","1.0"),SiteMaterialController.SummaryRequest.class);
        controller.replace(owner,1,request);
        verify(service).replaceSummary(eq(owner),eq(1L),eq(0L),argThat(rows -> rows.get(0).baselineYear()==2020
                && rows.get(0).sourcePage()==1 && rows.get(0).currentValue().equals("0.00")));
    }

    private String summary(String revision,String year,String page) {
        return "{\"revision\":"+revision+",\"rows\":[{\"item\":\"BOD\",\"period\":\"2025\",\"baselineYear\":"+year
                +",\"currentValue\":\"0.00\",\"sourcePage\":"+page+"}]}";
    }
}
