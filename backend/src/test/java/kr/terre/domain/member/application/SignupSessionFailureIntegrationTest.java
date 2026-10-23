package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;
import kr.terre.domain.member.model.TokenStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 가입 중 로그인 세션 저장(Redis)이 실패하면 기업·회원도 DB 에 남지 않는지 실제 DB 로 확인하는 통합 테스트.
 * 주의: 실제 DB(.env 의 로컬 개발 DB)에 쓰므로 개발 DB 에서만 실행한다. 테스트가 남긴 행이 있으면 끝에 지운다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class SignupSessionFailureIntegrationTest {

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;

	// 토큰 저장소(Redis)를 가짜로 바꿔 "연결 실패"를 흉내 낸다
	@MockitoBean
	TokenStore tokenStore;

	// 매번 겹치지 않는 이메일 · 회사 이름(정리할 때 이 값으로 찾는다)
	private final String email = "it-" + UUID.randomUUID() + "@it.test";
	private final String orgName = "it-org-" + UUID.randomUUID();

	@AfterEach
	void 남은_행을_지운다() {
		// 정리: 테스트가 남긴 회원 -> 기업 순서로 지운다(외래키 순서). 수정 뒤에는 지울 것이 없어야 정상이다
		jdbc.update("delete from member where email = ?", email);
		jdbc.update("delete from organization where name = ?", orgName);
	}

	@Test
	void 가입_중_세션_저장이_실패하면_503_이고_기업과_회원이_DB_에_남지_않는다() throws Exception {
		// 준비(Given): 액세스 jti 를 저장하려 하면 저장소 연결 실패 예외가 난다(Redis 장애)
		willThrow(new DataAccessResourceFailureException("redis down"))
				.given(tokenStore).saveAccess(anyString(), anyLong(), any(Duration.class));
		String body = "{\"email\":\"" + email + "\",\"password\":\"fake-pass-1234\",\"name\":\"it-user\","
				+ "\"orgName\":\"" + orgName + "\",\"agreedTerms\":true}";

		// 실행(When): 가입을 요청한다
		mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
				// 검증(Then): 저장소 장애는 503 SERVICE_UNAVAILABLE 로 답한다
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

		// 검증(Then): 실패라고 답했으니 회원과 기업이 하나도 남지 않아야 같은 정보로 다시 가입할 수 있다
		assertThat(jdbc.queryForObject("select count(*) from member where email = ?", Integer.class, email))
				.as("남은 회원 수").isZero();
		assertThat(jdbc.queryForObject("select count(*) from organization where name = ?", Integer.class, orgName))
				.as("남은 기업 수").isZero();
	}
}
