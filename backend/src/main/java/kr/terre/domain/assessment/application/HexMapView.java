package kr.terre.domain.assessment.application;

import java.util.List;
import java.util.Map;
import kr.terre.domain.assessment.model.HexMapRules.CellResult;
import kr.terre.domain.assessment.model.HexMapRules.Group;
import kr.terre.domain.assessment.model.HexMapRules.PressureRule;
import kr.terre.domain.assessment.model.HexSettings;

/** 외부 응답 형식과 분리한 지도 조회 결과다. */
public final class HexMapView {
    private HexMapView() {}
    public record Params(long siteId,double lat,double lng,Long assessmentId,HexSettings settings,List<PressureRule> pressures,List<String> notes) {}
    public record Result(List<PressureRule> pressures,List<CellResult> cells,Map<String,Map<Group,Integer>> groups,
                         List<List<List<Double>>> speciesAreas,boolean protectedLayer,boolean speciesLayer,List<String> sources) {}
}
