package kr.terre.domain.site.infrastructure.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.site.infrastructure.entity.SiteEntity;
import kr.terre.domain.site.model.Position;
import kr.terre.domain.site.model.Site;
import kr.terre.domain.site.model.SiteBoundary;
import kr.terre.domain.site.model.SiteRepository;
import lombok.RequiredArgsConstructor;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.stereotype.Component;

/** 사업장 저장소 포트의 JPA 구현(어댑터). 도메인 값과 엔티티(JTS 도형) 사이를 바꾸고 저장만 한다. */
@Component
@RequiredArgsConstructor
class SiteRepositoryAdapter implements SiteRepository {

	// 좌표계 WGS84(SRID 4326)를 붙여 도형을 만드는 공장. 좌표는 (경도, 위도) 순서
	private static final GeometryFactory GEOMETRY = new GeometryFactory(new PrecisionModel(), 4326);

	private final SiteJpaRepository jpa;

	@Override
	public Site save(Site site) {
		// 1) 도메인 값을 엔티티로 바꾼다. 대표 위치는 점(Point), 영역은 있을 때만 MULTIPOLYGON 으로
		SiteEntity entity = SiteEntity.builder()
				.id(site.id())
				.orgId(site.orgId())
				.name(site.name())
				.geom(GEOMETRY.createPoint(new Coordinate(site.lng(), site.lat())))
				.industryCode(site.industryCode())
				.areaHa(site.areaHa())
				.boundary(site.boundary() == null ? null : toMultiPolygon(site.boundary()))
				.energySource(site.energySource())
				.activityNote(site.activityNote())
				.processText(site.processText())
				.scaleText(site.scaleText())
				.materialText(site.materialText())
				.build();
		// 2) 저장한다
		SiteEntity saved = jpa.save(entity);
		// 3) 번호(id)가 붙은 도메인 값으로 돌려준다. 나머지 값은 저장 전 그대로다
		return new Site(saved.getId(), site.orgId(), site.name(), site.lat(), site.lng(), site.industryCode(),
				site.areaHa(), site.boundary(), site.energySource(), site.activityNote(), site.processText(),
				site.scaleText(), site.materialText());
	}

	@Override
	public Optional<Site> findById(long id) {
		// 뼈대: 구현은 GREEN 단계에서 한다
		throw new UnsupportedOperationException();
	}

	// 폴리곤 목록을 JTS MultiPolygon 으로 바꾼다
	private static MultiPolygon toMultiPolygon(SiteBoundary boundary) {
		Polygon[] polygons = boundary.polygons().stream()
				.map(SiteRepositoryAdapter::toPolygon)
				.toArray(Polygon[]::new);
		return GEOMETRY.createMultiPolygon(polygons);
	}

	// 고리 목록(첫 고리 = 바깥 경계, 나머지 = 구멍)을 JTS Polygon 으로 바꾼다
	private static Polygon toPolygon(List<List<Position>> rings) {
		LinearRing shell = toRing(rings.get(0));
		List<LinearRing> holes = new ArrayList<>();
		for (int i = 1; i < rings.size(); i++) {
			holes.add(toRing(rings.get(i)));
		}
		return GEOMETRY.createPolygon(shell, holes.toArray(LinearRing[]::new));
	}

	// 위치 목록(처음과 끝이 같다)을 닫힌 고리로 바꾼다
	private static LinearRing toRing(List<Position> ring) {
		Coordinate[] coordinates = ring.stream()
				.map(p -> new Coordinate(p.lng(), p.lat()))
				.toArray(Coordinate[]::new);
		return GEOMETRY.createLinearRing(coordinates);
	}
}
