package kr.terre.domain.member.application;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.domain.member.model.UserType;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 회원의 첫 설정 요청이 동시에 들어와도 1번만 처리되는지 실제 DB 로 확인하는 통합 테스트.
 * 경합을 확실히 만들려고, 회원 조회(findById · findByIdForUpdate)를 마친 두 요청이 서로를 잠깐 기다렸다가 함께 다음 단계로 가게 한다.
 * 조회 메서드 이름을 정확히 비교하므로, 조회 메서드 이름을 바꾸면 이 시험용 설정도 함께 고쳐야 한다(안 그러면 대기가 빠져 거짓으로 통과할 수 있다).
 * 주의: 실제 DB(.env 의 로컬 개발 DB)에 쓰므로 개발 DB 에서만 실행한다. 이 테스트가 만든 행만 지우고, framework 의 TNFD · GRI101 행은 남긴다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, classes = {
		kr.terre.TerreBackendApplication.class, OnboardingConcurrencyIntegrationTest.SyncConfig.class })
class OnboardingConcurrencyIntegrationTest {

	// 경합을 반복해서 겪어 볼 횟수(새 회원으로 매번 처음부터)
	private static final int ROUNDS = 30;

	// 두 요청이 "조회를 마친 시점"을 맞추는 신호. 라운드마다 새로 꽂는다(null 이면 기다리지 않는다)
	static volatile CountDownLatch lookupDone;

	@Autowired
	OnboardingService onboardingService;
	@Autowired
	JdbcTemplate jdbc;

	// 이 테스트가 만든 행만 지우려고 번호를 기억해 둔다
	private final List<Long> memberIds = new ArrayList<>();
	private final List<Long> orgIds = new ArrayList<>();

	@BeforeEach
	void 공시_기준_코드를_보장한다() {
		// 준비(Given): framework 표에 TNFD, GRI101 이 없으면 넣는다(있으면 건드리지 않는다)
		jdbc.update("insert into framework (code, name, sort) values ('TNFD', 'TNFD', 900) on conflict do nothing");
		jdbc.update("insert into framework (code, name, sort) values ('GRI101', 'GRI101', 901) on conflict do nothing");
	}

	@AfterEach
	void 만든_행만_지운다() {
		// 정리: 신호를 끄고, 이 테스트가 만든 공시 기준 -> 회원 -> 기업 순서로 지운다(외래키 순서)
		lookupDone = null;
		// 한 번 지우다 실패해도 나머지는 계속 지운다(남는 행을 줄이려고)
		for (Long orgId : orgIds) {
			deleteQuietly("delete from org_framework where org_id = ?", orgId);
		}
		for (Long memberId : memberIds) {
			deleteQuietly("delete from member where id = ?", memberId);
		}
		for (Long orgId : orgIds) {
			deleteQuietly("delete from organization where id = ?", orgId);
		}
	}

	@Test
	void 저장과_저장이_동시에_와도_한_요청만_성공하고_진_요청은_409이며_결과가_섞이지_않는다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			// 준비(Given): 새 기업과 아직 첫 설정을 안 한 CORP 회원을 만든다
			long[] ids = 새_회원을_만든다();
			long orgId = ids[0];
			long memberId = ids[1];

			// 실행(When): 서로 다른 유형·공시 기준으로 첫 설정 저장 2개를 동시에 보낸다
			List<Object> results = 동시에_실행한다(
					() -> onboardingService.complete(memberId, UserType.ESG, List.of("TNFD")),
					() -> onboardingService.complete(memberId, UserType.ENV, List.of("GRI101")));

			// 검증(Then): 정확히 한 요청만 성공하고 다른 하나는 409(ALREADY_ONBOARDED) 여야 한다
			int winner = 이긴_요청_번호(results, round);
			UserType winnerType = winner == 0 ? UserType.ESG : UserType.ENV;
			String winnerCode = winner == 0 ? "TNFD" : "GRI101";
			// 최종 DB 상태는 이긴 요청의 결과와 같아야 한다(진 요청의 공시 기준이 섞여 들어가면 안 된다)
			assertThat(jdbc.queryForObject("select user_type from member where id = ?", String.class, memberId))
					.as("%d번째 라운드 사용자 유형", round).isEqualTo(winnerType.name());
			assertThat(jdbc.queryForList("select framework_code from org_framework where org_id = ?",
					String.class, orgId))
					.as("%d번째 라운드 공시 기준", round).containsExactly(winnerCode);
		}
	}

	@Test
	void 저장과_건너뛰기가_동시에_와도_한_요청만_성공하고_진_요청은_409이며_결과가_섞이지_않는다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			// 준비(Given): 새 기업과 아직 첫 설정을 안 한 CORP 회원을 만든다
			long[] ids = 새_회원을_만든다();
			long orgId = ids[0];
			long memberId = ids[1];

			// 실행(When): 첫 설정 저장 1개와 건너뛰기 1개를 동시에 보낸다
			List<Object> results = 동시에_실행한다(
					() -> onboardingService.complete(memberId, UserType.ESG, List.of("TNFD")),
					() -> onboardingService.skip(memberId));

			// 검증(Then): 정확히 한 요청만 성공하고 다른 하나는 409 여야 한다
			int winner = 이긴_요청_번호(results, round);
			String savedType = jdbc.queryForObject("select user_type from member where id = ?", String.class,
					memberId);
			List<String> savedCodes = jdbc.queryForList("select framework_code from org_framework where org_id = ?",
					String.class, orgId);
			if (winner == 0) {
				// 저장이 이겼으면 유형과 공시 기준이 모두 저장 요청의 값이어야 한다
				assertThat(savedType).as("%d번째 라운드(저장 승) 사용자 유형", round).isEqualTo(UserType.ESG.name());
				assertThat(savedCodes).as("%d번째 라운드(저장 승) 공시 기준", round).containsExactly("TNFD");
			} else {
				// 건너뛰기가 이겼으면 유형은 null, 공시 기준 행은 하나도 없어야 한다
				assertThat(savedType).as("%d번째 라운드(건너뛰기 승) 사용자 유형", round).isNull();
				assertThat(savedCodes).as("%d번째 라운드(건너뛰기 승) 공시 기준", round).isEmpty();
			}
		}
	}

	/** 한 줄을 지우고, 실패하면 예외를 삼켜 다음 정리를 계속한다. */
	private void deleteQuietly(String sql, Long id) {
		try {
			jdbc.update(sql, id);
		} catch (RuntimeException e) {
			System.err.println("정리 실패(무시하고 계속): " + sql + " id=" + id + " - " + e.getMessage());
		}
	}

	/** 시험 기업 1개와 ACTIVE CORP 회원 1명을 만들고 {기업 번호, 회원 번호} 를 돌려준다. */
	private long[] 새_회원을_만든다() {
		// 1) 기업을 넣고 새 번호를 받는다
		Long orgId = jdbc.queryForObject(
				"insert into organization (name, plan, contract_status) values (?, 'FREE', 'ACTIVE') returning id",
				Long.class, "it-" + UUID.randomUUID());
		orgIds.add(orgId);
		// 2) 이메일은 UUID 로 유일하게 해서 CORP/ACTIVE 회원을 넣는다(onboarded_at 은 null 그대로)
		Long memberId = jdbc.queryForObject(
				"insert into member (org_id, email, password_hash, name, role, status) "
						+ "values (?, ?, 'x', 'it-user', 'CORP', 'ACTIVE') returning id",
				Long.class, orgId, UUID.randomUUID() + "@it.test");
		memberIds.add(memberId);
		return new long[] { orgId, memberId };
	}

	/** 두 작업을 두 스레드에서 같은 순간에 출발시키고, 각 결과(반환값 또는 예외)를 순서대로 돌려준다. */
	private List<Object> 동시에_실행한다(Callable<?> first, Callable<?> second) throws Exception {
		// 1) 두 요청이 회원 조회를 끝낸 시점을 맞추는 신호를 새로 꽂는다
		lookupDone = new CountDownLatch(2);
		// 2) 동시에 출발시키는 신호(출발선)
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<Object>> futures = new ArrayList<>();
			for (Callable<?> task : List.of(first, second)) {
				futures.add(pool.submit(() -> {
					// 3) 출발 신호가 올 때까지 기다린다
					start.await();
					try {
						// 4) 성공하면 반환값을 결과로 쓴다
						return task.call();
					} catch (Exception e) {
						// 5) 실패하면 예외 자체를 결과로 쓴다
						return e;
					}
				}));
			}
			// 6) 출발 신호를 보낸다
			start.countDown();
			List<Object> results = new ArrayList<>();
			for (Future<Object> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			pool.shutdownNow();
		}
	}

	/** 결과 2개 중 정확히 한 개만 성공이고 다른 하나는 ALREADY_ONBOARDED 인지 확인하고, 이긴 쪽 번호(0/1)를 돌려준다. */
	private int 이긴_요청_번호(List<Object> results, int round) {
		List<Integer> winners = new ArrayList<>();
		for (int i = 0; i < results.size(); i++) {
			Object result = results.get(i);
			if (!(result instanceof Exception)) {
				// 예외가 아니면 성공한 요청
				winners.add(i);
			} else {
				// 예외라면 반드시 409 ALREADY_ONBOARDED 여야 한다
				assertThat(result).as("%d번째 라운드 진 요청의 예외", round).isInstanceOf(CustomException.class);
				assertThat(((CustomException) result).getErrorCode()).as("%d번째 라운드 진 요청의 에러코드", round)
						.isEqualTo(ErrorCode.ALREADY_ONBOARDED);
			}
		}
		// 성공은 정확히 1개
		assertThat(winners).as("%d번째 라운드에서 성공한 요청 수(결과: %s)", round, results).hasSize(1);
		return winners.get(0);
	}

	/** 회원 저장소의 조회 메서드(find*)가 끝난 뒤 두 요청이 서로 만날 때까지 잠깐 기다리게 감싸는 시험용 설정. */
	@TestConfiguration
	static class SyncConfig {

		@Bean
		static BeanPostProcessor memberRepositorySync() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					// 1) MemberRepository 구현체가 아니면 그대로 둔다
					if (!(bean instanceof MemberRepository)) {
						return bean;
					}
					// 2) 구현체를 감싸는 프록시(대리 객체)를 돌려준다
					return Proxy.newProxyInstance(MemberRepository.class.getClassLoader(),
							new Class<?>[] { MemberRepository.class }, (proxy, method, args) -> {
								try {
									// 3) 진짜 메서드를 먼저 실행한다(조회면 이 시점에 읽기를 마친다)
									Object value = method.invoke(bean, args);
									// 4) id 로 찾는 조회 직후, 신호가 켜져 있으면 상대 요청도 조회를 마칠 때까지 최대 0.3초 기다린다
									//    (잠금이 있어 상대가 못 들어오면 시간이 지나 그냥 진행한다)
									CountDownLatch latch = lookupDone;
									if (latch != null && (method.getName().equals("findById") || method.getName().equals("findByIdForUpdate"))) {
										latch.countDown();
										latch.await(300, TimeUnit.MILLISECONDS);
									}
									return value;
								} catch (InvocationTargetException e) {
									throw e.getCause();
								}
							});
				}
			};
		}
	}
}
