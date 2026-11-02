package kr.terre.domain.member.application;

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
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 회원의 첫 설정 요청이 동시에 들어와도 1번만 처리되는지 실제 DB 로 확인하는 통합 테스트.
 * 경합을 확실히 만들려고, 회원 조회(findById · findByIdForUpdate)를 마친 뒤 일부러 LOOKUP_DELAY_MS 만큼 멈춰서
 * 두 요청이 "조회 뒤 결정" 구간에서 겹치게 한다.
 * 주의: 실제 DB(.env 의 로컬 개발 DB)에 쓰므로 개발 DB 에서만 실행한다. 이 테스트가 만든 행만 지우고, framework 의 TNFD · GRI101 행은 남긴다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class OnboardingConcurrencyIntegrationTest {

	// 경합을 반복해서 겪어 볼 횟수(새 회원으로 매번 처음부터)
	private static final int ROUNDS = 30;

	// 회원 조회 뒤 일부러 늦추는 시간. 두 요청의 start 간격(스레드 스케줄링 오차)보다 넉넉히 커야 한다
	private static final long LOOKUP_DELAY_MS = 50;

	@Autowired
	OnboardingService onboardingService;
	@Autowired
	JdbcTemplate jdbc;

	// 회원 조회(findById · findByIdForUpdate)만 LOOKUP_DELAY_MS 만큼 늦추는 감시 대상. 나머지 메서드는 원래 구현 그대로 동작한다
	@MockitoSpyBean
	MemberRepository memberRepository;

	// 이 테스트가 만든 행만 지우려고 번호를 기억해 둔다
	private final List<Long> memberIds = new ArrayList<>();
	private final List<Long> orgIds = new ArrayList<>();

	@BeforeEach
	void 공시_기준_코드를_보장한다() {
		// 준비(Given): framework 표에 TNFD, GRI101 이 없으면 넣는다(있으면 건드리지 않는다)
		jdbc.update("insert into framework (code, name, sort) values ('TNFD', 'TNFD', 900) on conflict do nothing");
		jdbc.update("insert into framework (code, name, sort) values ('GRI101', 'GRI101', 901) on conflict do nothing");
	}

	@BeforeEach
	void 조회를_늦춘다() {
		Answer<Object> 늦게_돌려준다 = invocation -> {
			Object found = invocation.callRealMethod();
			Thread.sleep(LOOKUP_DELAY_MS);
			return found;
		};
		Mockito.doAnswer(늦게_돌려준다).when(memberRepository).findById(Mockito.anyLong());
		Mockito.doAnswer(늦게_돌려준다).when(memberRepository).findByIdForUpdate(Mockito.anyLong());
	}

	@AfterEach
	void 만든_행만_지운다() {
		// 정리: 이 테스트가 만든 공시 기준 -> 회원 -> 기업 순서로 지운다(외래키 순서)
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
}
