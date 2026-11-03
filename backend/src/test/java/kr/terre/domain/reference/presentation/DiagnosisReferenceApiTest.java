package kr.terre.domain.reference.presentation;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.EnergySourceQueryService;
import kr.terre.domain.reference.application.PressureTypeQueryService;
import kr.terre.domain.reference.model.ActiveTableVersion;
import kr.terre.domain.reference.model.EnergySource;
import kr.terre.domain.reference.model.PressureType;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DiagnosisReferenceApiTest {

    @Test
    void 진단_기준은_압력과_버전의_실제_JSON_필드명을_유지한다() throws Exception {
        var energySources = mock(EnergySourceQueryService.class);
        var pressureTypes = mock(PressureTypeQueryService.class);
        var tableVersions = mock(CurrentReferenceVersions.class);
        given(energySources.all()).willReturn(List.of(new EnergySource("SOLAR", "합성 발전원")));
        given(pressureTypes.all()).willReturn(List.of(new PressureType("P01", "합성 압력", "합성 동인")));
        given(tableVersions.allActive()).willReturn(List.of(new ActiveTableVersion(
                42, "INDUSTRY_MAPPING", "합성 버전", Instant.parse("2026-11-03T00:00:00Z"),
                "synthetic-v1", LocalDate.of(2026, 11, 1))));

        // DTO 접근자가 아니라 Spring MVC가 직렬화한 응답을 검사해 어노테이션 누락을 잡는다.
        var mvc = MockMvcBuilders.standaloneSetup(
                new DiagnosisReferenceController(energySources, pressureTypes, tableVersions)).build();
        mvc.perform(get("/api/v1/reference/diagnosis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.energySources[0].code").value("SOLAR"))
                .andExpect(jsonPath("$.pressures[0].code").value("P01"))
                .andExpect(jsonPath("$.pressures[0].name").value("합성 압력"))
                .andExpect(jsonPath("$.pressures[0].short_name").value("합성 압력"))
                .andExpect(jsonPath("$.pressures[0].shortName").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.tableVersions[0].kind").value("INDUSTRY_MAPPING"))
                .andExpect(jsonPath("$.tableVersions[0].uploaded_at").value("2026-11-03T00:00:00Z"))
                .andExpect(jsonPath("$.tableVersions[0].data_version").value("synthetic-v1"))
                .andExpect(jsonPath("$.tableVersions[0].ref_date").value("2026-11-01"))
                .andExpect(jsonPath("$.tableVersions[0].uploadedAt").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.tableVersions[0].dataVersion").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.tableVersions[0].refDate").doesNotHaveJsonPath());
    }
}
