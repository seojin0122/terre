package kr.terre.domain.site.presentation;

import kr.terre.domain.site.application.SiteNearbyService;
import kr.terre.domain.site.application.SiteNearbyView;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 사업장 주변 조회를 application에 맡기고 결과를 응답 전용 값으로 변환한다. */
@RestController
@RequestMapping("/api/v1/sites")
@RequiredArgsConstructor
public class SiteNearbyController {

    // 요청자와 사업장 번호로 주변 정보를 조회하는 application 서비스다.
    private final SiteNearbyService nearbyService;

    /** 기존 인증 인자 변환기가 채워 준 요청자와 경로 번호로 주변 정보를 조회한다. */
    @GetMapping("/{id}/nearby")
    public ResponseEntity<SiteNearbyResponse> nearby(@CurrentActor Actor actor, @PathVariable("id") long id) {
        // 1) 권한 · 공간 계산은 이곳에서 판단하지 않고 요청자와 사업장 번호를 서비스에 그대로 전달한다.
        SiteNearbyView view = nearbyService.nearby(actor, id);
        // 2) 서비스의 조회 모델을 외부 JSON 계약에 맞는 응답 전용 값으로 옮긴다.
        SiteNearbyResponse response = SiteNearbyResponse.from(view);
        // 3) 조회에 성공한 응답을 200으로 반환하고 서비스 예외는 기존 전역 오류 변환기에 맡긴다.
        return ResponseEntity.ok(response);
    }
}
