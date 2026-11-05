package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 실제 별도 트랜잭션의 수정·삭제가 겹쳐도 삭제된 사업장이 되살아나지 않는지 확인한다. */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class SiteConcurrentWriteIntegrationTest {

	private static final Path COMPANY_DIR = Path.of("build", "site-concurrent-it-" + UUID.randomUUID(), "empty");
	private static final String REQUEST = """
			{"name":"동시 수정 합성 사업장","boundary":{"type":"Polygon","coordinates":[
			 [[127.0,37.5],[127.1,37.5],[127.1,37.6],[127.0,37.6],[127.0,37.5]]
			]}}
			""";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@MockitoBean SiteGeometryCalculator geometry;

	private long orgId;
	private long siteId;
	private ActorAuthenticationToken token;

	@DynamicPropertySource
	static void excludeCompanyFiles(DynamicPropertyRegistry properties) {
		properties.add("terre.company-dir", () -> COMPANY_DIR.toAbsolutePath().toString());
	}

	@BeforeEach
	void 합성_기업과_사업장을_준비한다() {
		orgId = jdbc.queryForObject("insert into organization (name, plan, contract_status) values (?, ?, ?) returning id",
				Long.class, "합성 동시 요청 시험 기업 " + UUID.randomUUID(), "FREE", "ACTIVE");
		siteId = jdbc.queryForObject("""
				insert into site (org_id, name, geom, area_ha)
				values (?, ?, ST_SetSRID(ST_MakePoint(127.0, 37.5), 4326), 1.23) returning id
				""", Long.class, orgId, "기존 합성 사업장");
		Jwt jwt = Jwt.withTokenValue("site-concurrent-test").header("alg", "none").subject("1").build();
		token = new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_CORP")),
				new Actor(1L, MemberRole.CORP, orgId));
	}

	@AfterEach
	void 이_테스트의_사업장과_기업만_삭제한다() {
		jdbc.update("delete from site where org_id = ?", orgId);
		jdbc.update("delete from organization where id = ?", orgId);
	}

	@Test
	void 수정_중_삭제돼도_사업장이_되살아나지_않고_두_요청이_끝난다() throws Exception {
		CountDownLatch measuring = new CountDownLatch(1);
		CountDownLatch resumePut = new CountDownLatch(1);
		given(geometry.measure(any(SiteBoundary.class))).willAnswer(invocation -> {
			measuring.countDown();
			if (!resumePut.await(15, TimeUnit.SECONDS)) {
				throw new IllegalStateException("합성 PUT 재개 대기 시간이 지났습니다.");
			}
			return Optional.of(new GeometryMetrics(new BigDecimal("1.23"), 37.55, 127.05));
		});

		ExecutorService workers = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> putRequest = workers.submit(() -> mvc.perform(put("/api/v1/sites/{id}", siteId)
					.with(authentication(token)).contentType(MediaType.APPLICATION_JSON).content(REQUEST)).andReturn());
			assertThat(measuring.await(5, TimeUnit.SECONDS)).as("소유권 확인 뒤 영역 계산에 도달한다").isTrue();
			Future<MvcResult> deleteRequest = workers.submit(() -> mvc.perform(delete("/api/v1/sites/{id}", siteId)
					.with(authentication(token))).andReturn());
			MvcResult deleteResult = deleteRequest.get(5, TimeUnit.SECONDS);
			resumePut.countDown();

			MvcResult putResult = putRequest.get(5, TimeUnit.SECONDS);
			assertAll(
					() -> assertThat(putResult.getResponse().getStatus()).as("수정 요청").isEqualTo(200),
					() -> assertThat(deleteResult.getResponse().getStatus()).as("삭제 요청").isEqualTo(204),
					() -> assertThat(jdbc.queryForObject("select deleted_at is not null from site where id = ?",
							Boolean.class, siteId)).as("수정이 끝나도 소프트 삭제 표시를 유지한다").isTrue());
			mvc.perform(get("/api/v1/sites/{id}", siteId).with(authentication(token)))
					.andExpect(status().isNotFound());
		} finally {
			resumePut.countDown();
			workers.shutdownNow();
			if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
				throw new AssertionError("합성 동시 요청 실행기가 종료되지 않았습니다.");
			}
		}
	}
}
