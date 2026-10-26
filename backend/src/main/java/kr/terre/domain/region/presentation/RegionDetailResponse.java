package kr.terre.domain.region.presentation;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import kr.terre.domain.region.application.RegionSummary;
import kr.terre.domain.region.model.Region;

public record RegionDetailResponse(String code,String name,String fullName,String level,String parentCode,List<String> codes,
        List<Double> bbox,List<Double> center,double areaKm2,String boundarySource,Elevation elevation,
        boolean protectedLayer,List<ProtectedOverlap> protectedAreas,ProtectedTotal protectedTotal,SpeciesSummary species,DataStatus dataStatus) {
    public record Elevation(BigDecimal minM,BigDecimal maxM,BigDecimal meanM,String source) {}
    public record ProtectedOverlap(long id,String kind,String kindName,String name,double overlapKm2,double shareOfRegion,String source,String asOf) {}
    public record ProtectedTotal(long designations,double overlapKm2,double shareOfRegion) {}
    public record SpeciesSummary(Long endangeredCount,Long grade1,Long grade2,Integer lastObservedYear,String source,String note,String status) {}
    public record DataStatus(String elevation,String protectedAreas,String observations,String photos,String settings) {}
    static RegionDetailResponse from(RegionSummary result) {
        var regions=result.regions(); var first=regions.get(0);
        String name=regions.size()==1 ? first.name() : regions.size()<=3 ? regions.stream().map(Region::name).collect(Collectors.joining(" · ")) : first.name()+" 외 "+(regions.size()-1)+"곳";
        String parent=regions.stream().allMatch(r->Objects.equals(r.parentCode(),first.parentCode())) ? first.parentCode() : null;
        var e=result.elevation(); var p=result.protectedAreas();var t=p.total();var s=result.species().summary();
        return new RegionDetailResponse(first.code(),name,regions.size()==1 ? first.fullName() : regions.stream().map(Region::fullName).collect(Collectors.joining(" · ")),
                first.level().name(),parent,regions.stream().map(Region::code).toList(),result.geometry().bbox(),result.geometry().center(),result.geometry().areaKm2(),
                regions.stream().map(Region::source).filter(Objects::nonNull).distinct().sorted().collect(Collectors.joining(" · ")),
                e==null ? null : new Elevation(e.minM(),e.maxM(),e.meanM(),e.source()),p.available(),
                p.areas().stream().map(a->new ProtectedOverlap(a.id(),a.kind(),a.kindName(),a.name(),a.overlapKm2(),a.shareOfRegion(),a.source(),a.asOf())).toList(),
                t==null ? null : new ProtectedTotal(t.designations(),t.overlapKm2(),t.shareOfRegion()),
                new SpeciesSummary(s.endangeredCount(),s.grade1(),s.grade2(),s.lastObservedYear(),s.source(),s.note(),s.status()),
                new DataStatus(result.elevationStatus().name(),p.available()?"AVAILABLE":"NO_DATA",s.status(),result.species().photoStatus(),result.species().settingsStatus()));
    }
}
