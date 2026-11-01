package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;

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
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 같은 기업의 공시 기준 바꾸기가 동시에 들어와도 두 목록이 섞이지 않는지 실제 DB 로 확인하는 통합 테스트.
 * 경합을 확실히 만들려고, 두 요청이 "지우고 넣기(replaceAll)" 직전에 서로를 잠깐 기다렸다가 함께 들어가게 한다.
 * 기업 단위 잠금이 있으면 먼저 잠근 요청만 그 지점에 오므로 기다림이 시간 초과로 풀리고 두 요청은 차례로 처리된다.
 * 잠금이 빠지면 두 요청이 함께 지우고 넣어, 한쪽이 넣은 코드를 다른 쪽이 못 지워 목록이 섞인다(이 테스트가 실패한다).
 * 주의: 실제 DB(.env 의 로컬 개발 DB)에 쓰므로 개발 DB 에서만 실행한다. 이 테스트가 만든 행만 지운다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, classes = {
		kr.terre.TerreBackendApplication.class, OrgFrameworkChangeConcurrencyIntegrationTest.SyncConfig.class })
class OrgFrameworkChangeConcurrencyIntegrationTest {

	// 경합을 반복해서 겪어 볼 횟수(새 기업으로 매번 처음부터)
	private static final int ROUNDS = 20;

	// 두 요청이 "지우고 넣기 직전"을 맞추는 신호. 라운드마다 새로 꽂는다(null 이면 기다리지 않는다)
	static volatile CountDownLatch beforeReplace;

	@Autowired
	OrgFrameworkSelectionService selectionService;
	@Autowired
	JdbcTemplate jdbc;

	// 이 테스트가 만든 기업 번호(정리할 때 쓴다)
	private final List<Long> orgIds = new ArrayList<>();

	@AfterEach
	void 만든_행만_지운다() {
		// 정리: 신호를 끄고, 이 테스트가 만든 공시 기준 -> 기업 순서로 지운다(외래키 순서)
		beforeReplace = null;
		for (Long orgId : orgIds) {
			jdbc.update("delete from org_framework where org_id = ?", orgId);
		}
		for (Long orgId : orgIds) {
			jdbc.update("delete from organization where id = ?", orgId);
		}
	}

	@Test
	void 같은_기업의_바꾸기_두_개가_동시에_와도_둘_다_성공하고_마지막_요청의_목록만_남는다() throws Exception {
		for (int round = 0; round < ROUNDS; round++) {
			// 준비(Given): [TNFD] 를 고른 새 기업과 그 기업 담당자
			Long orgId = jdbc.queryForObject(
					"insert into organization (name, plan, contract_status) values (?, 'FREE', 'ACTIVE') returning id",
					Long.class, "it-" + UUID.randomUUID());
			orgIds.add(orgId);
			jdbc.update("insert into org_framework (org_id, framework_code) values (?, 'TNFD')", orgId);
			Actor corp = new Actor(1L, MemberRole.CORP, orgId);

			// 실행(When): 서로 다른 목록 [GRI101] 과 [ESRS_E4] 로 동시에 바꾼다
			List<Object> results = 동시에_실행한다(
					() -> selectionService.change(corp, List.of("GRI101")),
					() -> selectionService.change(corp, List.of("ESRS_E4")));

			// 검증(Then): 두 요청 모두 성공하고 각자 자기가 보낸 목록을 돌려받아야 한다(차례로 처리됐으므로)
			assertThat(results.get(0)).as("%d번째 라운드 첫 요청 결과", round).isInstanceOf(List.class);
			assertThat(results.get(1)).as("%d번째 라운드 둘째 요청 결과", round).isInstanceOf(List.class);
			assertThat(코드(results.get(0))).as("%d번째 라운드 첫 요청 응답", round).containsExactly("GRI101");
			assertThat(코드(results.get(1))).as("%d번째 라운드 둘째 요청 응답", round).containsExactly("ESRS_E4");
			// 검증(Then): 최종 DB 는 둘 중 한 요청의 목록과 정확히 같아야 한다(섞이거나 처음 TNFD 가 남으면 안 된다)
			List<String> saved = jdbc.queryForList("select framework_code from org_framework where org_id = ?",
					String.class, orgId);
			assertThat(saved).as("%d번째 라운드 최종 목록", round).hasSize(1).isSubsetOf("GRI101", "ESRS_E4");
		}
	}

	/** 결과(바뀐 목록)에서 코드만 꺼낸다. */
	@SuppressWarnings("unchecked")
	private List<String> 코드(Object result) {
		return ((List<Framework>) result).stream().map(Framework::code).toList();
	}

	/** 두 작업을 두 스레드에서 같은 순간에 출발시키고, 각 결과(반환값 또는 예외)를 순서대로 돌려준다. */
	private List<Object> 동시에_실행한다(Callable<?> first, Callable<?> second) throws Exception {
		// 1) 두 요청이 지우고 넣기 직전에 만나게 하는 신호를 새로 꽂는다
		beforeReplace = new CountDownLatch(2);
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

	/** 기업 공시 기준 저장소의 replaceAll 직전에 두 요청이 서로 만날 때까지 잠깐 기다리게 감싸는 시험용 설정. */
	@TestConfiguration
	static class SyncConfig {

		@Bean
		static BeanPostProcessor orgFrameworkRepositorySync() {
			return new BeanPostProcessor() {
				@Override
				public Object postProcessAfterInitialization(Object bean, String beanName) {
					// 1) OrgFrameworkRepository 구현체가 아니면 그대로 둔다
					if (!(bean instanceof OrgFrameworkRepository)) {
						return bean;
					}
					// 2) 구현체를 감싸는 프록시(대리 객체)를 돌려준다
					return Proxy.newProxyInstance(OrgFrameworkRepository.class.getClassLoader(),
							new Class<?>[] { OrgFrameworkRepository.class }, (proxy, method, args) -> {
								// 3) replaceAll 직전, 신호가 켜져 있으면 상대 요청도 이 지점에 올 때까지 최대 0.3초 기다린다
								//    (기업 잠금이 있어 상대가 못 오면 시간이 지나 그냥 진행한다)
								CountDownLatch latch = beforeReplace;
								if (latch != null && method.getName().equals("replaceAll")) {
									latch.countDown();
									latch.await(300, TimeUnit.MILLISECONDS);
								}
								try {
									// 4) 진짜 메서드를 실행한다
									return method.invoke(bean, args);
								} catch (InvocationTargetException e) {
									throw e.getCause();
								}
							});
				}
			};
		}
	}
}
