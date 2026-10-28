package kr.terre.domain.site.application;

import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.site.model.SiteNearbyRadii;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 주변 조회 때마다 설정 서비스에서 세 반경 문자열을 읽는 application 컴포넌트다. */
@Component
@RequiredArgsConstructor
public class SiteNearbyRadiiLoader {

    // 설정 도메인의 공개 서비스이며 app_setting을 직접 다루지 않는다.
    private final Settings settings;

    /** 설정 문자열을 읽어 m 단위 SiteNearbyRadii로 바꿔 돌려준다. */
    public SiteNearbyRadii load() {
        // 1) 현재 조회에 적용할 분석 반경 문자열을 읽는다. 예: "1,3,5".
        String radiiKm = settings.get("analysis.radii_km");
        // 2) 같은 조회의 민감지역 판정 기준 반경을 읽는다. 예: "3".
        String coreRadiusKm = settings.get("analysis.core_radius_km");
        // 3) 보호종 수를 공개할 최소 반경을 읽는다. 없으면 null이 돌아온다.
        String speciesMinRadiusKm = settings.get("species.min_display_radius_km");
        // 4) 세 km 문자열을 m 값 객체로 바꾼다. 누락·잘못된 값은 기본값 없이 거절된다.
        return SiteNearbyRadii.fromKm(radiiKm, coreRadiusKm, speciesMinRadiusKm);
    }
}