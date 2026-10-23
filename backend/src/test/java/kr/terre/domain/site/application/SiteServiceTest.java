package kr.terre.domain.site.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.GeometryMetrics;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteActor;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteGeometryCalculator;
import kr.terre.domain.site.model.SiteRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SiteServiceTest {

	// 회원 정보 포트를 가짜로 대체한다.
	@Mock
	ActorLookup actorLookup;

	// 면적 · 대표점 계산 포트를 가짜로 대체한다.
	@Mock
	SiteGeometryCalculator geometryCalculator;

	// 사업장 저장소 포트를 가짜로 대체한다.
	@Mock
	SiteRepository siteRepository;

	// 위 가짜들을 넣어 테스트 대상 서비스를 만든다.
	@InjectMocks
	SiteService service;

	@Test
	void 기업_담당자가_영역만_넣어_등록하면_계산한_면적과_대표점으로_자기_기업_사업장을_저장한다() {
		// 준비(Given): 7번 회원은 기업 3("테르전자") 소속 기업 담당자(CORP)
		given(actorLookup.find(7L)).willReturn(Optional.of(new SiteActor(7L, "CORP", 3L, "테르전자")));
		// 준비(Given): 요청에 담길 직사각형 영역(닫힌 고리: 처음 점과 끝 점이 같다)
		SiteBoundary boundary = new SiteBoundary(List.of(List.of(List.of(
				new Position(126.0, 37.0), new Position(127.0, 37.0), new Position(127.0, 38.0),
				new Position(126.0, 38.0), new Position(126.0, 37.0)))));
		// 준비(Given): 계산기는 이 영역에 대해 면적 12.34ha, 대표점(위도 37.5667, 경도 126.9790)을 돌려준다
		given(geometryCalculator.measure(boundary))
				.willReturn(new GeometryMetrics(new BigDecimal("12.34"), 37.5667, 126.9790));
		// 준비(Given): 저장소는 번호 100이 붙은 저장 결과를 돌려준다
		Site stored = new Site(100L, 3L, "본사 공장", 37.5667, 126.9790, null, new BigDecimal("12.34"),
				boundary, null, null, null, null, null);
		given(siteRepository.save(any(Site.class))).willReturn(stored);
		// 준비(Given): 요청은 위도·경도를 0.0 으로 보내고 면적(areaHa)은 비워 둔다
		SiteCommand command = new SiteCommand("본사 공장", 0.0, 0.0, null, null, boundary,
				null, null, null, null, null);

		// 실행(When): 7번 회원이 사업장을 등록한다
		SiteView view = service.register(7L, command);

		// 검증(Then): 저장소에 실제로 넘어간 사업장을 붙잡는다
		ArgumentCaptor<Site> saved = ArgumentCaptor.forClass(Site.class);
		// 검증(Then): save 가 한 번 호출됐고 그때의 인자를 captor 에 담는다
		verify(siteRepository).save(saved.capture());
		// 검증(Then): 사업장의 기업은 요청이 아니라 회원의 소속 기업(3)이어야 한다
		assertThat(saved.getValue().orgId()).isEqualTo(3L);
		// 검증(Then): 이름은 요청 그대로여야 한다
		assertThat(saved.getValue().name()).isEqualTo("본사 공장");
		// 검증(Then): 면적을 비웠으므로 계산한 면적 12.34 를 써야 한다
		assertThat(saved.getValue().areaHa()).isEqualByComparingTo("12.34");
		// 검증(Then): 영역이 있으므로 요청의 위도 0.0 이 아니라 계산한 대표점 위도여야 한다
		assertThat(saved.getValue().lat()).isEqualTo(37.5667);
		// 검증(Then): 경도도 계산한 대표점 경도여야 한다
		assertThat(saved.getValue().lng()).isEqualTo(126.9790);
		// 검증(Then): 영역은 요청의 영역 그대로 저장돼야 한다
		assertThat(saved.getValue().boundary()).isEqualTo(boundary);
		// 검증(Then): 호출한 쪽에는 저장소가 돌려준 저장 결과(번호 100)가 담겨야 한다
		assertThat(view.site()).isSameAs(stored);
		// 검증(Then): 화면에 보일 기업 이름은 회원의 소속 기업 이름이어야 한다
		assertThat(view.orgName()).isEqualTo("테르전자");
	}
}
