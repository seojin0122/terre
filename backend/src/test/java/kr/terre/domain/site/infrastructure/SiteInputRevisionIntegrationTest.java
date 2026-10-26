package kr.terre.domain.site.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사업장을 저장소(JPA 어댑터)로 다시 저장할 때, 진단 입력이 "실제로 바뀐 경우에만" DB 트리거가
 * site.input_revision 을 올리는지 실제 DB 로 확인한다.
 * 클래스 전체가 하나의 트랜잭션 안에서 돌고 끝나면 되돌려지므로(롤백) 시험용 기업 · 업종 · 발전원 · 사업장이 DB 에 남지 않는다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class SiteInputRevisionIntegrationTest {

	// 시험용 업종 · 발전원 코드. 실제 코드와 겹치지 않게 접두어를 붙였다 (롤백되므로 남지 않는다)
	private static final String INDUSTRY_A = "REV-IND-A";
	private static final String INDUSTRY_B = "REV-IND-B";
	private static final String ENERGY_A = "REV-EA";
	private static final String ENERGY_B = "REV-EB";

	@Autowired
	SiteRepository siteRepository;
	@Autowired
	EntityManager em;

	// 처음 등록한 사업장(번호가 붙어 있다). 각 테스트가 여기서 출발해 값을 바꿔 다시 저장한다
	private Site registered;

	// 닫힌 고리를 (경도, 위도) 쌍으로 쉽게 만드는 도우미
	private static List<Position> ring(double... lngLat) {
		// 결과를 담을 목록
		List<Position> points = new java.util.ArrayList<>();
		// 두 개씩 끊어 (경도, 위도) 위치로 바꿔 담는다
		for (int i = 0; i < lngLat.length; i += 2) {
			points.add(new Position(lngLat[i], lngLat[i + 1]));
		}
		// 완성된 고리를 돌려준다
		return points;
	}

	// 서울 시청 근처 직사각형 영역 하나
	private static SiteBoundary cityHall() {
		return new SiteBoundary(List.of(List.of(ring(126.9780, 37.5660, 126.9800, 37.5660, 126.9800, 37.5675,
				126.9780, 37.5675, 126.9780, 37.5660))));
	}

	// 시청 영역과 모양이 다른(경도를 0.01 옮긴) 직사각형 영역
	private static SiteBoundary movedRectangle() {
		return new SiteBoundary(List.of(List.of(ring(126.9880, 37.5660, 126.9900, 37.5660, 126.9900, 37.5675,
				126.9880, 37.5675, 126.9880, 37.5660))));
	}

	@BeforeEach
	void 시험용_기업_업종_발전원을_만들고_사업장을_등록한다() {
		// 준비(Given): 시험용 기업을 만들고 번호를 받는다 (이 트랜잭션이 끝나면 롤백된다)
		long orgId = ((Number) em.createNativeQuery(
				"insert into organization(name, plan, contract_status) values ('rev-test','FREE','NONE') returning id")
				.getSingleResult()).longValue();
		// 준비(Given): 업종 두 개를 넣는다 (NOT NULL 칸은 code · name, scheme 은 DB 기본값 BASIC)
		for (String code : List.of(INDUSTRY_A, INDUSTRY_B)) {
			em.createNativeQuery("insert into industry(code, name) values (?1, ?2)")
					.setParameter(1, code).setParameter(2, "rev-test " + code).executeUpdate();
		}
		// 준비(Given): 발전원 두 개를 넣는다 (NOT NULL 칸은 code · name, sort 는 DB 기본값 0)
		for (String code : List.of(ENERGY_A, ENERGY_B)) {
			em.createNativeQuery("insert into energy_source(code, name) values (?1, ?2)")
					.setParameter(1, code).setParameter(2, "rev-test " + code).executeUpdate();
		}
		// 준비(Given): 번호 없는 사업장을 저장소로 저장한다 -> 등록(INSERT). 모든 진단 입력 칸에 값을 채운다
		registered = siteRepository.save(new Site(null, orgId, "시험 사업장", 37.5665, 126.9790, INDUSTRY_A,
				new BigDecimal("12.50"), cityHall(), ENERGY_A, "활동 내용", "공정", new BigDecimal("100.00"), "원료"));
		// 준비(Given): INSERT 를 DB 로 내보내고, 다음 읽기는 DB 에서 새로 읽도록 1차 캐시를 비운다
		em.flush();
		em.clear();
	}

	// DB 에서 직접(네이티브 SQL) 입력 변경 번호를 읽는다. 캐시 값이 아니라 트리거가 쓴 값을 보기 위해 먼저 캐시를 비운다
	private long revisionOf(long siteId) {
		// 쓰기를 DB 로 내보낸 뒤 캐시를 비운다
		em.flush();
		em.clear();
		// site.input_revision 한 칸을 읽어 숫자로 돌려준다
		return ((Number) em.createNativeQuery("select input_revision from site where id = ?1")
				.setParameter(1, siteId).getSingleResult()).longValue();
	}

	// 사업장을 저장소로 저장(수정)하고 저장 뒤 입력 변경 번호를 돌려준다. 실제 요청처럼 캐시를 비운 상태에서 시작한다
	private long revisionAfterSaving(Site changed) {
		// 새 요청처럼 1차 캐시를 비운다 (어댑터가 DB 에서 기존 엔티티를 새로 읽게 된다)
		em.clear();
		// 저장소로 수정 저장한다 (번호가 있으므로 기존 엔티티를 읽어 apply 로 칸을 갱신)
		siteRepository.save(changed);
		// UPDATE 를 DB 로 내보내 트리거를 실행시키고 번호를 읽는다
		return revisionOf(changed.id());
	}

	@Test
	void 처음_등록한_사업장의_입력_변경_번호는_0이다() {
		// 검증(Then): 새 사업장은 DB 기본값 0 에서 시작해야 이후 증가를 비교할 수 있다
		assertThat(revisionOf(registered.id())).isZero();
	}

	@Test
	void 같은_값으로_다시_저장해도_입력_변경_번호가_변하지_않는다() {
		// 실행(When): 등록한 값 그대로 다시 저장한다 (영역 · 위치를 JTS 로 새로 만들어 넣지만 값은 같다)
		long revision = revisionAfterSaving(registered);

		// 검증(Then): 진단 입력이 같으므로 0 그대로여야 한다
		assertThat(revision).isZero();
	}

	@Test
	void DB_에서_읽은_사업장을_그대로_다시_저장해도_입력_변경_번호가_변하지_않는다() {
		// 준비(Given): DB 에서 읽은 사업장 (영역이 JTS 에서 도메인으로 바뀌었다가 다시 돌아온다)
		em.clear();
		Site loaded = siteRepository.findById(registered.id()).orElseThrow();

		// 실행(When): 읽은 값 그대로 다시 저장한다
		long revision = revisionAfterSaving(loaded);

		// 검증(Then): 좌표 왕복 변환에서 값이 달라지지 않았다면 0 그대로여야 한다
		assertThat(revision).isZero();
	}

	@Test
	void 이름만_바꾸면_입력_변경_번호가_변하지_않는다() {
		// 준비(Given): 이름만 다른 사업장
		Site renamed = new Site(registered.id(), registered.orgId(), "바뀐 이름", registered.lat(), registered.lng(),
				registered.industryCode(), registered.areaHa(), registered.boundary(), registered.energySource(),
				registered.activityNote(), registered.processText(), registered.scaleM2(), registered.materialText());

		// 실행(When): 저장한다
		long revision = revisionAfterSaving(renamed);

		// 검증(Then): 이름은 진단 입력이 아니므로 0 그대로여야 한다
		assertThat(revision).isZero();
		// 검증(Then): 이름은 실제로 바뀌어 있어야 한다 (저장이 일어나긴 했는지 확인)
		assertThat(em.createNativeQuery("select name from site where id = ?1")
				.setParameter(1, registered.id()).getSingleResult()).isEqualTo("바뀐 이름");
	}

	@Test
	void 같은_영역을_다시_저장해도_입력_변경_번호가_변하지_않는다() {
		// 준비(Given): 등록한 것과 값이 같은 영역을 새로 만든 사업장 (객체는 다르고 좌표는 같다)
		Site sameBoundary = new Site(registered.id(), registered.orgId(), registered.name(), registered.lat(),
				registered.lng(), registered.industryCode(), registered.areaHa(), cityHall(),
				registered.energySource(), registered.activityNote(), registered.processText(),
				registered.scaleM2(), registered.materialText());

		// 실행(When): 저장한다
		long revision = revisionAfterSaving(sameBoundary);

		// 검증(Then): 영역 값이 같으므로 0 그대로여야 한다
		assertThat(revision).isZero();
	}

	// 진단 입력 한 가지만 바꾼 사업장을 만드는 변경들. 각각 입력 변경 번호가 1 올라가야 한다
	static Stream<Arguments> changedInputs() {
		return Stream.of(
				Arguments.of("면적", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), new BigDecimal("13.00"), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("활동 내용", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), "바뀐 활동 내용",
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("공정", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						"바뀐 공정", s.scaleM2(), s.materialText())),
				Arguments.of("규모", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), new BigDecimal("500.00"), s.materialText())),
				Arguments.of("원료", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), "바뀐 원료")),
				Arguments.of("위치(위도)", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), 37.5666, s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("위치(경도)", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), 126.9791,
						s.industryCode(), s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("영역 모양", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), movedRectangle(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("영역 제거", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), null, s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("업종", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						INDUSTRY_B, s.areaHa(), s.boundary(), s.energySource(), s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())),
				Arguments.of("발전원", (UnaryOperator<Site>) s -> new Site(s.id(), s.orgId(), s.name(), s.lat(), s.lng(),
						s.industryCode(), s.areaHa(), s.boundary(), ENERGY_B, s.activityNote(),
						s.processText(), s.scaleM2(), s.materialText())));
	}

	@ParameterizedTest(name = "{0} 을(를) 바꾸면 입력 변경 번호가 1 올라간다")
	@MethodSource("changedInputs")
	void 진단_입력이_바뀌면_입력_변경_번호가_1_올라간다(String changedField, UnaryOperator<Site> change) {
		// 준비(Given): 등록한 사업장에서 입력 한 가지만 바꾼다
		Site changed = change.apply(registered);

		// 실행(When): 저장한다
		long revision = revisionAfterSaving(changed);

		// 검증(Then): 진단 입력이 실제로 바뀌었으므로 0 -> 1 이어야 한다
		assertThat(revision).as(changedField + " 변경 뒤 번호").isEqualTo(1);
	}

	@Test
	void 두_번_연속_바꾸면_바뀐_횟수만큼_번호가_오르고_같은_값_재저장은_더하지_않는다() {
		// 실행(When): 면적을 바꿔 저장 -> 같은 값으로 한 번 더 저장 -> 이름만 바꿔 저장
		Site areaChanged = new Site(registered.id(), registered.orgId(), registered.name(), registered.lat(),
				registered.lng(), registered.industryCode(), new BigDecimal("13.00"), registered.boundary(),
				registered.energySource(), registered.activityNote(), registered.processText(),
				registered.scaleM2(), registered.materialText());
		long afterArea = revisionAfterSaving(areaChanged);
		long afterSame = revisionAfterSaving(areaChanged);
		Site renamed = new Site(areaChanged.id(), areaChanged.orgId(), "또 바뀐 이름", areaChanged.lat(),
				areaChanged.lng(), areaChanged.industryCode(), areaChanged.areaHa(), areaChanged.boundary(),
				areaChanged.energySource(), areaChanged.activityNote(), areaChanged.processText(),
				areaChanged.scaleM2(), areaChanged.materialText());
		long afterRename = revisionAfterSaving(renamed);

		// 검증(Then): 면적 변경 1회만 센다. 같은 값 재저장과 이름 변경은 1 그대로
		assertThat(afterArea).as("면적 변경 뒤").isEqualTo(1);
		assertThat(afterSame).as("같은 값 재저장 뒤").isEqualTo(1);
		assertThat(afterRename).as("이름만 변경 뒤").isEqualTo(1);
	}
}
