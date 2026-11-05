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
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;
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
		// 1) 도메인 값에서 대표 위치(점)와 영역(있을 때만 MULTIPOLYGON)을 만든다
		Point geom = GEOMETRY.createPoint(new Coordinate(site.lng(), site.lat()));
		MultiPolygon boundary = site.boundary() == null ? null : toMultiPolygon(site.boundary());
		SiteEntity entity;
		if (site.id() == null) {
			// 2) 번호가 없으면 새 사업장이므로 새 엔티티를 만든다
			entity = SiteEntity.builder()
					.orgId(site.orgId())
					.name(site.name())
					.geom(geom)
					.regionCode(site.regionCode())
					.industryCode(site.industryCode())
					.areaHa(site.areaHa())
					.boundary(boundary)
					.energySource(site.energySource())
					.activityNote(site.activityNote())
					.processText(site.processText())
					.scaleText(site.scaleText())
					.materialText(site.materialText())
					.build();
		} else {
			// 3) 번호가 있으면 수정이다. 기존 엔티티를 읽어 와서 바뀌는 칸만 갱신한다
			//    (새로 만들어 덮으면 읍면동 코드 · 이슈 수 · 만든 시각이 null 로 지워질 수 있다)
			entity = jpa.findById(site.id()).orElseThrow();
			entity.apply(site.name(), geom, site.industryCode(), site.areaHa(), boundary, site.energySource(),
					site.activityNote(), site.processText(), site.scaleText(), site.materialText(), site.regionCode());
		}
		// 4) 저장한다
		SiteEntity saved = jpa.save(entity);
		// 5) 번호(id)가 붙은 도메인 값으로 돌려준다. 나머지 값은 저장 전 그대로다
		return new Site(saved.getId(), site.orgId(), site.name(), site.lat(), site.lng(), site.industryCode(),
				site.areaHa(), site.boundary(), site.energySource(), site.activityNote(), site.processText(),
				site.scaleText(), site.materialText(), saved.getRegionCode(),
				saved.getLocationLevel(), saved.getPriorityFirst(), saved.getPriorityCheck());
	}

	@Override
	public Optional<Site> findById(long id) {
		// 엔티티를 찾아 도메인 사업장으로 바꾼다. 없으면 빈 Optional
		return jpa.findById(id).map(SiteRepositoryAdapter::toDomain);
	}

	@Override
	public void deleteById(long id) {
		// 번호로 사업장 줄을 지운다. 이 사업장을 가리키는 다른 표(평가 · 근거 등)의 줄이 있으면 외래키 때문에 DB 가 삭제를 거절한다
		jpa.deleteById(id);
	}

	@Override
	public List<Site> findAllByOrgId(long orgId) {
		// 1) 기업 번호의 사업장 엔티티를 번호 오름차순으로 읽는다 (없으면 빈 목록)
		// 2) 엔티티를 하나씩 도메인 사업장으로 바꿔(findById 와 같은 변환) 목록으로 돌려준다
		return jpa.findAllByOrgIdOrderByIdAsc(orgId).stream()
				.map(SiteRepositoryAdapter::toDomain)
				.toList();
	}

	@Override
	public Optional<Long> inputRevisionOf(long siteId) {
		return jpa.findById(siteId).map(SiteEntity::getInputRevision);
	}

	@Override
	public void updateDiagnosisSummary(long siteId, String locationLevel, int priorityFirst, int priorityCheck,
			int priorityRef) {
		jpa.updateDiagnosisSummary(siteId, locationLevel, priorityFirst, priorityCheck, priorityRef);
	}

	// 엔티티를 도메인 사업장으로 바꾼다. 점은 위도(y) · 경도(x)로, 영역은 없으면 null
	private static Site toDomain(SiteEntity e) {
		return new Site(e.getId(), e.getOrgId(), e.getName(), e.getGeom().getY(), e.getGeom().getX(),
				e.getIndustryCode(), e.getAreaHa(), e.getBoundary() == null ? null : toBoundary(e.getBoundary()),
				e.getEnergySource(), e.getActivityNote(), e.getProcessText(), e.getScaleText(), e.getMaterialText(), e.getRegionCode(),
				e.getLocationLevel(), e.getPriorityFirst(), e.getPriorityCheck());
	}

	// JTS MultiPolygon 을 폴리곤 → 고리 → 위치(경도, 위도) 구조의 SiteBoundary 로 바꾼다
	private static SiteBoundary toBoundary(MultiPolygon multi) {
		List<List<List<Position>>> polygons = new ArrayList<>();
		for (int i = 0; i < multi.getNumGeometries(); i++) {
			Polygon polygon = (Polygon) multi.getGeometryN(i);
			List<List<Position>> rings = new ArrayList<>();
			// 첫 고리 = 바깥 경계
			rings.add(toPositions(polygon.getExteriorRing()));
			// 나머지 고리 = 구멍
			for (int h = 0; h < polygon.getNumInteriorRing(); h++) {
				rings.add(toPositions(polygon.getInteriorRingN(h)));
			}
			polygons.add(rings);
		}
		return new SiteBoundary(polygons);
	}

	// 고리의 좌표들을 위치 목록으로 바꾼다 (x = 경도, y = 위도)
	private static List<Position> toPositions(LineString ring) {
		List<Position> positions = new ArrayList<>();
		for (Coordinate c : ring.getCoordinates()) {
			positions.add(new Position(c.x, c.y));
		}
		return positions;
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
