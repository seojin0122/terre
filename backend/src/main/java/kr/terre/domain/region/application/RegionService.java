package kr.terre.domain.region.application;

import java.util.List;
import kr.terre.domain.region.model.*;
import kr.terre.domain.species.application.RegionSpeciesService;
import kr.terre.domain.species.application.RegionSpeciesView;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class RegionService {
    private final RegionRepository repository;
    private final RegionElevationRepository elevations;
    private final RegionSpeciesService species;

    public List<Region> search(String query) {
        String text=query==null ? "" : query.trim();
        if(text.length()>100) throw new CustomException(ErrorCode.INVALID_REQUEST);
        return text.isEmpty() ? List.of() : repository.search(text);
    }
    public List<Region> children(String parent) {
        if(parent==null) return repository.children(null);
        List<Region> rows=regions(parse(parent));
        if(rows.size()!=1) throw new CustomException(ErrorCode.INVALID_REQUEST);
        return repository.children(rows.get(0).code());
    }
    public RegionSummary summary(Actor actor,String text) {
        List<Region> rows=regions(parse(text));
        List<String> codes=rows.stream().map(Region::code).toList();
        var geometry=repository.geometry(codes);
        var elevationRows=elevations.findByRegionCodes(codes);
        var elevation=ElevationSummary.combine(elevationRows,rows.size(),geometry.overlapping());
        return new RegionSummary(rows,geometry,elevation,elevation!=null ? ElevationSummary.Status.AVAILABLE
                : elevationRows.isEmpty() ? ElevationSummary.Status.NO_DATA : ElevationSummary.Status.PARTIAL,
                repository.protectedAreas(codes),species.get(actor,codes));
    }
    public RegionSpeciesView species(Actor actor,String text) {
        return species.get(actor,regions(parse(text)).stream().map(Region::code).toList());
    }
    private List<Region> regions(RegionCodes codes) {
        var rows=repository.find(codes.values());
        if(rows.size()!=codes.values().size()) throw new CustomException(ErrorCode.REGION_NOT_FOUND);
        if(rows.size()>1 && rows.stream().anyMatch(r->r.level()!=RegionLevel.EMD))
            throw new CustomException(ErrorCode.INVALID_REQUEST,"여러 지역은 읍면동끼리 선택해 주세요.");
        return rows;
    }
    private RegionCodes parse(String text) {
        try { return RegionCodes.parse(text); }
        catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
    }
}
