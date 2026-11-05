package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 같은 기업의 공시 기준 바꾸기가 동시에 들어와도 두 목록이 섞이지 않는지 실제 DB 로 확인하는 통합 테스트.
 * 경합을 확실히 만들려고, "지우고 넣기(replaceAll)"를 실제로 실행한 직후 커밋 전에 일부러 REPLACE_DELAY_MS 만큼
 * 멈춰서 상대 요청이 그 틈에 끼어들게 한다.
 * 기업 단위 잠금이 있으면 먼저 잠근 요청의 커밋이 끝나야 상대가 lockOrg 를 통과하므로, 멈추는 시간이 그냥 더해질 뿐이다.
 * 잠금이 빠지면 상대가 그 틈에 지우고 넣어, 한쪽이 넣은 코드를 다른 쪽이 못 지워 목록이 섞인다(이 테스트가 실패한다).
 * 주의: 폐기 가능한 격리 테스트 DB에서만 실행한다. 이 테스트가 만든 행만 지운다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OrgFrameworkChangeConcurrencyIntegrationTest {

	// 경합을 반복해서 겪어 볼 횟수(새 기업으로 매번 처음부터)
	private static final int ROUNDS = 20;

	// replaceAll(지우고 넣기) 실행 직후 커밋 전에 일부러 버티는 시간. 상대 요청이 그 사이 끼어들 만큼 넉넉해야 한다
	private static final long REPLACE_DELAY_MS = 50;

	@Autowired
	OrgFrameworkSelectionService selectionService;
	@Autowired
	JdbcTemplate jdbc;

	// replaceAll(지우고 넣기) 호출만 REPLACE_DELAY_MS 만큼 늦추는 감시 대상. 나머지 메서드는 원래 구현 그대로 동작한다
	@MockitoSpyBean
	OrgFrameworkRepository orgFrameworkRepository;

	// 이 테스트가 만든 기업 번호(정리할 때 쓴다)
	private final List<Long> orgIds = new ArrayList<>();

	@BeforeEach
	void 지우고_넣기를_늦춘다() {
		// 지우고 넣기를 먼저 실제로 실행한 뒤(커밋 전) 멈춰야, 그 사이 상대 요청이 끼어들 틈이 생긴다.
		// 먼저 멈추면 둘 다 똑같이 늦게 들어가는 것뿐이라 간격이 안 벌어진다(경합을 재현하지 못한다).
		Mockito.doAnswer(invocation -> {
			Object result = invocation.callRealMethod();
			Thread.sleep(REPLACE_DELAY_MS);
			return result;
		}).when(orgFrameworkRepository).replaceAll(Mockito.anyLong(), Mockito.anyList());
	}

	@AfterEach
	void 만든_행만_지운다() {
		// 정리: 이 테스트가 만든 공시 기준 -> 기업 순서로 지운다(외래키 순서)
		for (Long orgId : orgIds) {
			jdbc.update("delete from org_framework where org_id = ?", orgId);
		}
		for (Long orgId : orgIds) {
			jdbc.update("delete from organization where id = ?", orgId);
		}
	}

	@Test
	void 같은_기업의_바꾸기_두_개가_동시에_와도_둘_다_성공하고_한_요청의_목록과_정확히_일치한다() throws Exception {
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
		return ((List<OrgFrameworkSelection>) result).stream().map(OrgFrameworkSelection::code).toList();
	}

	/** 두 작업을 두 스레드에서 같은 순간에 출발시키고, 각 결과(반환값 또는 예외)를 순서대로 돌려준다. */
	private List<Object> 동시에_실행한다(Callable<?> first, Callable<?> second) throws Exception {
		// 1) 동시에 출발시키는 신호(출발선)
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<Object>> futures = new ArrayList<>();
			for (Callable<?> task : List.of(first, second)) {
				futures.add(pool.submit(() -> {
					// 2) 출발 신호가 올 때까지 기다린다
					start.await();
					try {
						// 3) 성공하면 반환값을 결과로 쓴다
						return task.call();
					} catch (Exception e) {
						// 4) 실패하면 예외 자체를 결과로 쓴다
						return e;
					}
				}));
			}
			// 5) 출발 신호를 보낸다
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
}
