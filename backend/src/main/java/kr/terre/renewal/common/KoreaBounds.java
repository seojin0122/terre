package kr.terre.renewal.common;

/** 국내 좌표 범위(위도 33~39, 경도 124~132). 분석·일괄 등록에서 바다 건너 좌표를 거른다 */
public final class KoreaBounds {

    public static final double MIN_LAT = 33;
    public static final double MAX_LAT = 39;
    public static final double MIN_LNG = 124;
    public static final double MAX_LNG = 132;

    private KoreaBounds() {
    }

    /** 경계값도 안으로 본다 */
    public static boolean contains(double lat, double lng) {
        return !(lat < MIN_LAT || lat > MAX_LAT || lng < MIN_LNG || lng > MAX_LNG);
    }
}
