package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 관리자 두 명이 거의 같은 시각에 공시 기준을 등록할 때, 먼저 저장된 값이 덮이지 않고 뒤 요청은 409 가 되는지 본다.
 * 여러 스레드가 각자 커밋해야 하므로 테스트 트랜잭션(롤백)을 쓰지 않고, 만든 시험 코드는 앞뒤에서 직접 지운다.
 */
@Tag("integration")
@SpringBootTest
class AdminFrameworkRegisterConcurrencyIntegrationTest {

	// 어떤 DB 에도 없는 시험 전용 코드. 같은 코드 동시 등록에 쓴다.
	private static final String RACE_CODE = "ZZRACE1";
	// 원문은 다르지만 정규화하면 같은 "ZZRACE2"가 되는 시험 전용 코드 두 개. 키 충돌 동시 등록에 쓴다.
	private static final String SIMILAR_CODE_A = "ZZ_RACE2";
	private static final String SIMILAR_CODE_B = "zz race2";
	// 두 스레드가 "확인 단계"를 모두 지날 때까지 서로 기다리는 최대 시간(초). 잠금으로 줄을 세우면 여기서 풀린다.
	private static final long CHECK_WAIT_SECONDS = 3;

	@Autowired AdminFrameworkService adminFrameworkService;
	@Autowired JdbcTemplate jdbc;
	// 실제 저장소를 감싸서, 확인 단계에서 두 스레드를 맞물리게 할 수 있게 한다(나머지 동작은 실제 그대로).
	@MockitoSpyBean FrameworkRepository frameworkRepository;

	@BeforeEach
	@AfterEach
	void 시험_코드를_지운다() {
		// 테스트가 커밋한 시험 코드를 앞뒤에서 지워 다른 테스트 · 개발 DB 에 남지 않게 한다.
		jdbc.update("delete from framework where code in (?, ?, ?)", RACE_CODE, SIMILAR_CODE_A, SIMILAR_CODE_B);
	}

	@Test
	void 같은_코드를_동시에_등록하면_하나만_성공하고_나머지는_409이며_먼저_저장된_값이_남는다() throws Exception {
		// 준비(Given): 두 스레드가 모두 "없는 코드"라고 확인한 뒤에야 저장으로 넘어가게 맞물린다(리뷰 재현과 같은 순서).
		CountDownLatch bothChecked = new CountDownLatch(2);
		doAnswer(invocation -> {
			// 1) 실제 DB 에 코드가 있는지 확인하고
			Object exists = invocation.callRealMethod();
			// 2) 다른 스레드도 확인을 마칠 때까지 잠깐 기다린다(줄을 세우는 구현이면 시간이 지나 풀린다)
			bothChecked.countDown();
			bothChecked.await(CHECK_WAIT_SECONDS, TimeUnit.SECONDS);
			return exists;
		}).when(frameworkRepository).existsByCode(anyString());

		// 실행(When): 같은 코드를 이름만 다르게 두 스레드에서 동시에 등록한다.
		List<Object> outcomes = runConcurrently(
				() -> adminFrameworkService.register(new Framework(RACE_CODE, "first", "1", 91)),
				() -> adminFrameworkService.register(new Framework(RACE_CODE, "second", "2", 92)));

		// 검증(Then): 하나만 성공해야 한다.
		List<Framework> succeeded = outcomes.stream().filter(Framework.class::isInstance).map(Framework.class::cast).toList();
		assertThat(succeeded).as("두 요청의 결과: %s", outcomes).hasSize(1);
		// 검증(Then): 나머지는 409(FRAMEWORK_ALREADY_EXISTS)여야 한다(조용한 덮어쓰기나 503 이 아니라).
		assertThat(outcomes).filteredOn(CustomException.class::isInstance)
				.as("두 요청의 결과: %s", outcomes)
				.singleElement()
				.satisfies(error -> assertThat(((CustomException) error).getErrorCode())
						.isEqualTo(ErrorCode.FRAMEWORK_ALREADY_EXISTS));
		// 검증(Then): DB 에는 성공한 요청의 이름 · 판 · 정렬이 그대로 남아 있어야 한다.
		var row = jdbc.queryForMap("select name, version, sort from framework where code = ?", RACE_CODE);
		assertThat(row.get("name")).isEqualTo(succeeded.get(0).name());
		assertThat(row.get("version")).isEqualTo(succeeded.get(0).version());
		assertThat(row.get("sort")).isEqualTo(succeeded.get(0).sort());
	}

	@Test
	void 정규화하면_같아지는_두_코드를_동시에_등록하면_하나만_남고_나머지는_409이다() throws Exception {
		// 준비(Given): 두 스레드가 모두 "키가 겹치는 코드가 없다"고 기준표를 읽은 뒤에야 저장으로 넘어가게 맞물린다.
		//    원문 코드가 달라 기본키로는 막히지 않으므로, 확인과 저장 사이를 줄 세우지 않으면 둘 다 들어간다.
		CountDownLatch bothRead = new CountDownLatch(2);
		doAnswer(invocation -> {
			// 1) 실제 DB 의 기준표를 읽고
			Object frameworks = invocation.callRealMethod();
			// 2) 다른 스레드도 읽기를 마칠 때까지 잠깐 기다린다(줄을 세우는 구현이면 시간이 지나 풀린다)
			bothRead.countDown();
			bothRead.await(CHECK_WAIT_SECONDS, TimeUnit.SECONDS);
			return frameworks;
		}).when(frameworkRepository).findAll();

		// 실행(When): 엑셀 검사에서 같은 코드로 읽히는 "ZZ_RACE2"와 "zz race2"를 두 스레드에서 동시에 등록한다.
		List<Object> outcomes = runConcurrently(
				() -> adminFrameworkService.register(new Framework(SIMILAR_CODE_A, "underscore", "1", 93)),
				() -> adminFrameworkService.register(new Framework(SIMILAR_CODE_B, "space", "2", 94)));

		// 검증(Then): 하나만 성공하고, 나머지는 409(FRAMEWORK_CODE_CONFLICT)여야 한다.
		assertThat(outcomes).filteredOn(Framework.class::isInstance).as("두 요청의 결과: %s", outcomes).hasSize(1);
		assertThat(outcomes).filteredOn(CustomException.class::isInstance)
				.as("두 요청의 결과: %s", outcomes)
				.singleElement()
				.satisfies(error -> assertThat(((CustomException) error).getErrorCode())
						.isEqualTo(ErrorCode.FRAMEWORK_CODE_CONFLICT));
		// 검증(Then): DB 에도 둘 중 하나만 남아야 한다(둘 다 남으면 엑셀 검사가 그 키의 행을 모두 건너뛴다).
		assertThat(jdbc.queryForObject("select count(*) from framework where code in (?, ?)", Integer.class,
				SIMILAR_CODE_A, SIMILAR_CODE_B)).isEqualTo(1);
	}

	/** 작업들을 각자의 스레드에서 ADMIN 으로 동시에 실행하고, 결과(반환값 또는 던진 예외)를 순서대로 모은다. */
	private List<Object> runConcurrently(Callable<?>... tasks) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
		try {
			// 1) 모든 스레드가 준비될 때까지 출발을 막아 거의 같은 시각에 시작하게 한다
			CountDownLatch start = new CountDownLatch(1);
			List<Future<Object>> futures = new ArrayList<>();
			for (Callable<?> task : tasks) {
				futures.add(pool.submit(() -> {
					// 2) 권한 AOP(@RequireRole)가 이 스레드에서도 ADMIN 으로 보도록 로그인 정보를 넣는다
					SecurityContextHolder.getContext().setAuthentication(adminToken());
					try {
						start.await();
						return task.call();
					} catch (Exception e) {
						// 3) 예외도 결과로 모아 검증에서 본다
						return e;
					} finally {
						SecurityContextHolder.clearContext();
					}
				}));
			}
			start.countDown();
			// 4) 각 결과를 기다려 모은다(무한정 기다리지 않게 시간 제한을 둔다)
			List<Object> outcomes = new ArrayList<>();
			for (Future<Object> future : futures) {
				outcomes.add(future.get(30, TimeUnit.SECONDS));
			}
			return outcomes;
		} finally {
			pool.shutdownNow();
		}
	}

	// ADMIN 역할로 로그인한 것처럼 흉내 내는 토큰. subject 값은 임의의 회원 번호다.
	private static ActorAuthenticationToken adminToken() {
		Jwt jwt = Jwt.withTokenValue("admin-framework-race").header("alg", "none").subject("1").build();
		return new ActorAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")),
				new Actor(1L, MemberRole.ADMIN, null));
	}
}
