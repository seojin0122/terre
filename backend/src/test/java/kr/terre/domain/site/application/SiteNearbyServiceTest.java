package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.domain.species.model.NearbySpeciesRepository;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import kr.terre.domain.site.model.AreaHit;
import kr.terre.domain.site.model.AreaLayerSummary;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteNearbySpatialRepository;
import kr.terre.domain.site.model.SiteProtectedAreaCandidate;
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
        SiteNearbyService service = newService(repository, new FakeSpatial(), new FakeSpecies());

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
        SiteNearbyService service = newService(repository, new FakeSpatial(), new FakeSpecies());

        // 실행(When): 3번 기업 담당자가 9번 기업의 42번 사업장을 조회한다.
        CustomException failure = assertThrows(CustomException.class, () -> service.nearby(CORP, 42L));

        // 검증(Then): 다른 기업의 데이터가 있다는 사실을 숨기기 위해 같은 SITE_NOT_FOUND를 반환한다.
        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.SITE_NOT_FOUND);
        // 검증(Then): 요청한 번호를 조회한 후 소유 기업을 비교해야 한다.
        assertThat(repository.requestedId).isEqualTo(42L);
        // 검증(Then): 공간 자료 조회 전 권한 확인은 한 번만 실행해야 한다.
        assertThat(repository.lookupCount).isEqualTo(1);
    }

    @Test
    void 내_사업장_주변_응답은_참고_버퍼를_빼고_보호종_공개_반경만_조회한다() {
        // 준비(Given): 3번 기업 소유 사업장을 실제 DB 없이 만든다.
        Site own = new Site(42L, 3L, "가상 소유 사업장", 37.0, 127.0,
                null, null, null, null, null, null, null, null);
        // 준비(Given): 가짜 저장소가 내 사업장을 반환하도록 설정한다.
        FakeSiteRepository repository = new FakeSiteRepository();
        // 준비(Given): 소유권 확인에 쓸 사업장을 저장소 대역에 넣는다.
        repository.returns(own);
        // 준비(Given): 민감 습지는 부지와 교차하지만 대표점 5km 밖에 있다.
        AreaHit wetland = new AreaHit(new SiteProtectedAreaCandidate(1L, "WETLAND", 7000, false, true),
                "습지", "가상 습지", true, "공개 보호지역", Map.of(1000, 0.0, 3000, 0.0, 5000, 0.0));
        // 준비(Given): 일반 보호지역은 3km 원 안에 있고 민감지역은 아니다.
        AreaHit ordinary = new AreaHit(new SiteProtectedAreaCandidate(2L, "GENERAL", 2000, false, false),
                "일반 지정", "가상 일반 지정", false, "공개 보호지역", Map.of(1000, 0.0, 3000, 100.0, 5000, 100.0));
        // 준비(Given): 국립공원 3km 참고 버퍼는 실제 지정 목록에서 제외해야 한다.
        AreaHit buffer = new AreaHit(new SiteProtectedAreaCandidate(3L, "NATIONAL_PARK_3KM", 500, false, false),
                "참고 버퍼", "가상 버퍼", false, "참고 자료", Map.of(1000, 50.0, 3000, 50.0, 5000, 50.0));
        // 준비(Given): 공간 대역은 세 후보와 실제 지정의 합집합 면적을 제공한다.
        FakeSpatial spatial = new FakeSpatial();
        // 준비(Given): 공개 후보의 반환 순서를 위 세 지정으로 고정한다.
        spatial.hits = List.of(wetland, ordinary, buffer);
        // 준비(Given): 실제 지정 자료와 민감 자료가 있고 합집합 면적은 참고 버퍼를 제외한다.
        spatial.summary = new AreaLayerSummary(true, true, Map.of(1000, 0.0, 3000, 100.0, 5000, 100.0));
        // 준비(Given): 보호종 대역은 전달된 반경과 가짜 고유종 수를 기록한다.
        FakeSpecies species = new FakeSpecies();
        // 준비(Given): 5km 반경에만 두 보호종이 있다고 설정한다.
        species.result = new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(5000, 2, 1, 1)));
        // 준비(Given): 반경 설정 1·3·5km, 최소 공개 5km를 쓰는 서비스를 만든다.
        SiteNearbyService service = newService(repository, spatial, species);

        // 실행(When): 소유 기업 담당자가 자기 사업장의 주변 정보를 요청한다.
        SiteNearbyView view = service.nearby(CORP, 42L);

        // 검증(Then): 지도 원의 반경과 민감 판정 원은 설정값을 m로 바꾼 값이다.
        assertThat(view.radiiM()).containsExactly(1000, 3000, 5000);
        // 검증(Then): 민감 판정 기준 반경은 3km다.
        assertThat(view.coreRadiusM()).isEqualTo(3000);
        // 검증(Then): 실제 지정 목록에는 참고 버퍼가 없고 두 공개 지정만 남는다.
        assertThat(view.protectedAreas()).extracting(SiteNearbyView.Area::id).containsExactly(1L, 2L);
        // 검증(Then): 민감지역 목록에는 부지와 교차한 습지만 남는다.
        assertThat(view.sensitiveAreas()).extracting(SiteNearbyView.Area::id).containsExactly(1L);
        // 검증(Then): 부지 교차 내부 여부는 실제 대표점 거리 7000m와 함께 유지된다.
        assertThat(view.sensitiveAreas().get(0).inside()).isTrue();
        // 검증(Then): 내부 표시 때문에 원 기준 거리를 0으로 바꾸지 않는다.
        assertThat(view.sensitiveAreas().get(0).distanceM()).isEqualTo(7000);
        // 검증(Then): 중복 제거 면적은 공간 계층의 실제 지정 합집합 값을 유지한다.
        assertThat(view.protectedUnionM2()).containsEntry(3000, 100.0);
        // 검증(Then): 5km 미만 보호종 수는 종 조회 포트에 전달조차 하지 않는다.
        assertThat(species.requestedRadii).containsExactly(5000);
        // 검증(Then): 응답에도 허용된 5km 집계 한 행만 남는다.
        assertThat(view.species()).containsExactly(new SiteNearbyView.SpeciesCount(5000, 2, 1, 1));
        // 검증(Then): 자료 존재 표시들은 각 자료원의 상태대로 유지된다.
        assertThat(view.protectedLayer()).isTrue();
        // 검증(Then): 민감지역 공개 자료도 존재한다.
        assertThat(view.sensitiveLayer()).isTrue();
        // 검증(Then): 기업 보호종 관측도 존재한다.
        assertThat(view.speciesLayer()).isTrue();
        // 검증(Then): 참고 버퍼 출처는 실제 지정 출처 목록에 섞이지 않는다.
        assertThat(view.sources()).doesNotContain("참고 자료");
    }

    @Test
    void 최소_공개_반경이_모든_분석_원보다_크면_보호종_수를_내보내지_않는다() {
        // 준비(Given): 3번 기업의 가상 사업장을 만든다.
        Site own = new Site(43L, 3L, "가상 소유 사업장", 37.0, 127.0,
                null, null, null, null, null, null, null, null);
        // 준비(Given): 사업장 저장소가 소유 기업 사업장을 반환하게 한다.
        FakeSiteRepository sites = new FakeSiteRepository();
        // 준비(Given): 43번 사업장의 가짜 조회 결과를 저장한다.
        sites.returns(own);
        // 준비(Given): 보호지역 자료 없이도 서비스 결과를 만들 수 있는 공간 대역을 둔다.
        FakeSpatial spatial = new FakeSpatial();
        // 준비(Given): 자료가 있음을 알리지만 10km 수치는 공개 대상 원 밖인 종 대역을 둔다.
        FakeSpecies species = new FakeSpecies();
        // 준비(Given): 최소 공개 반경 10km에서 집계가 있어도 응답에는 반경 자체가 없어야 한다.
        species.result = new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(10000, 2, 1, 1)));
        // 준비(Given): 분석 원 1·3·5km보다 큰 최소 공개 반경 10km를 설정한다.
        SiteNearbyService service = newService(sites, spatial, species, "10");

        // 실행(When): 소유 기업 사업장의 주변 집계를 조회한다.
        SiteNearbyView view = service.nearby(CORP, 43L);

        // 검증(Then): 자료 존재 여부 확인용 조회는 10km에서 한 번만 이뤄진다.
        assertThat(species.requestedRadii).containsExactly(10000);
        // 검증(Then): 실제 분석 원 중 공개 가능한 반경이 없어 보호종 집계는 비어 있다.
        assertThat(view.species()).isEmpty();
        // 검증(Then): 집계 목록이 비어도 기업 관측 자료 자체는 있다는 상태를 유지한다.
        assertThat(view.speciesLayer()).isTrue();
    }

    @Test
    void 민감_참고_버퍼는_민감_목록에만_나오고_보호지역_집계에는_들어가지_않는다() {
        // 준비(Given): 조회 대상 사업장을 기업 3의 사업장으로 둔다.
        Site site = new Site(44L, 3L, "가상 사업장", 37.0, 127.0,
                null, null, null, null, null, null, null, null);
        // 준비(Given): 사업장 저장소에 조회 대상을 넣는다.
        FakeSiteRepository sites = new FakeSiteRepository();
        sites.returns(site);
        // 준비(Given): 관리자가 민감으로 지정한 공개 참고 버퍼를 후보로 만든다.
        AreaHit buffer = new AreaHit(new SiteProtectedAreaCandidate(4L, "NATIONAL_PARK_3KM", 100, false, false),
                "참고 버퍼", "가상 버퍼", true, "가상 참고 출처", Map.of(1000, 10.0, 3000, 10.0, 5000, 10.0));
        FakeSpatial spatial = new FakeSpatial();
        spatial.hits = List.of(buffer);
        spatial.summary = new AreaLayerSummary(false, true, Map.of(1000, 0.0, 3000, 0.0, 5000, 0.0));
        // 실행(When): 공개 후보를 보호지역과 민감지역 용도로 나눠 조회한다.
        SiteNearbyView view = newService(sites, spatial, new FakeSpecies()).nearby(CORP, 44L);
        // 검증(Then): 참고 버퍼는 보호지역 목록·면적·출처에서 제외한다.
        assertThat(view.protectedAreas()).isEmpty();
        assertThat(view.protectedUnionM2()).containsEntry(5000, 0.0);
        assertThat(view.sources()).doesNotContain("가상 참고 출처");
        // 검증(Then): 민감 설정이 켜진 공개 참고 버퍼는 민감 목록과 자료 상태에 남긴다.
        assertThat(view.sensitiveAreas()).extracting(SiteNearbyView.Area::id).containsExactly(4L);
        assertThat(view.sensitiveLayer()).isTrue();
    }

    @Test
    void 직원은_기업_소속이_없어도_고객_사업장의_주변을_조회한다() {
        // 준비(Given): 기업 3의 사업장을 직원에게 조회 대상으로 제공한다.
        Site site = new Site(45L, 3L, "가상 사업장", 37.0, 127.0,
                null, null, null, null, null, null, null, null);
        FakeSiteRepository sites = new FakeSiteRepository();
        sites.returns(site);
        SiteNearbyService service = newService(sites, new FakeSpatial(), new FakeSpecies());
        // 실행(When): 소속 기업 번호가 없는 관리자와 컨설턴트가 조회한다.
        SiteNearbyView admin = service.nearby(new Actor(8L, MemberRole.ADMIN, null), 45L);
        SiteNearbyView consultant = service.nearby(new Actor(9L, MemberRole.CONSULTANT, null), 45L);
        // 검증(Then): 직원 역할은 고객 사업장 자료를 읽을 수 있다.
        assertThat(admin.siteId()).isEqualTo(45L);
        assertThat(consultant.siteId()).isEqualTo(45L);
    }

    private static SiteNearbyService newService(FakeSiteRepository sites, FakeSpatial spatial, FakeSpecies species) {
        // 1) 일반 테스트의 보호종 최소 공개 반경은 5km로 둔다.
        return newService(sites, spatial, species, "5");
    }

    private static SiteNearbyService newService(FakeSiteRepository sites, FakeSpatial spatial, FakeSpecies species,
            String speciesMinKm) {
        // 1) 실제 설정 저장소 대신 검증용 반경 세 값을 돌려주는 가짜 서비스를 만든다.
        Settings settings = new Settings(key -> switch (key) {
            case "analysis.radii_km" -> "1,3,5";
            case "analysis.core_radius_km" -> "3";
            case "species.min_display_radius_km" -> speciesMinKm;
            default -> null;
        });
        // 2) 소유권 확인과 반경 설정, 두 데이터 조회 대역을 서비스에 전달한다.
        return new SiteNearbyService(sites, new SiteNearbyRadiiLoader(settings), spatial,
                new NearbySpeciesService(species));
    }

    private static final class FakeSpatial implements SiteNearbySpatialRepository {
        private List<AreaHit> hits = List.of();
        private AreaLayerSummary summary = new AreaLayerSummary(false, false, Map.of());

        @Override
        public List<AreaHit> protectedAreas(Site site, List<Integer> radiiM) {
            // 1) 준비된 공개 공간 후보만 반환한다.
            return hits;
        }

        @Override
        public AreaLayerSummary areaLayerSummary(Site site, List<Integer> radiiM) {
            // 1) 준비된 자료 유무와 반경별 중복 제거 면적을 반환한다.
            return summary;
        }
    }

    private static final class FakeSpecies implements NearbySpeciesRepository {
        private List<Integer> requestedRadii = List.of();
        private NearbySpeciesSummary result = new NearbySpeciesSummary(false, List.of());

        @Override
        public NearbySpeciesSummary summarize(double lat, double lng, List<Integer> radiiM) {
            // 1) 서비스가 실제로 요청한 공개 반경 목록을 기록한다.
            requestedRadii = List.copyOf(radiiM);
            // 2) 가상 기업 관측의 자료 유무와 고유종 수만 반환한다.
            return result;
        }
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

        @Override
        public Optional<Long> inputRevisionOf(long siteId) {
            // 1) 주변 정보 조회는 입력 변경 번호를 쓰지 않는다.
            throw new UnsupportedOperationException("입력 변경 번호 조회는 사용하지 않습니다.");
        }

        @Override
        public void updateDiagnosisSummary(long siteId, String locationLevel, int priorityFirst, int priorityCheck,
                int priorityRef) {
            // 1) 주변 정보 조회는 진단 요약 캐시를 갱신하지 않는다.
            throw new UnsupportedOperationException("진단 요약 캐시 갱신은 사용하지 않습니다.");
        }
    }
}
