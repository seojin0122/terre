package kr.terre.domain.assessment.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.assessment.model.HexCell;
import kr.terre.domain.assessment.model.HexInputException;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.domain.assessment.model.HexMapRepository.Square;
import kr.terre.domain.assessment.model.HexMapRules;
import kr.terre.domain.assessment.model.HexSettings;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 현재 사업장 대표점, 자료 공개 상태, 진단 입력 버전을 한 스냅샷으로 읽는다. */
@Service
@RequiredArgsConstructor
public class HexMapService {
    private final SiteAccess access;
    private final HexMapRepository repository;
    public static final int MAX_CELLS=3000;
    private static final List<String> NOTES=List.of(
            "거리: 칸 가운데 점에서 가장 가까운 보호지역까지 직선거리입니다. 영향의 크기를 계산한 값은 아닙니다.",
            "멸종위기종 기록: 기록이 있는 고정 격자를 점선으로 보여 줍니다. 격자보다 정확한 위치는 보여 주지 않습니다.",
            "확인 우선 그룹: 사업장 단위 규칙(대조표 01 C · D)을 칸마다 대 본 보기예요. 칸 단위 판정 방식은 회사가 아직 정하지 않았어요.");

    @RequireRole({MemberRole.CORP,MemberRole.CONSULTANT,MemberRole.ADMIN})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public HexMapView.Params params(Actor actor,long siteId) {
        var site=access.readPoint(actor,siteId);
        var settings=HexSettings.from(repository.settings());
        var context=repository.context(siteId);
        return new HexMapView.Params(siteId,site.lat(),site.lng(),context.assessmentId(),settings,
                HexMapRules.pressures(context,settings),NOTES);
    }

    @RequireRole({MemberRole.CORP,MemberRole.CONSULTANT,MemberRole.ADMIN})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public HexMapView.Result evaluate(Actor actor,long siteId,List<HexCell> cells) {
        var site=access.readPoint(actor,siteId);
        if(cells==null || cells.isEmpty() || cells.size()>MAX_CELLS) throw new HexInputException("칸 수가 너무 많거나 없습니다(최대 3000칸)");
        var settings=HexSettings.from(repository.settings());
        Set<String> ids=new LinkedHashSet<>();
        for(var cell:cells) {
            if(cell==null || !ids.add(cell.id())) throw new HexInputException("칸 번호는 비어 있거나 중복될 수 없습니다");
            cell.requireNear(site.lat(),site.lng(),settings.radiusKm());
        }
        var layers=repository.layers();
        var geo=repository.cells(cells,settings.reachM());
        double gridM=settings.speciesGridKm()*1000;
        Set<Square> squares=new LinkedHashSet<>();
        geo.values().forEach(g -> squares.add(Square.of(g.x(),g.y(),gridM)));
        var areas=layers.speciesLayer()?repository.speciesSquares(squares,gridM):Map.<Square,List<List<Double>>>of();
        var results=cells.stream().map(c -> {
            var g=geo.get(c.id());
            if(g==null) throw new IllegalStateException("칸 공간 조회 결과가 누락되었습니다");
            return HexMapRules.cell(c.id(),g.nearestM(),areas.containsKey(Square.of(g.x(),g.y(),gridM)),layers.protectedLayer(),settings);
        }).toList();
        var context=repository.context(siteId);
        var pressures=HexMapRules.pressures(context,settings);
        List<String> sources=new ArrayList<>(List.of("보호지역: Terre에 등록된 보호지역 자료",
                "멸종위기종 기록: 컨설턴트가 올린 종 관측 기록(고정 격자로 묶음)","격자: H3(Uber, Apache-2.0)"));
        if(context.assessmentId()!=null) sources.add("압력 수준: 진단 결과(업종-압력 대조표)");
        return new HexMapView.Result(pressures,results,HexMapRules.groups(pressures,results),List.copyOf(areas.values()),
                layers.protectedLayer(),layers.speciesLayer(),sources);
    }
}
