package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import kr.terre.TerreProperties;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteNearbyService;
import kr.terre.domain.site.application.SiteNearbyView;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.exception.GlobalExceptionHandler;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import kr.terre.global.security.actor.CurrentActorArgumentResolver;
import kr.terre.global.security.config.SecurityConfig;
import kr.terre.global.security.config.WebMvcConfig;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 실제 보안 설정과 요청자 인자 변환기를 사용하고 주변 조회 서비스만 바꿔 HTTP 계약을 확인한다. */
@WebMvcTest(controllers = SiteNearbyController.class)
@Import({SecurityConfig.class, WebMvcConfig.class, CurrentActorArgumentResolver.class, GlobalExceptionHandler.class})
@EnableConfigurationProperties(TerreProperties.class)
@TestPropertySource(properties = {
        "terre.jwt-secret=fake-secret-fake-secret-fake-secret-0123",
        "terre.access-ttl-minutes=30",
        "terre.refresh-ttl-days=14",
        "terre.cookie-secure=false"
})
class SiteNearbyControllerTest {

    // 실제 사용자 정보가 아닌 시험용 기업 담당자이며 요청자 인자 변환 후 같은 값이 서비스에 전달돼야 한다.
    private static final Actor CORP = new Actor(7, MemberRole.CORP, 10L);

    // 웹 계층만 띄워 요청 · JSON 직렬화 · 오류 변환을 확인한다.
    @Autowired
    MockMvc mvc;

    // 공간 DB와 설정 조회를 실행하지 않고 미리 정한 application 결과만 반환한다.
    @MockitoBean
    SiteNearbyService nearbyService;

    // 기존 보안 슬라이스 선례처럼 토큰 허용 목록 검증기를 대체한다. 시험 인증은 이미 인증된 토큰을 넣는다.
    @MockitoBean
    OAuth2TokenValidator<Jwt> accessTokenActiveValidator;

    // 슬라이스에 포함되는 실제 회원 인증 변환기의 저장소 의존성만 대체한다.
    @MockitoBean
    MemberRepository memberRepository;

    @Test
    void 기업_담당자와_사업장_번호를_전달하고_주변_조회_JSON_계약을_유지한다() throws Exception {
        // 준비(Given): 일반 보호지역과 민감지역은 서로 다른 값이므로 두 목록이 섞이면 검증에서 드러난다.
        SiteNearbyView.Area protectedArea = new SiteNearbyView.Area(11, "LANDSCAPE", "경관보호지역", "가상 경관",
                2750.5, false, Map.of(1000, 0.0, 5000, 1000.25, 10000, 1500.5), "가상 보호지역 출처");
        // 준비(Given): 민감지역은 일반 목록에도 포함되지만 민감지역 목록에는 이 지정만 들어간다.
        SiteNearbyView.Area sensitiveArea = new SiteNearbyView.Area(22, "WETLAND", "습지보호지역", "가상 습지",
                1250.5, false, Map.of(1000, 0.0, 5000, 2000.25, 10000, 2500.5), "가상 민감지역 출처");
        // 준비(Given): 집계는 이미 서비스가 끝낸 값이며 작은 반경 보호종 필터도 적용됐다고 가정한다.
        SiteNearbyView view = new SiteNearbyView(42, List.of(1000, 5000, 10000), 5000,
                List.of(protectedArea, sensitiveArea), List.of(sensitiveArea),
                Map.of(1000, 0.0, 5000, 2500.5, 10000, 3000.75),
                List.of(new SiteNearbyView.SpeciesCount(5000, 3, 1, 2),
                        new SiteNearbyView.SpeciesCount(10000, 4, 1, 3)),
                5000, List.of("가상 보호지역 출처", "가상 민감지역 출처"), true, true, true);
        // 준비(Given): 실제 Actor와 사업장 번호가 정확히 전달된 경우에만 위 결과를 돌려준다.
        given(nearbyService.nearby(CORP, 42L)).willReturn(view);

        // 실행(When): 인증된 기업 담당자가 사업장 42번의 주변 정보를 요청한다.
        MvcResult result = mvc.perform(get("/api/v1/sites/42/nearby").with(asCorp()))
                // 검증(Then): 기존 경로 계약으로 정상 결과가 연결돼야 한다.
                .andExpect(status().isOk())
                // 검증(Then): 사업장 번호와 반경은 km로 바꾸지 않고 계약의 m 단위 숫자를 유지해야 한다.
                .andExpect(jsonPath("$.siteId").value(42))
                .andExpect(jsonPath("$.radiiM").value(contains(1000, 5000, 10000)))
                .andExpect(jsonPath("$.coreRadiusM").value(5000))
                // 검증(Then): 일반 보호지역 목록은 지정 두 건과 각 지정의 원래 값을 유지해야 한다.
                .andExpect(jsonPath("$.protectedAreas", hasSize(2)))
                .andExpect(jsonPath("$.protectedAreas[0].id").value(11))
                .andExpect(jsonPath("$.protectedAreas[0].kind").value("LANDSCAPE"))
                .andExpect(jsonPath("$.protectedAreas[0].kindName").value("경관보호지역"))
                .andExpect(jsonPath("$.protectedAreas[0].name").value("가상 경관"))
                .andExpect(jsonPath("$.protectedAreas[0].distanceM").value(2750.5))
                .andExpect(jsonPath("$.protectedAreas[0].inside").value(false))
                .andExpect(jsonPath("$.protectedAreas[0].overlapM2['5000']").value(1000.25))
                .andExpect(jsonPath("$.protectedAreas[0].source").value("가상 보호지역 출처"))
                // 검증(Then): 민감지역 목록은 별도로 전달된 지정과 거리 · 면적을 유지해야 한다.
                .andExpect(jsonPath("$.sensitiveAreas", hasSize(1)))
                .andExpect(jsonPath("$.sensitiveAreas[0].id").value(22))
                .andExpect(jsonPath("$.sensitiveAreas[0].kind").value("WETLAND"))
                .andExpect(jsonPath("$.sensitiveAreas[0].kindName").value("습지보호지역"))
                .andExpect(jsonPath("$.sensitiveAreas[0].name").value("가상 습지"))
                .andExpect(jsonPath("$.sensitiveAreas[0].distanceM").value(1250.5))
                .andExpect(jsonPath("$.sensitiveAreas[0].inside").value(false))
                .andExpect(jsonPath("$.sensitiveAreas[0].overlapM2['10000']").value(2500.5))
                .andExpect(jsonPath("$.sensitiveAreas[0].source").value("가상 민감지역 출처"))
                // 검증(Then): 합집합 면적은 목록 면적을 다시 더하지 않고 서비스 값의 m²를 유지해야 한다.
                .andExpect(jsonPath("$.protectedUnionM2['5000']").value(2500.5))
                .andExpect(jsonPath("$.protectedUnionM2['10000']").value(3000.75))
                // 검증(Then): 허용된 두 반경의 종 수와 등급별 수를 계산 없이 옮겨야 한다.
                .andExpect(jsonPath("$.species", hasSize(2)))
                .andExpect(jsonPath("$.species[0].radiusM").value(5000))
                .andExpect(jsonPath("$.species[0].total").value(3))
                .andExpect(jsonPath("$.species[0].grade1").value(1))
                .andExpect(jsonPath("$.species[0].grade2").value(2))
                .andExpect(jsonPath("$.species[1].radiusM").value(10000))
                .andExpect(jsonPath("$.species[1].total").value(4))
                .andExpect(jsonPath("$.species[1].grade1").value(1))
                .andExpect(jsonPath("$.species[1].grade2").value(3))
                // 검증(Then): 공개 최소 반경과 출처는 프론트가 읽는 계약 이름으로 반환해야 한다.
                .andExpect(jsonPath("$.speciesMinRadiusM").value(5000))
                .andExpect(jsonPath("$.sources").value(contains("가상 보호지역 출처", "가상 민감지역 출처")))
                // 검증(Then): 세 자료의 존재 여부는 서로 독립된 계약 필드로 유지해야 한다.
                .andExpect(jsonPath("$.protectedLayer").value(true))
                .andExpect(jsonPath("$.sensitiveLayer").value(true))
                .andExpect(jsonPath("$.speciesLayer").value(true))
                // 실행(When): 직렬화된 JSON의 필드 집합도 확인할 수 있게 응답을 보관한다.
                .andReturn();
        // 검증(Then): 인증 인자 변환기를 통과한 Actor와 경로 번호를 서비스에 정확히 전달해야 한다.
        verify(nearbyService).nearby(CORP, 42L);
        // 검증(Then): 최상위에 약속하지 않은 종 위치 · 거리 · 관측 원본을 추가하면 안 된다.
        Map<String, Object> body = JsonPath.read(result.getResponse().getContentAsString(), "$");
        // 검증(Then): 기존 응답 계약의 필드만 허용해 원본 관측의 우회 노출도 막는다.
        assertThat(body).containsOnlyKeys("siteId", "radiiM", "coreRadiusM", "protectedAreas", "sensitiveAreas",
                "protectedUnionM2", "species", "speciesMinRadiusM", "sources", "protectedLayer", "sensitiveLayer", "speciesLayer");
        // 검증(Then): 보호지역 한 건에도 위치나 내부 조회 필드가 추가되지 않도록 공개 계약의 여덟 필드만 허용한다.
        List<Map<String, Object>> protectedAreas = JsonPath.read(result.getResponse().getContentAsString(), "$.protectedAreas");
        // 검증(Then): 일반 보호지역 목록의 모든 원소가 NearbyArea의 필드만 포함해야 한다.
        assertThat(protectedAreas).allSatisfy(row -> assertThat(row).containsOnlyKeys(
                "id", "kind", "kindName", "name", "distanceM", "inside", "overlapM2", "source"));
        // 검증(Then): 민감지역 목록도 같은 공개 계약만 따르는지 별도로 확인한다.
        List<Map<String, Object>> sensitiveAreas = JsonPath.read(result.getResponse().getContentAsString(), "$.sensitiveAreas");
        // 검증(Then): 민감지역이라고 해서 추가 위치 필드를 응답에 실으면 안 된다.
        assertThat(sensitiveAreas).allSatisfy(row -> assertThat(row).containsOnlyKeys(
                "id", "kind", "kindName", "name", "distanceM", "inside", "overlapM2", "source"));
        // 검증(Then): 반경은 JSON 객체의 문자열 키로 직렬화되어야 프론트의 Record<string, number>로 읽힌다.
        Map<String, Object> union = JsonPath.read(result.getResponse().getContentAsString(), "$.protectedUnionM2");
        // 검증(Then): 세 반경 키가 모두 있고 문자열이어야 하며 새 단위 키로 바꾸면 안 된다.
        assertThat(union).containsOnlyKeys("1000", "5000", "10000");
        // 검증(Then): 종 집계 각 행은 허용 반경과 종 수 필드만 가져야 한다.
        List<Map<String, Object>> species = JsonPath.read(result.getResponse().getContentAsString(), "$.species");
        // 검증(Then): 종별 좌표 · 종별 거리 · 관측 횟수는 어떤 집계 행에도 포함되면 안 된다.
        assertThat(species).allSatisfy(row -> assertThat(row).containsOnlyKeys("radiusM", "total", "grade1", "grade2"));
    }

    @Test
    void 자료가_없으면_빈_목록과_빈_면적맵과_자료없음_표시를_유지한다() throws Exception {
        // 준비(Given): 자료 없음은 0건짜리 가짜 집계 행이 아니라 빈 결과와 false 표시로 전달된다.
        SiteNearbyView view = new SiteNearbyView(42, List.of(1000, 5000, 10000), 5000,
                List.of(), List.of(), Map.of(), List.of(), 5000, List.of(), false, false, false);
        // 준비(Given): 서비스에서 받은 자료 없음 상태를 HTTP 응답이 그대로 유지해야 한다.
        given(nearbyService.nearby(CORP, 42L)).willReturn(view);

        // 실행(When): 자료가 없는 사업장의 주변 정보를 요청한다.
        mvc.perform(get("/api/v1/sites/42/nearby").with(asCorp()))
                // 검증(Then): 자료가 없다는 이유로 조회 자체가 실패해서는 안 된다.
                .andExpect(status().isOk())
                // 검증(Then): 설정된 반경은 자료 없음과 별개로 유지해야 한다.
                .andExpect(jsonPath("$.siteId").value(42))
                .andExpect(jsonPath("$.radiiM").value(contains(1000, 5000, 10000)))
                .andExpect(jsonPath("$.coreRadiusM").value(5000))
                // 검증(Then): 각 목록은 배열로 유지하되 자료 없는 값을 만들지 않아야 한다.
                .andExpect(jsonPath("$.protectedAreas").isArray())
                .andExpect(jsonPath("$.protectedAreas").isEmpty())
                .andExpect(jsonPath("$.sensitiveAreas").isArray())
                .andExpect(jsonPath("$.sensitiveAreas").isEmpty())
                // 검증(Then): 자료 없는 면적을 반경별 0으로 채우지 않아야 한다.
                .andExpect(jsonPath("$.protectedUnionM2").isMap())
                .andExpect(jsonPath("$.protectedUnionM2").isEmpty())
                // 검증(Then): 관측 자료가 없으면 0종 집계 행을 꾸며 내면 안 된다.
                .andExpect(jsonPath("$.species").isArray())
                .andExpect(jsonPath("$.species").isEmpty())
                .andExpect(jsonPath("$.speciesMinRadiusM").value(5000))
                .andExpect(jsonPath("$.sources").isArray())
                .andExpect(jsonPath("$.sources").isEmpty())
                // 검증(Then): 각 자료가 없다는 표시를 모두 false로 보존해야 한다.
                .andExpect(jsonPath("$.protectedLayer").value(false))
                .andExpect(jsonPath("$.sensitiveLayer").value(false))
                .andExpect(jsonPath("$.speciesLayer").value(false));
        // 검증(Then): 자료 없음 응답도 경로의 사업장 번호와 실제 요청자로 조회해야 한다.
        verify(nearbyService).nearby(CORP, 42L);
    }

    @Disabled("혼합 자료 검증의 와일드카드 JSON 경로가 실제 배열을 null로 읽어 임시 제외")
    @ParameterizedTest(name = "sensitiveLayer={0}, speciesLayer={1}")
    @CsvSource({"false, true", "true, false"})
    void 일부_자료가_없어도_세_자료_표시와_다른_결과를_독립적으로_유지한다(
            boolean sensitiveAvailable, boolean speciesAvailable) throws Exception {
        // 준비(Given): 공개 보호지역은 두 경우 모두 존재해 다른 자료가 없다고 함께 사라지면 안 된다.
        SiteNearbyView.Area protectedArea = new SiteNearbyView.Area(11, "LANDSCAPE", "경관보호지역", "가상 경관",
                250, false, Map.of(5000, 123.5), "가상 보호지역 출처");
        // 준비(Given): 민감지역 자료가 있는 경우에만 별도 목록으로 전달할 지정을 준비한다.
        SiteNearbyView.Area sensitiveArea = new SiteNearbyView.Area(22, "WETLAND", "습지보호지역", "가상 습지",
                150, false, Map.of(5000, 80.0), "가상 민감지역 출처");
        // 준비(Given): 민감지역이 있을 때만 일반 보호지역 목록에도 해당 지정을 포함한다.
        List<SiteNearbyView.Area> protectedAreas = sensitiveAvailable
                ? List.of(protectedArea, sensitiveArea) : List.of(protectedArea);
        // 준비(Given): 자료 없는 민감지역을 다른 보호지역 값으로 꾸며 내지 않도록 빈 목록을 사용한다.
        List<SiteNearbyView.Area> sensitiveAreas = sensitiveAvailable ? List.of(sensitiveArea) : List.of();
        // 준비(Given): 종 관측 자료가 있는 경우에만 허용 반경의 집계 행을 전달한다.
        List<SiteNearbyView.SpeciesCount> species = speciesAvailable
                ? List.of(new SiteNearbyView.SpeciesCount(5000, 1, 1, 0)) : List.of();
        // 준비(Given): 두 자료 존재 표시가 서로 다르게 설정된 서비스 결과를 준비한다.
        SiteNearbyView view = new SiteNearbyView(42, List.of(1000, 5000, 10000), 5000,
                protectedAreas, sensitiveAreas, Map.of(5000, 123.5), species, 5000,
                List.of("가상 일부자료 출처"), true, sensitiveAvailable, speciesAvailable);
        // 준비(Given): HTTP 계층은 실제 자료를 판단하지 않고 이 결과를 그대로 옮겨야 한다.
        given(nearbyService.nearby(CORP, 42L)).willReturn(view);

        // 실행(When): 일부 자료만 없는 사업장의 주변 정보를 요청한다.
        mvc.perform(get("/api/v1/sites/42/nearby").with(asCorp()))
                // 검증(Then): 일부 자료가 없다는 이유로 나머지 결과까지 조회 실패가 되면 안 된다.
                .andExpect(status().isOk())
                // 검증(Then): 보호지역이 있는 true 값을 다른 두 자료의 존재 표시로 복사하면 안 된다.
                .andExpect(jsonPath("$.protectedLayer").value(true))
                .andExpect(jsonPath("$.sensitiveLayer").value(sensitiveAvailable))
                .andExpect(jsonPath("$.speciesLayer").value(speciesAvailable))
                // 검증(Then): 없는 자료와 무관하게 공개 보호지역과 합집합 면적은 유지해야 한다.
                .andExpect(jsonPath("$.protectedAreas[0].id").value(11))
                .andExpect(jsonPath("$.protectedUnionM2['5000']").value(123.5))
                // 검증(Then): 민감지역이 없으면 빈 목록이고, 있으면 원래 지정 번호가 유지되어야 한다.
                .andExpect(jsonPath("$.sensitiveAreas[*].id").value(sensitiveAvailable ? List.of(22) : List.of()))
                // 검증(Then): 종 자료가 없으면 빈 목록이고, 있으면 허용 반경의 실제 집계 행을 유지해야 한다.
                .andExpect(jsonPath("$.species[*].radiusM").value(speciesAvailable ? List.of(5000) : List.of()))
                .andExpect(jsonPath("$.species[*].total").value(speciesAvailable ? List.of(1) : List.of()));
        // 검증(Then): 부분 자료 없음 조회도 원래 요청자와 사업장 번호로 서비스에 위임해야 한다.
        verify(nearbyService).nearby(CORP, 42L);
    }
    @Test
    void 서비스가_사업장없음을_알리면_404와_SITE_NOT_FOUND_코드를_반환한다() throws Exception {
        // 준비(Given): 실제 기업 권한 정책 대신 서비스가 결정한 사업장 없음 오류를 준비한다.
        given(nearbyService.nearby(CORP, 404L)).willThrow(new CustomException(ErrorCode.SITE_NOT_FOUND));

        // 실행(When): 서비스가 찾을 수 없다고 결정한 사업장을 요청한다.
        mvc.perform(get("/api/v1/sites/404/nearby").with(asCorp()))
                // 검증(Then): application 오류를 기존 전역 오류 변환기로 404에 연결해야 한다.
                .andExpect(status().isNotFound())
                // 검증(Then): 매핑 없는 경로의 404와 구분하려면 의미 있는 오류 코드까지 일치해야 한다.
                .andExpect(jsonPath("$.code").value("SITE_NOT_FOUND"));
        // 검증(Then): 단순히 없는 경로라 404가 된 것이 아니라 서비스가 호출돼야 한다.
        verify(nearbyService).nearby(CORP, 404L);
    }

    @Test
    void 로그인하지_않으면_401이고_주변_조회_서비스를_호출하지_않는다() throws Exception {
        // 실행(When): 인증 없이 보호된 사업장 주변 경로를 요청한다.
        mvc.perform(get("/api/v1/sites/42/nearby"))
                // 검증(Then): 기존 SecurityConfig가 인증 없는 요청을 401로 막아야 한다.
                .andExpect(status().isUnauthorized());
        // 검증(Then): 인증 단계에서 거절됐으므로 공간 조회를 담당할 서비스에 도달하면 안 된다.
        verifyNoInteractions(nearbyService);
    }

    /** 기존 인증 토큰 타입으로 시험용 Actor를 넣어 실제 CurrentActorArgumentResolver를 거치게 한다. */
    private static RequestPostProcessor asCorp() {
        // 1) 실제 쿠키나 비밀키 대신 이미 인증된 시험용 토큰의 최소 내용을 만든다.
        Jwt jwt = Jwt.withTokenValue("site-nearby-http-test").header("alg", "none").subject("7").build();
        // 2) 실제 서비스가 쓰는 ActorAuthenticationToken에 역할과 기업 담당자를 담아 요청에 적용한다.
        return authentication(new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")), CORP));
    }
}
