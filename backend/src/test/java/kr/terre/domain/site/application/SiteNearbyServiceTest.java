package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;

/** 사업장 주변 조회가 공간 자료를 읽기 전에 내 기업의 사업장인지 확인하는 계약이다. */
class SiteNearbyServiceTest {

    // 시험용 요청자는 3번 기업 소속이며 실제 회원 자료는 사용하지 않는다.
    private static final Actor CORP = new Actor(7L, MemberRole.CORP, 3L);

    @Test
    void 없는_사업장_번호는_SITE_NOT_FOUND로_거절한다() {
        // 준비(Given): 찾는 사업장이 없으면 빈 Optional을 돌려주는 가짜 저장소를 만든다.
        FakeSiteRepository repository = new FakeSiteRepository();
        // 준비(Given): 저장소 포트를 서비스에 주입하며 공간 조회 기능은 아직 구현하지 않는다.
        SiteNearbyService service = new SiteNearbyService(repository);

        // 실행(When): 3번 기업 담당자가 없는 42번 사업장의 주변 정보를 조회한다.
        CustomException failure = assertThrows(CustomException.class, () -> service.nearby(CORP, 42L));

        // 검증(Then): 없는 사업장은 기존 사업장 상세 조회와 같은 오류 코드로 숨긴다.
        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND);
        // 검증(Then): 요청한 42번 사업장을 저장소에서 실제로 확인해야 한다.
        assertThat(repository.requestedId).isEqualTo(42L);
        // 검증(Then): 권한 확인을 건너뛰거나 중복 조회하지 않아야 한다.
        assertThat(repository.lookupCount).isEqualTo(1);
    }

    @Test
    void 다른_기업의_사업장은_없는_사업장과_같은_SITE_NOT_FOUND로_거절한다() {
        // 준비(Given): 42번 사업장은 요청자의 3번 기업이 아닌 9번 기업 소유다.
        Site foreign = new Site(42L, 9L, "가상 타 기업 사업장", 37.0, 127.0,
                null, null, null, null, null, null, null, null);
        // 준비(Given): 가짜 저장소가 타 기업 사업장을 돌려주도록 준비한다.
        FakeSiteRepository repository = new FakeSiteRepository();
        // 준비(Given): 조회 결과만 설정하고 실제 DB는 사용하지 않는다.
        repository.returns(foreign);
        // 준비(Given): 저장소 포트를 서비스에 주입한다.
        SiteNearbyService service = new SiteNearbyService(repository);

        // 실행(When): 3번 기업 담당자가 9번 기업의 42번 사업장을 조회한다.
        CustomException failure = assertThrows(CustomException.class, () -> service.nearby(CORP, 42L));

        // 검증(Then): 다른 기업의 데이터가 있다는 사실을 숨기기 위해 같은 SITE_NOT_FOUND를 반환한다.
        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND);
        // 검증(Then): 요청한 번호를 조회한 후 소유 기업을 비교해야 한다.
        assertThat(repository.requestedId).isEqualTo(42L);
        // 검증(Then): 공간 자료 조회 전 권한 확인은 한 번만 실행해야 한다.
        assertThat(repository.lookupCount).isEqualTo(1);
    }

    /** 외부 DB 없이 조회 결과와 실제 호출 번호를 확인하는 사업장 저장소 대역이다. */
    private static final class FakeSiteRepository implements SiteRepository {
        private Optional<Site> result = Optional.empty();
        private long requestedId = -1L;
        private int lookupCount;

        void returns(Site site) {
            // 1) 타 기업 사업장을 찾은 것처럼 다음 조회 결과를 준비한다.
            result = Optional.of(site);
        }

        @Override
        public Optional<Site> findById(long id) {
            // 1) 서비스가 요청한 사업장 번호를 기록한다.
            requestedId = id;
            // 2) 저장소 조회가 몇 번 실행됐는지 기록한다.
            lookupCount++;
            // 3) 준비한 사업장 또는 빈 Optional을 반환한다.
            return result;
        }

        @Override
        public Site save(Site site) {
            // 1) 주변 정보 조회에서 저장이 일어나면 테스트가 실패하도록 한다.
            throw new UnsupportedOperationException("조회 중 저장은 허용되지 않습니다.");
        }

        @Override
        public void deleteById(long id) {
            // 1) 주변 정보 조회에서 삭제가 일어나면 테스트가 실패하도록 한다.
            throw new UnsupportedOperationException("조회 중 삭제는 허용되지 않습니다.");
        }

        @Override
        public List<Site> findAllByOrgId(long orgId) {
            // 1) 권한 확인은 요청한 사업장 번호로 한 건을 찾아야 한다.
            throw new UnsupportedOperationException("목록 조회는 사용하지 않습니다.");
        }
    }
}