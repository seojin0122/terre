package kr.terre.domain.site.infrastructure.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteNearbyService;
import kr.terre.domain.site.application.SiteNearbyView;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.domain.species.model.NearbySpeciesRepository;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** 전용 PostGIS DB의 임시 스키마와 가상 도형만 사용해 공간 조회를 검증한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class JdbcSiteNearbySpatialRepositoryIntegrationTest {

    private static final String SCHEMA = "site_nearby_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Path COMPANY_DIR = emptyDirectory();
    private static final String SITE_BOUNDARY = "POLYGON((126.999 36.999,127.085 36.999,127.085 37.001,126.999 37.001,126.999 36.999))";
    private static final String WETLAND = "POLYGON((127.078 36.9995,127.082 36.9995,127.082 37.0005,127.078 37.0005,127.078 36.9995))";
    private static final String PRIVATE_AREA = "POLYGON((126.9999 36.9999,127.0001 36.9999,127.0001 37.0001,126.9999 37.0001,126.9999 36.9999))";
    private static final String NEAR_AREA = "POLYGON((127.01 36.999,127.012 36.999,127.012 37.001,127.01 37.001,127.01 36.999))";
    private static final String BUFFER_AREA = "POLYGON((126.993 36.999,126.995 36.999,126.995 37.001,126.993 37.001,126.993 36.999))";

    @Autowired JdbcTemplate jdbc;
    @Autowired SiteRepository sites;
    @Autowired SiteNearbySpatialRepository nearby;
    @Autowired NearbySpeciesRepository speciesNearby;
    @Autowired SiteNearbyService nearbyService;
    @Autowired MockMvc mvc;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        // 1) 전용 테스트 DB 주소가 아니면 실제 자료를 건드리지 않도록 시작을 중단한다.
        String url = System.getenv("SPRING_DATASOURCE_URL");
        // 2) terre_regions_test 또는 terre_tiles_test 이외의 DB는 허용하지 않는다.
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/terre_(regions|tiles)_test(?:\\?.*)?")) {
            // 3) 잘못된 주소를 받으면 임시 스키마를 만들기 전에 실패한다.
            throw new IllegalStateException("전용 PostGIS 테스트 DB를 지정해 주세요");
        }
        // 4) JDBC 연결은 이번 테스트만의 스키마를 우선 검색한다.
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA + ",public");
        // 5) 테스트 DB 계정은 실행 프로세스의 환경 변수에서만 받는다.
        registry.add("spring.datasource.username", () -> System.getenv("SPRING_DATASOURCE_USERNAME"));
        // 6) 비밀번호가 없으면 빈 문자열을 전달한다.
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("SPRING_DATASOURCE_PASSWORD", ""));
        // 7) Flyway가 임시 스키마를 만든 뒤 가상 자료용 표를 설치한다.
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        // 8) Flyway의 기본 스키마를 이번 테스트 스키마로 맞춘다.
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        // 9) JPA 조회도 같은 스키마를 보도록 한다.
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
        // 10) 외부 회사 자료 대신 비어 있는 임시 디렉터리만 보게 한다.
        registry.add("terre.company-dir", COMPANY_DIR::toString);
        // 11) 이 테스트는 관리자 비밀번호를 사용하지 않는다.
        registry.add("terre.admin-password", () -> "");
    }

    @AfterAll
    void 임시자료를_정리한다() throws IOException {
        // 1) 임시 스키마와 그 안의 가상 도형을 모두 삭제한다.
        jdbc.execute("drop schema " + SCHEMA + " cascade");
        // 2) 빈 회사 자료 대체 디렉터리도 삭제한다.
        Files.deleteIfExists(COMPANY_DIR);
    }

    @Test
    void 주변_조회_기본_반경_설정이_마이그레이션으로_준비된다() {
        // 실행(When): 새 임시 스키마에 적용된 분석 반경 설정을 읽는다.
        String radiiKm = jdbc.queryForObject("select value from app_setting where key = ?", String.class,
                "analysis.radii_km");
        // 실행(When): 민감 판정 기준 반경 설정을 읽는다.
        String coreKm = jdbc.queryForObject("select value from app_setting where key = ?", String.class,
                "analysis.core_radius_km");
        // 실행(When): 보호종 최소 공개 반경 설정을 읽는다.
        String speciesMinKm = jdbc.queryForObject("select value from app_setting where key = ?", String.class,
                "species.min_display_radius_km");
        // 검증(Then): V27이 갱신한 기본 지도 원 1·5·10km가 설치된다.
        assertThat(radiiKm).isEqualTo("1,5,10");
        // 검증(Then): 민감 판정은 분석 원에 포함된 5km를 사용한다.
        assertThat(coreKm).isEqualTo("5");
        // 검증(Then): 5km 미만 보호종 수를 표시하지 않도록 최소값을 설치한다.
        assertThat(speciesMinKm).isEqualTo("5");
    }

    @Test
    void 실제_권한_검사는_기업_소유권을_지키고_직원에게_고객_사업장을_허용한다() throws Exception {
        // 준비(Given): 이 테스트 전용 기업과 사업장을 만들어 다른 테스트 순서에 영향받지 않는다.
        jdbc.update("insert into organization(id,name,plan,contract_status) values (9501,'권한 가상 기업','FREE','NONE')");
        Long siteId = jdbc.queryForObject("""
                insert into site(org_id,name,geom)
                values (9501,'권한 가상 사업장',ST_SetSRID(ST_MakePoint(120,30),4326)) returning id
                """, Long.class);
        // 준비(Given): 기업 담당자는 자기 기업 자료만, 직원은 소속 번호 없이 고객 자료를 조회한다.
        Actor owner = new Actor(9501L, MemberRole.CORP, 9501L);
        Actor foreign = new Actor(9502L, MemberRole.CORP, 9502L);
        Actor consultant = new Actor(9503L, MemberRole.CONSULTANT, null);
        Actor admin = new Actor(9504L, MemberRole.ADMIN, null);
        // 실행(When): 소유 기업 담당자에게 실제 AOP 인증을 적용한다.
        authenticate(owner);
        try {
            // 검증(Then): 자기 기업 사업장은 조회된다.
            assertThat(nearbyService.nearby(owner, siteId).siteId()).isEqualTo(siteId);
        } finally {
            SecurityContextHolder.clearContext();
        }
        authenticate(foreign);
        try {
            // 검증(Then): 타 기업 담당자에게는 사업장 존재도 숨긴다.
            assertThatThrownBy(() -> nearbyService.nearby(foreign, siteId))
                    .isInstanceOfSatisfying(CustomException.class,
                            failure -> assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        } finally {
            SecurityContextHolder.clearContext();
        }
        authenticate(consultant);
        try {
            // 검증(Then): 기업 소속이 없는 컨설턴트도 고객 사업장을 조회한다.
            assertThat(nearbyService.nearby(consultant, siteId).siteId()).isEqualTo(siteId);
        } finally {
            SecurityContextHolder.clearContext();
        }
        authenticate(admin);
        try {
            // 검증(Then): 기업 소속이 없는 관리자도 고객 사업장을 조회한다.
            assertThat(nearbyService.nearby(admin, siteId).siteId()).isEqualTo(siteId);
            // 검증(Then): 직원에게도 없는 사업장은 404 도메인 오류로 반환한다.
            assertThatThrownBy(() -> nearbyService.nearby(admin, Long.MAX_VALUE))
                    .isInstanceOfSatisfying(CustomException.class,
                            failure -> assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND));
        } finally {
            SecurityContextHolder.clearContext();
        }
        // 실행(When): 실제 HTTP 인증 필터와 AOP를 함께 통과시키며 역할별 응답을 확인한다.
        String path = "/api/v1/sites/" + siteId + "/nearby";
        mvc.perform(get(path).with(authentication(tokenFor(owner)))).andExpect(status().isOk());
        mvc.perform(get(path).with(authentication(tokenFor(foreign))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SITE_NOT_FOUND"));
        mvc.perform(get(path).with(authentication(tokenFor(consultant)))).andExpect(status().isOk());
        mvc.perform(get(path).with(authentication(tokenFor(admin)))).andExpect(status().isOk());
        // 검증(Then): 이전 MockMvc 요청의 인증이 남아 있어도 익명 요청은 401로 거절한다.
        mvc.perform(get(path).with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/sites/9223372036854775807/nearby").with(authentication(tokenFor(admin))))
                .andExpect(status().isNotFound());
    }

    @Test
    void 대표점_최대반경_밖이어도_부지가_교차하는_습지는_후보로_반환한다() {
        // 준비(Given): 실제 연결이 이번 테스트의 임시 스키마를 바라본다.
        assertThat(jdbc.queryForObject("select current_schema()", String.class)).isEqualTo(SCHEMA);
        // 준비(Given): 사업장의 외래키가 가리킬 가상 기업을 만든다.
        jdbc.update("insert into organization(id,name,plan,contract_status) values (9001,'가상 기업','FREE','NONE')");
        // 준비(Given): 대표점(127,37)을 품고 동쪽 약 7km까지 뻗은 가상 부지를 저장한다.
        Long siteId = jdbc.queryForObject("""
                insert into site(org_id,name,geom,boundary)
                values (9001,'가상 사업장',ST_SetSRID(ST_MakePoint(127,37),4326),ST_Multi(ST_GeomFromText(?,4326)))
                returning id
                """, Long.class, SITE_BOUNDARY);
        // 준비(Given): 저장된 사업장을 도메인 Site로 읽어 후속 공간 조회에 전달한다.
        Site site = sites.findById(siteId).orElseThrow();
        // 실행(When): 공개 보호지역 자료가 전혀 없는 상태의 레이어 요약을 읽는다.
        AreaLayerSummary noData = nearby.areaLayerSummary(site, List.of(1000, 5000));
        // 검증(Then): 자료가 없다는 표시와 0㎡ 면적은 별개로 전달된다.
        assertThat(noData.protectedLayer()).isFalse();
        // 검증(Then): 민감지역 자료 역시 아직 없으므로 존재 표시가 거짓이다.
        assertThat(noData.sensitiveLayer()).isFalse();
        // 검증(Then): 공개 지정이 없을 때도 요청한 반경의 면적 키는 0으로 채워진다.
        assertThat(noData.protectedUnionM2()).containsEntry(1000, 0.0).containsEntry(5000, 0.0);
        // 준비(Given): 실제 지정이 아닌 공개 국립공원 참고 버퍼 종류를 만든다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "NATIONAL_PARK_3KM", "가상 참고 버퍼", false, true);
        // 준비(Given): 대표점 1000m 원 안에 참고 버퍼 도형만 저장한다.
        jdbc.update("""
                insert into protected_area(kind,name,geom,source)
                values ('NATIONAL_PARK_3KM','가상 버퍼',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                """, BUFFER_AREA);
        // 실행(When): 공개 참고 버퍼 외에 실제 지정이 없는 상태의 요약을 읽는다.
        AreaLayerSummary bufferOnly = nearby.areaLayerSummary(site, List.of(1000, 5000));
        // 검증(Then): 참고 버퍼만으로는 보호지역 자료 존재로 표시하지 않는다.
        assertThat(bufferOnly.protectedLayer()).isFalse();
        // 검증(Then): 참고 버퍼만으로는 민감지역 자료 존재로 표시하지 않는다.
        assertThat(bufferOnly.sensitiveLayer()).isFalse();
        // 검증(Then): 원 안의 참고 버퍼도 지정 합집합 면적에는 더하지 않는다.
        assertThat(bufferOnly.protectedUnionM2()).containsEntry(1000, 0.0).containsEntry(5000, 0.0);
        // 준비(Given): 운영자가 공개 참고 버퍼 종류를 민감지역으로 표시한다.
        jdbc.update("update protected_kind set sensitive_area = true where code = ?", "NATIONAL_PARK_3KM");
        // 실행(When): 같은 참고 버퍼만 존재하는 상태에서 레이어와 후보를 다시 읽는다.
        AreaLayerSummary sensitiveBuffer = nearby.areaLayerSummary(site, List.of(1000, 5000));
        List<AreaHit> sensitiveHits = nearby.protectedAreas(site, List.of(1000, 5000));
        // 검증(Then): 참고 버퍼는 보호지역 집계에서 빠지지만 공개 민감 후보에는 남는다.
        assertThat(sensitiveBuffer.protectedLayer()).isFalse();
        assertThat(sensitiveBuffer.sensitiveLayer()).isTrue();
        assertThat(sensitiveBuffer.protectedUnionM2()).containsEntry(5000, 0.0);
        assertThat(sensitiveHits).singleElement().satisfies(hit -> assertThat(hit.sensitiveArea()).isTrue());
        // 준비(Given): 같은 종류를 비공개로 바꾸면 후보와 민감 자료 상태에서 모두 숨긴다.
        jdbc.update("update protected_kind set is_public = false where code = ?", "NATIONAL_PARK_3KM");
        assertThat(nearby.protectedAreas(site, List.of(1000, 5000))).isEmpty();
        assertThat(nearby.areaLayerSummary(site, List.of(1000, 5000)).sensitiveLayer()).isFalse();
        // 준비(Given): 뒤의 후보 조회에는 버퍼가 끼지 않도록 가상 자료를 제거한다.
        jdbc.update("delete from protected_area where kind = ?", "NATIONAL_PARK_3KM");
        // 준비(Given): 같은 종류 코드를 뒤에서 다시 사용할 수 있게 가상 종류도 제거한다.
        jdbc.update("delete from protected_kind where code = ?", "NATIONAL_PARK_3KM");
        // 준비(Given): 민감지역이 아닌 공개 보호지역 종류를 만든다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "TEST_NON_SENSITIVE", "가상 비민감 지정", false, true);
        // 준비(Given): 비민감 지정 도형을 대표점 1000m 원 안에 저장한다.
        jdbc.update("""
                insert into protected_area(kind,name,geom,source)
                values ('TEST_NON_SENSITIVE','가상 비민감',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                """, BUFFER_AREA);
        // 실행(When): 공개 보호지역만 있고 민감지역은 없는 상태의 요약을 읽는다.
        AreaLayerSummary nonSensitiveOnly = nearby.areaLayerSummary(site, List.of(1000, 5000));
        // 검증(Then): 비민감 지정도 실제 보호지역이므로 공개 자료 존재 표시가 참이다.
        assertThat(nonSensitiveOnly.protectedLayer()).isTrue();
        // 검증(Then): 민감 지정은 아직 없어 별도 자료 존재 표시가 거짓이다.
        assertThat(nonSensitiveOnly.sensitiveLayer()).isFalse();
        // 검증(Then): 비민감 지정도 실제 지정이므로 원과 겹친 면적을 센다.
        assertThat(nonSensitiveOnly.protectedUnionM2().get(1000)).isGreaterThan(0.0);
        // 준비(Given): 뒤의 민감 습지 후보 검증에는 비민감 가상 지정을 포함하지 않는다.
        jdbc.update("delete from protected_area where kind = ?", "TEST_NON_SENSITIVE");
        // 준비(Given): 가상 비민감 종류도 정리한다.
        jdbc.update("delete from protected_kind where code = ?", "TEST_NON_SENSITIVE");
        // 준비(Given): 공개 민감 습지 지정의 종류를 추가한다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "WETLAND", "습지보호지역", true, true);
        // 준비(Given): 대표점에서 약 7km 떨어졌지만 긴 부지와 겹치는 가상 습지를 저장한다.
        Long areaId = jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source)
                values ('WETLAND','가상 습지',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                returning id
                """, Long.class, WETLAND);
        // 준비(Given): 비공개 종류를 만들어 조회 결과에서 제외되는지 검사한다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "TEST_PRIVATE", "가상 비공개 보호지역", true, false);
        // 준비(Given): 대표점 바로 주변에 비공개 보호지역 도형을 저장한다.
        Long hiddenAreaId = jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source)
                values ('TEST_PRIVATE','가상 비공개',ST_Multi(ST_GeomFromText(?,4326)),'비공개 출처')
                returning id
                """, Long.class, PRIVATE_AREA);
        // 실행(When): 공개 습지 자료는 있지만 대표점 반경 안에 없을 때의 요약을 읽는다.
        AreaLayerSummary zeroNearby = nearby.areaLayerSummary(site, List.of(1000, 5000));
        // 검증(Then): 공개 보호지역과 민감지역 자료 자체는 있으므로 존재 표시는 참이다.
        assertThat(zeroNearby.protectedLayer()).isTrue();
        // 검증(Then): 공개 습지는 민감 지정이므로 민감지역 자료 존재 표시도 참이다.
        assertThat(zeroNearby.sensitiveLayer()).isTrue();
        // 검증(Then): 자료가 있어도 지정이 원 밖이면 합집합 면적은 두 반경 모두 0㎡다.
        assertThat(zeroNearby.protectedUnionM2()).containsEntry(1000, 0.0).containsEntry(5000, 0.0);
        // 준비(Given): 부지와 교차하지만 대표점 5000m 원 안에도 있는 공개 지정을 추가한다.
        Long nearAreaId = jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source)
                values ('WETLAND','가상 근접 습지',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                returning id
                """, Long.class, NEAR_AREA);
        // 검증(Then): 저장된 사업장에는 실제 테스트 부지가 들어 있다.
        assertThat(site.boundary()).isNotNull();
        // 검증(Then): 대표점은 습지 밖이다.
        assertThat(jdbc.queryForObject("select ST_Intersects(s.geom,p.geom) from site s cross join protected_area p where s.id=? and p.id=?",
                Boolean.class, siteId, areaId)).isFalse();
        // 검증(Then): 부지와 습지는 실제로 교차한다.
        assertThat(jdbc.queryForObject("select ST_Intersects(s.boundary,p.geom) from site s cross join protected_area p where s.id=? and p.id=?",
                Boolean.class, siteId, areaId)).isTrue();
        // 검증(Then): 대표점과 습지의 지리 거리(m)는 최대 반경 5000m 밖이다.
        assertThat(jdbc.queryForObject("select ST_Distance(s.geom::geography,p.geom::geography) from site s cross join protected_area p where s.id=? and p.id=?",
                Double.class, siteId, areaId)).isGreaterThan(5000.0);

        // 검증(Then): 비공개 도형은 대표점 1000m 원 안이므로 거리 필터만 적용하면 누출된다.
        assertThat(jdbc.queryForObject("select ST_DWithin(s.geom::geography,p.geom::geography,1000) from site s cross join protected_area p where s.id=? and p.id=?",
                Boolean.class, siteId, hiddenAreaId)).isTrue();
        // 실행(When): 대표점 기준 1000m·5000m 원과 부지 교차를 함께 고려해 후보를 찾는다.
        List<AreaHit> hits = nearby.protectedAreas(site, List.of(1000, 5000));

        // 검증(Then): 비공개 지정은 빠지고 근접 지정과 원 밖 부지 교차 지정만 남는다.
        assertThat(hits).hasSize(2);
        // 검증(Then): 근접 지정은 대표점 원과 양수 면적만큼 실제로 겹친다.
        AreaHit nearHit = hits.stream().filter(value -> value.candidate().id() == nearAreaId).findFirst().orElseThrow();
        // 검증(Then): 근접 지정은 1000m 반경 안에서 찾았고 원과의 교차 면적도 양수다.
        assertThat(nearHit.candidate().inRadius(1000)).isTrue();
        // 검증(Then): 실제 교차 면적 계산이 0으로 대체되지 않았음을 확인한다.
        assertThat(nearHit.overlapM2().get(1000)).isGreaterThan(0.0);
        // 검증(Then): 원 밖 부지 교차 지정의 위치와 메타데이터를 별도로 확인한다.
        AreaHit hit = hits.stream().filter(value -> value.candidate().id() == areaId).findFirst().orElseThrow();
        // 검증(Then): 후보의 번호와 종류는 가상 습지 지정을 가리킨다.
        assertThat(hit.candidate().id()).isEqualTo(areaId);
        // 검증(Then): 조회된 종류는 WETLAND 그대로다.
        assertThat(hit.candidate().kind()).isEqualTo("WETLAND");
        // 검증(Then): 대표점 자체는 습지 안에 있지 않다.
        assertThat(hit.candidate().pointInside()).isFalse();
        // 검증(Then): 부지 경계 교차 결과는 참이다.
        assertThat(hit.candidate().boundaryIntersects()).isTrue();
        // 검증(Then): 부지 교차 때문에 inside는 참이다.
        assertThat(hit.candidate().inside()).isTrue();
        // 검증(Then): inside가 참이어도 대표점 거리는 최대 반경 밖의 실측값이다.
        assertThat(hit.candidate().distanceM()).isGreaterThan(5000.0);
        // 검증(Then): 대표점 기준 5000m 원의 지정 건수에는 이 후보를 넣지 않는다.
        assertThat(hit.candidate().inRadius(5000)).isFalse();
        // 검증(Then): 최대 원과 습지가 겹치지 않아 면적은 0㎡다.
        assertThat(hit.overlapM2()).containsEntry(5000, 0.0);
        // 검증(Then): 종류 이름은 저장된 공개 메타데이터와 일치한다.
        assertThat(hit.kindName()).isEqualTo("습지보호지역");
        // 검증(Then): 지정 이름은 가상 습지다.
        assertThat(hit.name()).isEqualTo("가상 습지");
        // 검증(Then): 민감 지정 여부는 보호지역 종류 표의 값이다.
        assertThat(hit.sensitiveArea()).isTrue();
        // 검증(Then): 출처는 가상 자료의 출처 그대로다.
        assertThat(hit.source()).isEqualTo("가상 출처");
        // 준비(Given): 같은 근접 습지 도형을 다시 지정해 면적 중복 제거를 검사한다.
        jdbc.update("""
                insert into protected_area(kind,name,geom,source)
                values ('WETLAND','중복 가상 습지',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                """, NEAR_AREA);
        // 준비(Given): 국립공원 3km 참고 버퍼를 공개 종류로 추가한다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "NATIONAL_PARK_3KM", "가상 참고 버퍼", false, true);
        // 준비(Given): 근접 습지와 떨어진 버퍼를 1000m 원 안에 추가한다.
        jdbc.update("""
                insert into protected_area(kind,name,geom,source)
                values ('NATIONAL_PARK_3KM','가상 버퍼',ST_Multi(ST_GeomFromText(?,4326)),'가상 출처')
                """, BUFFER_AREA);
        // 실행(When): 중복 지정과 참고 버퍼가 있는 상태에서 합집합 면적을 다시 읽는다.
        AreaLayerSummary withDuplicates = nearby.areaLayerSummary(site, List.of(1000, 5000));
        // 검증(Then): 두 번 지정한 같은 습지는 합집합 면적에서 한 번만 센다.
        assertThat(withDuplicates.protectedUnionM2().get(1000))
                .isCloseTo(nearHit.overlapM2().get(1000), within(1.0));
        // 검증(Then): 별도로 놓인 국립공원 참고 버퍼도 지정 합집합 면적에 더하지 않는다.
        assertThat(withDuplicates.protectedUnionM2().get(5000))
                .isCloseTo(nearHit.overlapM2().get(5000), within(1.0));
        // 준비(Given): AOP 권한 검사가 읽을 가상 기업 담당자를 만든다.
        Actor actor = new Actor(9001L, MemberRole.CORP, 9001L);
        // 준비(Given): 외부 인증 서버 없이 서명 검증이 필요 없는 가상 JWT 값을 만든다.
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").claim("sub", "test-member").build();
        // 준비(Given): 기업 역할 권한과 가상 요청자를 현재 테스트 스레드에 넣는다.
        SecurityContextHolder.getContext().setAuthentication(new ActorAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_CORP")), actor));
        SiteNearbyView view;
        try {
            // 실행(When): 실제 설정·공간·보호종 컴포넌트가 연결된 서비스를 소유 기업 요청자로 조회한다.
            view = nearbyService.nearby(actor, siteId);
        } finally {
            // 정리: 다음 합성 테스트에 이 가상 인증이 남지 않도록 스레드 정보를 지운다.
            SecurityContextHolder.clearContext();
        }
        // 검증(Then): V27 기본 설정의 1·5·10km 원이 서비스 결과에 적용된다.
        assertThat(view.radiiM()).containsExactly(1000, 5000, 10000);
        // 검증(Then): 국립공원 참고 버퍼를 제외한 세 실제 지정만 목록에 남는다.
        assertThat(view.protectedAreas()).hasSize(3);
        // 검증(Then): 세 습지는 모두 민감 지정으로 별도 목록에도 남는다.
        assertThat(view.sensitiveAreas()).hasSize(3);
        // 검증(Then): 보호종 수는 최소 공개 반경 이상인 5km·10km에 대해서만 전달된다.
        assertThat(view.species()).extracting(SiteNearbyView.SpeciesCount::radiusM).containsExactly(5000, 10000);
        // 검증(Then): 관측 자료가 없다는 표시와 고유종 0은 구분된다.
        assertThat(view.speciesLayer()).isFalse();
    }

    @Test
    void 전체_프로젝트_관측을_반경별_고유_보호종으로_세고_위치_자료_유무를_구분한다() {
        // 준비(Given): 프로젝트 외래키에 필요한 가상 행정구역을 임시 스키마에 만든다.
        jdbc.update("""
                insert into admin_region(code,name,full_name,level,geom,source)
                values ('SITE-SPECIES-EMD','가상 지역','가상 전체 지역','EMD',
                        ST_Multi(ST_GeomFromText('POLYGON((126 36,128 36,128 38,126 38,126 36))',4326)),'가상 출처')
                """);
        // 준비(Given): 소유 기업과 타 기업을 서로 다른 번호로 만든다.
        jdbc.update("insert into organization(id,name,plan,contract_status) values (9401,'관측 소유 기업','FREE','NONE')");
        // 준비(Given): 전체 프로젝트 집계에 포함될 다른 기업을 만든다.
        jdbc.update("insert into organization(id,name,plan,contract_status) values (9402,'관측 타 기업','FREE','NONE')");
        // 준비(Given): 첫 기업의 고객 프로젝트 번호를 받는다.
        Long ownProject = jdbc.queryForObject("""
                insert into customer_project(org_id,region_code,start_month)
                values (9401,'SITE-SPECIES-EMD','2026-01') returning id
                """, Long.class);
        // 준비(Given): 두 번째 기업의 고객 프로젝트 번호도 받는다.
        Long foreignProject = jdbc.queryForObject("""
                insert into customer_project(org_id,region_code,start_month)
                values (9402,'SITE-SPECIES-EMD','2026-01') returning id
                """, Long.class);
        // 준비(Given): I급 종은 같은 KTSN 관측을 여러 번 넣어 고유종 수를 확인한다.
        jdbc.update("insert into species(ktsn,korean_name,endangered_grade,source) values ('SITE-K1','가상 1종','I','가상 도감')");
        // 준비(Given): 관측의 II 등급과 달라도 종 목록의 I 등급을 따를 종을 만든다.
        jdbc.update("insert into species(ktsn,korean_name,endangered_grade,source) values ('SITE-K2','가상 2종','I','가상 도감')");
        // 준비(Given): 등급 없는 종은 반경 안에 있어도 보호종 수에 넣지 않는다.
        jdbc.update("insert into species(ktsn,korean_name,source) values ('SITE-K3','가상 일반종','가상 도감')");
        // 준비(Given): 소유 기업에 좌표 없는 관측만 먼저 넣어 자료 없음과 결과 0을 구분한다.
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision)
                values (?,1,1,'가상 1종','SITE-K1',DATE '2026-01-01','DAY')
                """, ownProject);
        // 실행(When): 좌표 없는 기록만 있을 때 전체 자료 상태를 읽는다.
        NearbySpeciesSummary noPosition = speciesNearby.summarize(37.0, 127.0, List.of(1000, 5000));
        // 검증(Then): 지도에 올릴 수 있는 관측 좌표가 없으므로 자료 없음이다.
        assertThat(noPosition.datasetPresent()).isFalse();
        // 검증(Then): 두 반경 모두 보호종 수는 0이다.
        assertThat(noPosition.counts()).containsExactly(new NearbySpeciesSummary.Count(1000, 0, 0, 0),
                new NearbySpeciesSummary.Count(5000, 0, 0, 0));
        // 준비(Given): 다른 기업의 I급 보호종 관측을 대표점 가까이에 넣는다.
        observation(foreignProject, 1, "SITE-K1", null, 127.001, 37.0);
        // 실행(When): 사업장 기업과 무관하게 위치가 있는 전체 프로젝트 집계를 읽는다.
        NearbySpeciesSummary foreignOnly = speciesNearby.summarize(37.0, 127.0, List.of(1000, 5000));
        // 검증(Then): 위치가 있는 외부 기업 관측은 자료 존재와 1종 집계에 반영된다.
        assertThat(foreignOnly.datasetPresent()).isTrue();
        assertThat(foreignOnly.counts().get(1)).isEqualTo(new NearbySpeciesSummary.Count(5000, 1, 1, 0));
        // 준비(Given): 같은 I급 종을 1000m 안에서 두 번 관측한다.
        observation(ownProject, 2, "SITE-K1", null, 127.001, 37.0);
        // 준비(Given): 중복 KTSN의 두 번째 관측도 고유종으로는 한 번만 세야 한다.
        observation(ownProject, 3, "SITE-K1", null, 127.002, 37.0);
        // 준비(Given): 5000m 안, 1000m 밖의 종은 관측이 II여도 종 목록의 I 등급이다.
        observation(ownProject, 4, "SITE-K2", "II", 127.03, 37.0);
        // 준비(Given): 등급 없는 종은 가까워도 보호종 집계에서 제외한다.
        observation(ownProject, 5, "SITE-K3", null, 127.001, 37.0);
        // 준비(Given): 최대 원 밖의 관측은 반경 집계에서 제외한다.
        observation(ownProject, 6, "SITE-K1", null, 127.2, 37.0);
        // 실행(When): 두 대표점 원에 들어온 모든 기업의 고유 보호종 수를 읽는다.
        NearbySpeciesSummary counted = speciesNearby.summarize(37.0, 127.0, List.of(1000, 5000));
        // 검증(Then): 1000m 원의 기업 간 중복 K1 관측은 I급 한 종이다.
        assertThat(counted.counts().get(0)).isEqualTo(new NearbySpeciesSummary.Count(1000, 1, 1, 0));
        // 검증(Then): 5000m 원의 K1과 K2는 모두 종 목록 기준 I급이다.
        assertThat(counted.counts().get(1)).isEqualTo(new NearbySpeciesSummary.Count(5000, 2, 2, 0));
        // 준비(Given): 종 목록 등급이 없는 K3에 관측 등급 II를 부여한다.
        observation(ownProject, 8, "SITE-K3", "II", 127.001, 37.0);
        // 실행(When): 관측 등급만 있는 종이 보호종 수에 추가되는지 확인한다.
        NearbySpeciesSummary observationOnlyGrade = speciesNearby.summarize(37.0, 127.0, List.of(1000, 5000));
        // 검증(Then): 종 목록에서 보호종이 아니므로 K3은 집계되지 않는다.
        assertThat(observationOnlyGrade.counts().get(1))
                .isEqualTo(new NearbySpeciesSummary.Count(5000, 2, 2, 0));
        // 준비(Given): 같은 K2의 추가 관측에 I 등급을 넣어 I·II 혼합 중복을 만든다.
        observation(ownProject, 7, "SITE-K2", "I", 127.031, 37.0);
        // 실행(When): 혼합 등급 관측이 있어도 KTSN은 한 번만 세어 다시 집계한다.
        NearbySpeciesSummary mixedGrades = speciesNearby.summarize(37.0, 127.0, List.of(1000, 5000));
        // 검증(Then): K2의 관측 등급이 섞여도 종 목록의 I급 한 종으로 센다.
        assertThat(mixedGrades.counts().get(1)).isEqualTo(new NearbySpeciesSummary.Count(5000, 2, 2, 0));
        // 정리: 전체 프로젝트 집계가 다른 테스트의 자료 유무 판정에 영향을 주지 않게 가상 관측을 지운다.
        jdbc.update("delete from species_observation where project_id in (?,?)", ownProject, foreignProject);
        jdbc.update("delete from customer_project where id in (?,?)", ownProject, foreignProject);
        jdbc.update("delete from species where ktsn like 'SITE-K%'");
        jdbc.update("delete from organization where id in (9401,9402)");
        jdbc.update("delete from admin_region where code = ?", "SITE-SPECIES-EMD");
    }

    @Test
    void 정밀한_원은_경계의_작은_지정을_포함하고_개별_면적과_합집합이_일치한다() {
        // 준비(Given): 다른 합성 도형과 멀리 떨어진 기업과 대표점 사업장을 만든다.
        jdbc.update("insert into organization(id,name,plan,contract_status) values (9601,'정밀도 가상 기업','FREE','NONE')");
        Long siteId = jdbc.queryForObject("""
                insert into site(org_id,name,geom)
                values (9601,'정밀도 가상 사업장',ST_SetSRID(ST_MakePoint(120,30),4326)) returning id
                """, Long.class);
        Site site = sites.findById(siteId).orElseThrow();
        // 준비(Given): 5km 원의 기본 8분할 다각형이 깎아내는 11.25도 방향에 작은 지정을 둔다.
        jdbc.update("insert into protected_kind(code,name,sensitive_area,is_public) values (?,?,?,?)",
                "TEST_EDGE_32", "정밀도 가상 지정", false, true);
        Long edgeId = jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source)
                select 'TEST_EDGE_32','경계 작은 지정',
                       ST_Multi(ST_Buffer(ST_Project(s.geom::geography,4985,pi()/16),3,'quad_segs=32')::geometry),
                       '가상 출처'
                from site s where s.id = ? returning id
                """, Long.class, siteId);
        // 실행(When): 실제 거리는 5km 안인 작은 지정의 원 교차를 조회한다.
        AreaHit edge = nearby.protectedAreas(site, List.of(5000)).stream()
                .filter(hit -> hit.candidate().id() == edgeId).findFirst().orElseThrow();
        AreaLayerSummary edgeSummary = nearby.areaLayerSummary(site, List.of(5000));
        // 검증(Then): 작은 지정도 양의 면적을 가지며 합집합과 개별 교차 면적이 일치한다.
        assertThat(edge.candidate().distanceM()).isLessThan(5000.0);
        assertThat(edge.overlapM2().get(5000)).isGreaterThan(0.0);
        assertThat(edgeSummary.protectedUnionM2().get(5000))
                .isCloseTo(edge.overlapM2().get(5000), within(0.1));
        // 준비(Given): 원 전체를 덮는 두 번째 지정을 넣어 원 면적과 합집합을 비교한다.
        Long fullId = jdbc.queryForObject("""
                insert into protected_area(kind,name,geom,source)
                select 'TEST_EDGE_32','원 전체 지정',
                       ST_Multi(ST_Buffer(s.geom::geography,7000,'quad_segs=32')::geometry),
                       '가상 출처'
                from site s where s.id = ? returning id
                """, Long.class, siteId);
        Double circleArea = jdbc.queryForObject("""
                select ST_Area(ST_Buffer(geom::geography,5000,'quad_segs=32'))
                from site where id = ?
                """, Double.class, siteId);
        // 실행(When): 큰 지정의 개별 교차와 두 지정의 합집합을 다시 구한다.
        AreaHit full = nearby.protectedAreas(site, List.of(5000)).stream()
                .filter(hit -> hit.candidate().id() == fullId).findFirst().orElseThrow();
        AreaLayerSummary fullSummary = nearby.areaLayerSummary(site, List.of(5000));
        // 검증(Then): 완전히 덮인 원의 면적과 개별·합집합 면적이 동일하다.
        assertThat(full.overlapM2().get(5000)).isCloseTo(circleArea, within(10.0));
        assertThat(fullSummary.protectedUnionM2().get(5000)).isCloseTo(circleArea, within(10.0));
    }

    private void observation(long projectId, int rowNo, String ktsn, String grade, double lng, double lat) {
        // 1) 한 기업 프로젝트에만 가상 위치가 있는 관측 행을 추가한다.
        jdbc.update("""
                insert into species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,
                                                observed_on,observed_precision,geom)
                values (?,1,?,'가상 종',?,?,DATE '2026-01-01','DAY',ST_SetSRID(ST_MakePoint(?,?),4326))
                """, projectId, rowNo, ktsn, grade, lng, lat);
    }

    private void authenticate(Actor actor) {
        // 1) 현재 테스트 스레드에 가상 인증 토큰을 설정한다.
        SecurityContextHolder.getContext().setAuthentication(tokenFor(actor));
    }

    private ActorAuthenticationToken tokenFor(Actor actor) {
        // 1) 외부 인증 서버 없이 현재 테스트 전용 가상 JWT를 만든다.
        Jwt jwt = Jwt.withTokenValue("test-token").header("alg", "none").claim("sub", "test-member").build();
        // 2) 요청자의 역할과 기업 번호를 실제 권한 AOP가 읽는 인증 토큰에 담는다.
        return new ActorAuthenticationToken(jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + actor.role().name())), actor);
    }

    private static Path emptyDirectory() {
        try {
            // 1) 외부 회사 자료를 읽지 않도록 빈 임시 폴더를 만든다.
            return Files.createTempDirectory("terre-site-nearby-test-");
        } catch (IOException e) {
            // 2) 임시 폴더 생성 실패는 테스트 준비 실패로 알린다.
            throw new IllegalStateException(e);
        }
    }
}
