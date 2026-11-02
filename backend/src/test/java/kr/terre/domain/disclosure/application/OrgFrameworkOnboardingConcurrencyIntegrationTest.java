package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.domain.member.application.OnboardingService;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.member.model.UserType;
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

/** 첫 설정과 기준 변경이 같은 기업 잠금을 공유하는지 실제 트랜잭션으로 검사한다. 격리 테스트 DB에서만 실행한다. */
@Tag("integration")
@SpringBootTest(classes = {kr.terre.TerreBackendApplication.class,
        OrgFrameworkOnboardingConcurrencyIntegrationTest.SyncConfig.class})
class OrgFrameworkOnboardingConcurrencyIntegrationTest {
    @Autowired OnboardingService onboardingService;
    @Autowired OrgFrameworkSelectionService selectionService;
    @Autowired JdbcTemplate jdbc;

    private static volatile PendingWrite pending;
    private final List<Long> orgIds = new ArrayList<>();
    private final List<Long> memberIds = new ArrayList<>();

    @AfterEach
    void 만든_행만_지운다() {
        PendingWrite current = pending;
        pending = null;
        if (current != null) current.release.countDown();
        for (Long memberId : memberIds) jdbc.update("delete from member where id = ?", memberId);
        for (Long orgId : orgIds) jdbc.update("delete from org_framework where org_id = ?", orgId);
        for (Long orgId : orgIds) jdbc.update("delete from organization where id = ?", orgId);
    }

    @Test
    void 첫_설정의_삽입이_대기_중이면_변경은_커밋을_기다린_뒤_충돌_없이_저장한다() throws Exception {
        섞인_요청을_확인한다(true);
    }

    @Test
    void 변경의_삽입이_대기_중이면_첫_설정은_커밋을_기다린_뒤_충돌_없이_저장한다() throws Exception {
        섞인_요청을_확인한다(false);
    }

    private void 섞인_요청을_확인한다(boolean onboardingFirst) throws Exception {
        for (int round = 0; round < 5; round++) {
            long orgId = jdbc.queryForObject(
                    "insert into organization(name,plan,contract_status) values (?,'FREE','ACTIVE') returning id",
                    Long.class, "framework-race-" + UUID.randomUUID());
            orgIds.add(orgId);
            long memberId = jdbc.queryForObject(
                    "insert into member(org_id,email,password_hash,name,role,status) values (?,?,'test-only','race','CORP','ACTIVE') returning id",
                    Long.class, orgId, UUID.randomUUID() + "@example.invalid");
            memberIds.add(memberId);
            jdbc.update("insert into org_framework(org_id,framework_code) values (?,'TNFD')", orgId);
            Actor actor = new Actor(memberId, MemberRole.CORP, orgId);
            PendingWrite gate = new PendingWrite(orgId, onboardingFirst ? "saveAll" : "replaceAll");
            pending = gate;
            var pool = Executors.newFixedThreadPool(2);
            try {
                // 실제 저장 호출 뒤 커밋 전을 고정한다. 제약 조건이나 실패 예외를 주입하지 않는다.
                var first = pool.submit(() -> onboardingFirst
                        ? onboardingService.complete(memberId, UserType.ESG, List.of("GRI101"))
                        : selectionService.change(actor, List.of("GRI101", "ESRS_E4")));
                assertThat(gate.staged.await(10, TimeUnit.SECONDS)).as("첫 요청의 저장 준비").isTrue();
                var second = pool.submit(() -> onboardingFirst
                        ? selectionService.change(actor, List.of("GRI101", "ESRS_E4"))
                        : onboardingService.complete(memberId, UserType.ESG, List.of("GRI101")));
                assertThat(gate.secondLock.await(10, TimeUnit.SECONDS)).as("둘째 요청의 기업 잠금 시도").isTrue();
                assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS))
                        .as("첫 요청의 커밋 전에는 둘째 저장이 끝나면 안 된다")
                        .isInstanceOf(TimeoutException.class);
                gate.release.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS)).isNotNull();
                assertThat(second.get(10, TimeUnit.SECONDS)).isNotNull();
                assertThat(jdbc.queryForObject("select onboarded_at is not null from member where id = ?",
                        Boolean.class, memberId)).isTrue();
                assertThat(jdbc.queryForList("select framework_code from org_framework where org_id = ?",
                        String.class, orgId)).containsExactlyInAnyOrder("GRI101", "ESRS_E4");
                assertThat(selectionService.frameworks(actor, null)).extracting(OrgFrameworkSelection::code)
                        .containsExactly("GRI101", "ESRS_E4");
            } finally {
                gate.release.countDown();
                pool.shutdown();
                if (!pool.awaitTermination(20, TimeUnit.SECONDS)) {
                    pool.shutdownNow();
                    if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("시험 요청이 끝나지 않았습니다.");
                    }
                }
                pending = null;
            }
        }
    }

    private static final class PendingWrite {
        final long orgId;
        final String method;
        final CountDownLatch staged = new CountDownLatch(1);
        final CountDownLatch secondLock = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);

        PendingWrite(long orgId, String method) {
            this.orgId = orgId;
            this.method = method;
        }
    }

    @TestConfiguration
    static class SyncConfig {
        @Bean
        static BeanPostProcessor frameworkWriteSync() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof OrgFrameworkRepository)) return bean;
                    return Proxy.newProxyInstance(OrgFrameworkRepository.class.getClassLoader(),
                            new Class<?>[]{OrgFrameworkRepository.class}, (proxy, method, args) -> {
                                PendingWrite gate = pending;
                                boolean matches = gate != null && args != null && args.length > 0
                                        && Long.valueOf(gate.orgId).equals(args[0]);
                                if (matches && method.getName().equals("lockOrg") && gate.staged.getCount() == 0) {
                                    gate.secondLock.countDown();
                                }
                                Object value;
                                try {
                                    value = method.invoke(bean, args);
                                } catch (InvocationTargetException e) {
                                    throw e.getCause();
                                }
                                if (matches && method.getName().equals(gate.method)) {
                                    gate.staged.countDown();
                                    if (!gate.release.await(15, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("시험 커밋 대기가 만료됐습니다.");
                                    }
                                }
                                return value;
                            });
                }
            };
        }
    }
}
