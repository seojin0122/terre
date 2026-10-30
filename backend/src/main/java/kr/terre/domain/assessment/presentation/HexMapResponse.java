package kr.terre.domain.assessment.presentation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.application.HexMapView;
import kr.terre.domain.assessment.model.HexMapRules;

/** 기존 육각 지도 화면의 JSON 이름을 유지하는 응답 전용 DTO다. */
public final class HexMapResponse {
    private HexMapResponse() {}
    public record Params(long siteId,double lat,double lng,Long assessmentId,int resolution,double speciesGridKm,
                         double nearKm,double radiusKm,List<Double> bandsKm,List<Pressure> pressures,List<String> notes) {
        public static Params from(HexMapView.Params v) {
            var s=v.settings();
            return new Params(v.siteId(),v.lat(),v.lng(),v.assessmentId(),s.resolution(),s.speciesGridKm(),s.nearKm(),
                    s.radiusKm(),s.bandsKm(),v.pressures().stream().map(Pressure::from).toList(),v.notes());
        }
    }
    public record Grouping(String group,Integer product,boolean noLocation) {}
    public record Pressure(String code,String name,String level,String levelLabel,Integer score,Map<String,Grouping> byLocation) {
        static Pressure from(HexMapRules.PressureRule p) {
            Map<String,Grouping> by=new LinkedHashMap<>();
            p.byLocation().forEach((loc,g)->by.put(loc.name(),new Grouping(g.group().name(),g.product(),g.noLocation())));
            return new Pressure(p.code(),p.name(),p.level(),p.levelLabel(),p.score(),by);
        }
    }
    public record Cell(String id,String location,String reason,String distance,Integer band,Integer nearM,boolean species) {
        static Cell from(HexMapRules.CellResult c) {
            return new Cell(c.id(),c.location().name(),c.reason().name(),c.distance().name(),c.band(),c.nearM(),c.species());
        }
    }
    public record Result(List<Pressure> pressures,List<Cell> cells,Map<String,Map<String,Integer>> groups,
                         List<List<List<Double>>> speciesAreas,boolean protectedLayer,boolean speciesLayer,List<String> sources) {
        public static Result from(HexMapView.Result v) {
            Map<String,Map<String,Integer>> groups=new LinkedHashMap<>();
            v.groups().forEach((pressure,counts)->{
                Map<String,Integer> by=new LinkedHashMap<>();
                counts.forEach((group,count)->by.put(group.name(),count)); groups.put(pressure,by);
            });
            return new Result(v.pressures().stream().map(Pressure::from).toList(),v.cells().stream().map(Cell::from).toList(),
                    groups,v.speciesAreas(),v.protectedLayer(),v.speciesLayer(),v.sources());
        }
    }
}
