package kr.terre.domain.site.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;

/** 주변 조회의 분석 반경과 민감지역 기준 반경, 보호종 최소 공개 반경을 모두 m 단위로 담는다. */
public record SiteNearbyRadii(List<Integer> radiiM, int coreRadiusM, int speciesMinRadiusM) {

    public SiteNearbyRadii {
        // 1) 목록이 없거나 원소가 0 이하이면 유효한 분석 원을 만들 수 없어 거절한다.
        if (radiiM == null || radiiM.isEmpty() || radiiM.stream().anyMatch(radius -> radius == null || radius <= 0)) {
            // 1-1) 직접 record를 만들어도 잘못된 반경이 저장되지 않는다.
            throw new IllegalArgumentException("분석 반경은 0보다 큰 m 값이어야 합니다.");
        }
        // 2) 직접 전달된 목록도 작은 순서로 정리하고 같은 반경은 한 번만 저장한다.
        radiiM = radiiM.stream().distinct().sorted().toList();
        // 3) 기준 반경은 분석 반경에 들어 있어야 같은 원을 기준으로 판정할 수 있다.
        if (coreRadiusM <= 0 || !radiiM.contains(coreRadiusM)) {
            // 3-1) 예: 분석 반경 [1000, 3000]에 기준 반경 2000은 들어갈 수 없다.
            throw new IllegalArgumentException("기준 반경은 분석 반경 목록에 포함된 0보다 큰 m 값이어야 합니다.");
        }
        // 4) 보호종 수를 보여 주는 최소 반경도 0보다 커야 한다.
        if (speciesMinRadiusM <= 0) {
            // 4-1) 0 이하 설정을 그대로 저장해 세부 위치 노출 기준으로 쓰지 않는다.
            throw new IllegalArgumentException("보호종 최소 공개 반경은 0보다 큰 m 값이어야 합니다.");
        }
    }

    /** app_setting에서 읽은 km 단위 문자열 세 개를 m 단위 설정으로 해석한다. */
    public static SiteNearbyRadii fromKm(String radiiKm, String coreRadiusKm, String speciesMinRadiusKm) {
        // 1) 분석 반경 문자열 자체가 없으면 설정값을 임의 기본값으로 채우지 않고 거절한다.
        if (radiiKm == null) {
            // 1-1) 읽어야 할 analysis.radii_km 값이 없는 상태다.
            throw new IllegalArgumentException("분석 반경 설정이 없습니다.");
        }
        // 2) 쉼표로 나눈 km 숫자를 각각 m로 바꾼다. 끝의 빈 값도 남겨 잘못된 설정으로 거절한다.
        List<Integer> radiiM = Arrays.stream(radiiKm.split(",", -1))
                .map(value -> toMeters(value, "분석 반경"))
                .toList();
        // 3) 민감지역 기준 km를 m로 바꾼다. 예: "3" -> 3000.
        int coreRadiusM = toMeters(coreRadiusKm, "기준 반경");
        // 4) 보호종 최소 공개 km를 m로 바꾼다. 예: "5" -> 5000.
        int speciesMinRadiusM = toMeters(speciesMinRadiusKm, "보호종 최소 공개 반경");
        // 5) 생성자가 정렬·중복 제거와 기준 반경 포함 여부를 검사한 값을 돌려준다.
        return new SiteNearbyRadii(radiiM, coreRadiusM, speciesMinRadiusM);
    }

    /** km를 반올림한 정수 m로 바꾸며 0 이하와 int 범위 초과를 거절한다. */
    private static int toMeters(String kmText, String label) {
        // 1) 값이 없거나 공백뿐이면 숫자로 변환하지 않고 해당 설정 오류를 알린다.
        if (kmText == null || kmText.isBlank()) {
            // 1-1) 잘못된 값을 0이나 임의 기본 반경으로 대체하지 않는다.
            throw new IllegalArgumentException(label + " 설정이 없습니다.");
        }
        BigDecimal km;
        try {
            // 2) 소수 km도 손실 없이 읽는다. 예: "1.5" -> 1.5 km.
            km = new BigDecimal(kmText.trim());
        } catch (NumberFormatException e) {
            // 2-1) 숫자가 아닌 설정은 어떤 반경이 잘못됐는지 알려 준다.
            throw new IllegalArgumentException(label + "은 숫자 km 값이어야 합니다.", e);
        }
        // 3) 1 km = 1000 m로 변환하고 양수 결과를 가장 가까운 정수 m로 반올림한다.
        BigDecimal meters = km.multiply(BigDecimal.valueOf(1_000)).setScale(0, RoundingMode.HALF_UP);
        // 4) 0 이하 또는 int 최대값 초과를 검사해 음수 오버플로를 막는다.
        if (meters.signum() <= 0 || meters.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            // 4-1) 예: 2147484 km는 2147484000 m라서 int에 저장할 수 없다.
            throw new IllegalArgumentException(label + "은 0보다 크고 정수 m 범위 안이어야 합니다.");
        }
        // 5) 범위를 확인했으므로 정확한 int m 값을 반환한다.
        return meters.intValueExact();
    }
}