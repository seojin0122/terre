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
        return text.isEmpty() ? List.of() : repository.search(List.of(text.split("\\s+")));
    }

    public List<Region> children(String parent) {
        if(parent==null) return repository.children(null);
        List<Region> rows=regions(parse(parent));
        if(rows.size()!=1) throw new CustomException(ErrorCode.INVALID_REQUEST);
        return repository.children(rows.get(0).code());
    }

    /**
     * 지도에서 고른 지역의 요약(경계 · 면적, 고도, 보호지역, 출현 종)을 한 번에 만든다.
     *
     * <p>지역은 하나(시도 · 시군구 · 읍면동)이거나, 여러 개면 읍면동끼리만 고를 수 있다.
     * 클래스가 REPEATABLE_READ 읽기 트랜잭션이라, 아래 조회들은 모두 같은 시점의 자료를 본다
     * (요청 중에 적재가 끝나도 경계 · 고도 · 보호지역이 서로 다른 시점으로 섞이지 않는다).
     *
     * @param actor 출현 종 조회 권한을 판단할 요청자
     * @param text  쉼표로 이은 행정구역 코드(중복은 빼고 최대 20개)
     */
    public RegionSummary summary(Actor actor,String text) {
        // 1) 코드 글자를 검사해 지역을 찾는다. 없는 코드가 있으면 404, 여러 지역에 읍면동이 아닌 것이 섞이면 400 이다.
        List<Region> rows=regions(parse(text));
        List<String> codes=rows.stream().map(Region::code).toList();

        // 2) 고른 지역을 합친 모양의 면적 · 범위 · 중심점과, 고른 지역끼리 겹치는지를 구한다.
        var geometry=repository.geometry(codes);

        // 3) 지역별로 미리 계산해 둔 고도 행(region_elevation)을 읽어 하나로 합친다. 빠진 지역이 있거나 고른 지역끼리 겹치면
        //    셀 수 가중 평균이 틀어지므로 합친 값은 null 로 두고 상태(일부 누락 · 자료 없음)만 알려 준다.
        //    이 표는 요청 때 계산하지 않는다. 적재 스크립트 scripts/build_region_elevation.py 가 Copernicus GLO-30 고도 원본과
        //    admin_region 경계로 읍면동마다 최저 · 최고 · 평균 · 칸 수를 구해 넣고(시군구 · 시도는 자식의 칸 수 가중 평균),
        //    사람이 직접 실행할 때만 갱신된다(배포나 보호지역 적재 때는 갱신되지 않는다). 경계나 원본이 바뀌면 다시 돌려야 한다.
        var elevationRows=elevations.findByRegionCodes(codes);
        var elevation=ElevationSummary.combine(elevationRows,rows.size(),geometry.overlapping());
        var elevationStatus=ElevationSummary.status(elevationRows,rows.size(),geometry.overlapping());

        // 4) 보호지역 목록과 합계를 구한다. 미리 계산(V37)이 최신이면 읍면동 값을 더하고, 아니면 공간 교차로 계산한다.
        //    고른 지역끼리 겹치면 읍면동 값을 더할 때 겹친 곳을 두 번 세므로 공간 교차로 계산한다.
        var protectedAreas=repository.protectedAreas(codes,geometry.overlapping());

        // 5) 지역 출현 종은 종 도메인의 공개 서비스로 받는다. 요청자의 권한 확인도 그쪽에서 한다.
        return new RegionSummary(rows,geometry,elevation,elevationStatus,protectedAreas,species.get(actor,codes));
    }

    public RegionSpeciesView species(Actor actor,String text) {
        return species.get(actor,regions(parse(text)).stream().map(Region::code).toList());
    }

    /**
     * 검사를 마친 코드로 지역을 찾는다. 코드는 {@link RegionCodes} 가 이미 중복을 빼고 정렬해 두었고, 결과도 코드 순서다.
     *
     * <pre>
     * 들어옴(codes)                     → 나감
     * [51760]                            → [평창군(SGG)]                                하나면 단계와 상관없이 된다
     * [1276040000, 1276042000]           → [동복면(EMD), 동면(EMD)]                     여러 개는 읍면동끼리만 된다
     * [51760, 99999]                     → 404 REGION_NOT_FOUND                         없는 코드가 하나라도 있으면
     * [51760, 1276042000]                → 400 "여러 지역은 읍면동끼리 선택해 주세요."   시군구 · 시도가 섞이면
     * </pre>
     */
    private List<Region> regions(RegionCodes codes) {
        // 1) 코드마다 지역을 읽는다. 없는 코드는 결과에서 빠지므로, 개수가 모자라면 없는 코드가 있었던 것이다.
        var rows=repository.find(codes.values());
        if(rows.size()!=codes.values().size()) throw new CustomException(ErrorCode.REGION_NOT_FOUND);

        // 2) 여러 지역은 읍면동끼리만 고를 수 있다(다른 시군구의 읍면동끼리는 된다, docs/region-api.md).
        if(rows.size()>1 && rows.stream().anyMatch(r->r.level()!=RegionLevel.EMD))
            throw new CustomException(ErrorCode.INVALID_REQUEST,"여러 지역은 읍면동끼리 선택해 주세요.");
        return rows;
    }

    private RegionCodes parse(String text) {
        try { return RegionCodes.parse(text); }
        catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
    }
}
